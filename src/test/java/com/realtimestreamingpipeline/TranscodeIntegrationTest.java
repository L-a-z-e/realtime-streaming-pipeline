package com.realtimestreamingpipeline;

import com.realtimestreamingpipeline.domain.*;
import com.realtimestreamingpipeline.service.TranscodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TranscodeIntegrationTest extends IntegrationTestBase {

    @Autowired
    private TranscodeService transcodeService;

    @Autowired
    private VideoRepository videoRepository;

    @Autowired
    private VideoVariantRepository variantRepository;

    @Autowired
    private S3Client s3Client;

    @BeforeEach
    void checkFfmpeg() {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version").start();
            assumeTrue(p.waitFor() == 0, "FFmpeg not available, skipping");
        } catch (Exception e) {
            assumeTrue(false, "FFmpeg not available, skipping");
        }
    }

    @Test
    @DisplayName("트랜스코딩: 짧은 테스트 영상 -> 4개 해상도 HLS + 마스터 manifest")
    void transcodeVideo_fullPipeline() throws Exception {
        // Given: 5초 테스트 영상 생성 후 S3 업로드
        Path testVideo = createTestVideo();
        String s3Key = "uploads/test/short-video.mp4";
        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket("streaming-videos")
                        .key(s3Key)
                        .build(),
                RequestBody.fromFile(testVideo)
        );

        Video video = Video.builder()
                .title("Test Short Video")
                .originalKey(s3Key)
                .fileSizeBytes(Files.size(testVideo))
                .build();
        videoRepository.save(video);

        // When: 트랜스코딩
        transcodeService.processVideo(video.getId(), s3Key);

        // Then: 비디오 상태 COMPLETED
        Video updated = videoRepository.findById(video.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(VideoStatus.COMPLETED);
        assertThat(updated.getDurationSec()).isGreaterThanOrEqualTo(3);

        // Then: 4개 variant 모두 COMPLETED
        List<VideoVariant> variants = variantRepository.findByVideoId(video.getId());
        assertThat(variants).hasSize(4);
        assertThat(variants).allMatch(v -> v.getStatus() == VariantStatus.COMPLETED);
        assertThat(variants).allMatch(v -> v.getSegmentCount() > 0);

        // Then: S3 HLS 버킷에 master.m3u8 + 4개 해상도 playlist + 세그먼트 존재
        List<S3Object> hlsObjects = s3Client.listObjectsV2(
                ListObjectsV2Request.builder()
                        .bucket("streaming-hls")
                        .prefix("hls/" + video.getId())
                        .build()
        ).contents();

        assertThat(hlsObjects).isNotEmpty();

        long manifestCount = hlsObjects.stream()
                .filter(o -> o.key().endsWith(".m3u8"))
                .count();
        assertThat(manifestCount).isEqualTo(5); // 1 master + 4 variant

        long segmentCount = hlsObjects.stream()
                .filter(o -> o.key().endsWith(".ts"))
                .count();
        assertThat(segmentCount).isGreaterThanOrEqualTo(4); // 최소 1개 세그먼트 × 4 해상도

        Files.deleteIfExists(testVideo);
    }

    private Path createTestVideo() throws IOException, InterruptedException {
        Path testVideo = Files.createTempFile("test-video-", ".mp4");
        ProcessBuilder pb = new ProcessBuilder(
                "ffmpeg",
                "-f", "lavfi", "-i", "testsrc=duration=5:size=640x360:rate=30",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=5",
                "-c:v", "libx264", "-c:a", "aac",
                "-shortest",
                testVideo.toString(),
                "-y", "-loglevel", "warning"
        );
        pb.redirectErrorStream(true);
        Process process = pb.start();
        process.getInputStream().readAllBytes();
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new RuntimeException("Failed to create test video");
        }
        return testVideo;
    }
}
