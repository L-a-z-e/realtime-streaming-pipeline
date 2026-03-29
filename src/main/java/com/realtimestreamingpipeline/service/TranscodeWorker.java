package com.realtimestreamingpipeline.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.realtimestreamingpipeline.domain.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.model.Message;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class TranscodeWorker {

    private final TranscodeQueueService queueService;
    private final TranscodeService transcodeService;
    private final TranscodeJobRepository jobRepository;
    private final VideoRepository videoRepository;
    private final VideoVariantRepository variantRepository;
    private final ObjectMapper objectMapper;

    private static final int MAX_RETRIES = 3;

    @Scheduled(fixedDelay = 2000)
    public void pollAndProcess() {
        List<Message> messages = queueService.receiveMessages(1, 1);
        for (Message message : messages) {
            processMessage(message);
        }
    }

    public void processMessage(Message message) {
        Map<String, String> body;
        try {
            body = objectMapper.readValue(message.body(), Map.class);
        } catch (Exception e) {
            log.error("Failed to parse message: {}", message.body(), e);
            queueService.deleteMessage(message.receiptHandle());
            return;
        }

        Long videoId = Long.parseLong(body.get("videoId"));
        String s3Key = body.get("s3Key");

        // 멱등성: 이미 COMPLETED 또는 PROCESSING인 video는 스킵
        Video video = videoRepository.findById(videoId).orElse(null);
        if (video != null && (video.getStatus() == VideoStatus.COMPLETED || video.getStatus() == VideoStatus.PROCESSING)) {
            log.info("Skipping duplicate transcode for videoId={} (status={})", videoId, video.getStatus());
            queueService.deleteMessage(message.receiptHandle());
            return;
        }

        TranscodeJob job = jobRepository.findByVideoId(videoId).stream()
                .filter(j -> j.getStatus() != JobStatus.COMPLETED)
                .findFirst()
                .orElseGet(() -> {
                    TranscodeJob newJob = TranscodeJob.builder().videoId(videoId).build();
                    return jobRepository.save(newJob);
                });

        job.startProcessing();
        jobRepository.save(job);

        try {
            transcodeService.processVideo(videoId, s3Key);
            job.complete();
            jobRepository.save(job);
            queueService.deleteMessage(message.receiptHandle());
            log.info("Transcode completed for videoId={}", videoId);
        } catch (Exception e) {
            job.fail(e.getMessage());
            jobRepository.save(job);
            log.error("Transcode failed for videoId={} (attempt {})", videoId, job.getRetryCount(), e);

            if (job.getRetryCount() >= MAX_RETRIES) {
                job.moveToDlq();
                jobRepository.save(job);
                queueService.sendToDlq(message.body());
                queueService.deleteMessage(message.receiptHandle());
                log.error("Video {} moved to DLQ after {} retries", videoId, MAX_RETRIES);

                handlePartialCompletion(videoId);
            }
            // retryCount < MAX_RETRIES: message stays in queue (visibility timeout re-exposes it)
        }
    }

    private void handlePartialCompletion(Long videoId) {
        List<VideoVariant> completed = variantRepository.findByVideoIdAndStatus(
                videoId, VariantStatus.COMPLETED);

        if (!completed.isEmpty()) {
            Video video = videoRepository.findById(videoId).orElse(null);
            if (video != null && video.getStatus() != VideoStatus.COMPLETED) {
                video.complete(0);
                videoRepository.save(video);
                log.info("Video {} partially completed with {} variants", videoId, completed.size());
            }
        }
    }
}
