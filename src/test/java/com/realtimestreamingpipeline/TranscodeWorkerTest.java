package com.realtimestreamingpipeline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.realtimestreamingpipeline.domain.*;
import com.realtimestreamingpipeline.service.TranscodeQueueService;
import com.realtimestreamingpipeline.service.TranscodeWorker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.sqs.model.Message;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TranscodeWorkerTest extends IntegrationTestBase {

    @Autowired private TranscodeWorker worker;
    @Autowired private TranscodeQueueService queueService;
    @Autowired private VideoRepository videoRepository;
    @Autowired private TranscodeJobRepository jobRepository;
    @Autowired private VideoVariantRepository variantRepository;
    @Autowired private S3Client s3Client;

    @Test
    @DisplayName("Worker: SQS 메시지 수신 -> 트랜스코딩 -> 완료 + 메시지 삭제")
    void worker_processesMessage() throws Exception {
        assumeFfmpeg();

        // Given: 영상 업로드 + SQS 메시지 발행
        Path testVideo = createTestVideo();
        String s3Key = "uploads/worker-test/video.mp4";
        s3Client.putObject(
                PutObjectRequest.builder().bucket("streaming-videos").key(s3Key).build(),
                RequestBody.fromFile(testVideo)
        );
        Video video = videoRepository.save(Video.builder()
                .title("Worker Test").originalKey(s3Key)
                .fileSizeBytes(Files.size(testVideo)).build());
        Files.deleteIfExists(testVideo);

        queueService.sendTranscodeJob(video.getId(), s3Key);

        // When: worker가 메시지 처리
        List<Message> messages = List.of();
        for (int i = 0; i < 5 && messages.isEmpty(); i++) {
            messages = queueService.receiveMessages(1, 2);
        }
        assertThat(messages).as("SQS message should be available").isNotEmpty();
        worker.processMessage(messages.get(0));

        // Then: job COMPLETED
        List<TranscodeJob> jobs = jobRepository.findByVideoId(video.getId());
        assertThat(jobs).hasSize(1);
        assertThat(jobs.get(0).getStatus()).isEqualTo(JobStatus.COMPLETED);

        // Then: 4개 variant COMPLETED
        List<VideoVariant> variants = variantRepository.findByVideoId(video.getId());
        assertThat(variants).hasSize(4);
        assertThat(variants).allMatch(v -> v.getStatus() == VariantStatus.COMPLETED);

        // Then: 큐에서 메시지 삭제됨
        List<Message> remaining = queueService.receiveMessages(1, 1);
        assertThat(remaining).isEmpty();
    }

    @Test
    @DisplayName("Worker: DLQ — 잘못된 S3 키로 3회 실패 시 DLQ 이동")
    void worker_movesToDlq_afterMaxRetries() throws Exception {
        // Given: 존재하지 않는 S3 키
        Video video = videoRepository.save(Video.builder()
                .title("DLQ Test").originalKey("nonexistent")
                .fileSizeBytes(100L).build());

        queueService.sendTranscodeJob(video.getId(), "nonexistent-key");

        // When: 3번 처리 시도
        for (int i = 0; i < 3; i++) {
            List<Message> messages = queueService.receiveMessages(1, 2);
            if (!messages.isEmpty()) {
                worker.processMessage(messages.get(0));
            }
            // 실패 시 메시지가 다시 나타나도록 SQS에 재발행 (테스트 환경)
            if (i < 2) {
                queueService.sendTranscodeJob(video.getId(), "nonexistent-key");
            }
        }

        // Then: job status = DLQ
        List<TranscodeJob> jobs = jobRepository.findByVideoId(video.getId());
        boolean hasDlq = jobs.stream().anyMatch(j -> j.getStatus() == JobStatus.DLQ);
        assertThat(hasDlq).isTrue();
    }

    private void assumeFfmpeg() {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version").start();
            assumeTrue(p.waitFor() == 0, "FFmpeg not available");
        } catch (Exception e) {
            assumeTrue(false, "FFmpeg not available");
        }
    }

    private Path createTestVideo() throws Exception {
        Path testVideo = Files.createTempFile("worker-test-", ".mp4");
        new ProcessBuilder(
                "ffmpeg",
                "-f", "lavfi", "-i", "testsrc=duration=3:size=320x240:rate=15",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=3",
                "-c:v", "libx264", "-c:a", "aac", "-shortest",
                testVideo.toString(), "-y", "-loglevel", "warning"
        ).start().waitFor();
        return testVideo;
    }
}
