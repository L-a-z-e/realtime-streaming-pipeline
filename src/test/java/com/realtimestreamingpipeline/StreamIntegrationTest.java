package com.realtimestreamingpipeline;

import com.realtimestreamingpipeline.domain.Video;
import com.realtimestreamingpipeline.domain.VideoRepository;
import com.realtimestreamingpipeline.service.TranscodeService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StreamIntegrationTest extends IntegrationTestBase {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TranscodeService transcodeService;

    @Autowired
    private VideoRepository videoRepository;

    @Autowired
    private S3Client s3Client;

    private Long videoId;

    @BeforeAll
    void setupVideoWithHls() throws Exception {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version").start();
            assumeTrue(p.waitFor() == 0, "FFmpeg not available");
        } catch (Exception e) {
            assumeTrue(false, "FFmpeg not available");
        }

        Path testVideo = createTestVideo();
        String s3Key = "uploads/stream-test/video.mp4";
        s3Client.putObject(
                PutObjectRequest.builder().bucket("streaming-videos").key(s3Key).build(),
                RequestBody.fromFile(testVideo)
        );

        Video video = Video.builder()
                .title("Stream Test")
                .originalKey(s3Key)
                .fileSizeBytes(Files.size(testVideo))
                .build();
        videoRepository.save(video);
        this.videoId = video.getId();

        transcodeService.processVideo(videoId, s3Key);
        Files.deleteIfExists(testVideo);
    }

    @Test
    @DisplayName("GET /api/videos/{id}/stream/master.m3u8 -> 마스터 manifest 반환")
    void getMasterManifest() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/api/videos/" + videoId + "/stream/master.m3u8", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("Content-Type"))
                .contains("mpegurl");
        assertThat(response.getBody())
                .contains("#EXTM3U")
                .contains("1080p/playlist.m3u8")
                .contains("720p/playlist.m3u8")
                .contains("BANDWIDTH=");
    }

    @Test
    @DisplayName("GET /api/videos/{id}/stream/720p/playlist.m3u8 -> variant manifest 반환")
    void getVariantManifest() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/api/videos/" + videoId + "/stream/720p/playlist.m3u8", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("#EXTM3U")
                .contains("#EXTINF:")
                .contains("seg-");
    }

    @Test
    @DisplayName("GET /api/videos/{id}/stream/720p/seg-000.ts -> 세그먼트 바이너리 반환")
    void getSegment() {
        ResponseEntity<byte[]> response = restTemplate.getForEntity(
                "/api/videos/" + videoId + "/stream/720p/seg-000.ts", byte[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("Content-Type")).contains("mp2t");
        assertThat(response.getBody()).isNotEmpty();
        assertThat(response.getHeaders().getFirst("Cache-Control")).contains("604800");
    }

    @Test
    @DisplayName("GET /api/videos/{id}/player -> HLS.js 플레이어 HTML 반환")
    void getPlayer() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/api/videos/" + videoId + "/player", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("hls.js")
                .contains("master.m3u8")
                .contains("<video");
    }

    private Path createTestVideo() throws Exception {
        Path testVideo = Files.createTempFile("stream-test-", ".mp4");
        new ProcessBuilder(
                "ffmpeg",
                "-f", "lavfi", "-i", "testsrc=duration=5:size=640x360:rate=30",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=5",
                "-c:v", "libx264", "-c:a", "aac", "-shortest",
                testVideo.toString(), "-y", "-loglevel", "warning"
        ).start().waitFor();
        return testVideo;
    }
}
