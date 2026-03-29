package com.realtimestreamingpipeline;

import com.realtimestreamingpipeline.domain.Video;
import com.realtimestreamingpipeline.domain.VideoRepository;
import com.realtimestreamingpipeline.dto.UploadCompleteRequest;
import com.realtimestreamingpipeline.dto.UploadInitRequest;
import com.realtimestreamingpipeline.dto.UploadInitResponse;
import com.realtimestreamingpipeline.service.TranscodeService;
import com.realtimestreamingpipeline.service.UploadService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.model.UploadPartResponse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class BenchmarkTest extends IntegrationTestBase {

    @Autowired private UploadService uploadService;
    @Autowired private TranscodeService transcodeService;
    @Autowired private VideoRepository videoRepository;
    @Autowired private S3Client s3Client;

    @Test
    @DisplayName("벤치마크: Multipart 업로드 소요 시간 측정 (20MB)")
    void benchmark_multipartUpload() {
        int fileSize = 20 * 1024 * 1024;
        UploadInitRequest initRequest = new UploadInitRequest("bench.mp4", fileSize, "video/mp4");

        long start = System.currentTimeMillis();
        UploadInitResponse initResponse = uploadService.initMultipartUpload(initRequest);

        List<UploadCompleteRequest.CompletedPart> completedParts = new ArrayList<>();
        int partSize = 5 * 1024 * 1024;
        for (int i = 1; i <= initResponse.parts().size(); i++) {
            int size = (i < initResponse.parts().size()) ? partSize : fileSize - partSize * (initResponse.parts().size() - 1);
            byte[] data = new byte[size];
            UploadPartResponse resp = s3Client.uploadPart(
                    UploadPartRequest.builder()
                            .bucket("streaming-videos")
                            .key(initResponse.key())
                            .uploadId(initResponse.uploadId())
                            .partNumber(i)
                            .build(),
                    RequestBody.fromBytes(data)
            );
            completedParts.add(new UploadCompleteRequest.CompletedPart(i, resp.eTag()));
        }

        uploadService.completeMultipartUpload(new UploadCompleteRequest(
                initResponse.uploadId(), initResponse.key(), "Benchmark", completedParts));

        long elapsed = System.currentTimeMillis() - start;
        System.out.println("=== BENCHMARK: 20MB Multipart Upload = " + elapsed + "ms ===");
        assertThat(elapsed).isLessThan(30000);
    }

    @Test
    @DisplayName("벤치마크: 5초 영상 트랜스코딩 소요 시간 (4개 해상도)")
    void benchmark_transcode() throws Exception {
        assumeFfmpeg();

        Path testVideo = createTestVideo(5);
        String s3Key = "uploads/bench/video.mp4";
        s3Client.putObject(
                PutObjectRequest.builder().bucket("streaming-videos").key(s3Key).build(),
                RequestBody.fromFile(testVideo)
        );
        Video video = videoRepository.save(Video.builder()
                .title("Benchmark").originalKey(s3Key)
                .fileSizeBytes(Files.size(testVideo)).build());
        Files.deleteIfExists(testVideo);

        long start = System.currentTimeMillis();
        transcodeService.processVideo(video.getId(), s3Key);
        long elapsed = System.currentTimeMillis() - start;

        System.out.println("=== BENCHMARK: 5s Video Transcode (4 resolutions) = " + elapsed + "ms ===");
        assertThat(elapsed).isLessThan(120000);
    }

    private void assumeFfmpeg() {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version").start();
            assumeTrue(p.waitFor() == 0);
        } catch (Exception e) { assumeTrue(false); }
    }

    private Path createTestVideo(int durationSec) throws Exception {
        Path testVideo = Files.createTempFile("bench-", ".mp4");
        new ProcessBuilder(
                "ffmpeg",
                "-f", "lavfi", "-i", "testsrc=duration=" + durationSec + ":size=640x360:rate=30",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=" + durationSec,
                "-c:v", "libx264", "-c:a", "aac", "-shortest",
                testVideo.toString(), "-y", "-loglevel", "warning"
        ).start().waitFor();
        return testVideo;
    }
}
