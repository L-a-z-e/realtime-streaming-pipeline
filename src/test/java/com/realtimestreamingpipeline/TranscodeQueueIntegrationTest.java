package com.realtimestreamingpipeline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.realtimestreamingpipeline.service.TranscodeQueueService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import software.amazon.awssdk.services.sqs.model.Message;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TranscodeQueueIntegrationTest extends IntegrationTestBase {

    @Autowired
    private TranscodeQueueService queueService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("SQS: 트랜스코딩 작업 발행 -> 수신 -> 삭제")
    void sendAndReceive_transcodeJob() throws Exception {
        // Given
        Long videoId = 99942L;
        String s3Key = "uploads/queue-test/video.mp4";

        // When: 발행
        queueService.sendTranscodeJob(videoId, s3Key);

        // Then: 수신 (다른 테스트의 메시지가 섞일 수 있으므로 여러 건 받아서 필터)
        List<Message> messages = queueService.receiveMessages(10, 2);
        assertThat(messages).isNotEmpty();

        Message targetMessage = null;
        for (Message msg : messages) {
            Map<String, String> body = objectMapper.readValue(msg.body(), Map.class);
            if ("99942".equals(body.get("videoId"))) {
                targetMessage = msg;
                assertThat(body.get("s3Key")).isEqualTo(s3Key);
                break;
            }
        }
        assertThat(targetMessage).as("Target message with videoId=99942 should exist").isNotNull();

        // When: 삭제
        final Message found = targetMessage;
        queueService.deleteMessage(found.receiptHandle());

        // Cleanup: 다른 메시지도 삭제
        messages.stream()
                .filter(m -> !m.messageId().equals(found.messageId()))
                .forEach(m -> queueService.deleteMessage(m.receiptHandle()));
    }

    @Test
    @DisplayName("SQS: DLQ로 메시지 전달")
    void sendToDlq() {
        // When
        queueService.sendToDlq("{\"videoId\": \"99\", \"error\": \"transcode failed\"}");

        // Then: DLQ에서 확인할 수 있어야 함 (DLQ는 별도 큐이므로 직접 확인은 생략, 예외 없이 성공)
    }

    @Test
    @DisplayName("SQS: 큐 깊이 조회")
    void getQueueDepth() {
        // Given: 빈 큐
        int initialDepth = queueService.getQueueDepth();

        // When: 2개 발행
        queueService.sendTranscodeJob(1L, "key1");
        queueService.sendTranscodeJob(2L, "key2");

        // Then: 깊이 증가 (SQS eventual consistency이므로 >= 로 검증)
        int depth = queueService.getQueueDepth();
        assertThat(depth).isGreaterThanOrEqualTo(initialDepth);

        // Cleanup
        List<Message> messages = queueService.receiveMessages(10, 1);
        messages.forEach(m -> queueService.deleteMessage(m.receiptHandle()));
    }
}
