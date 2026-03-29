package com.realtimestreamingpipeline.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;

import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class TranscodeQueueService {

    private final SqsClient sqsClient;
    private final ObjectMapper objectMapper;

    @Value("${aws.sqs.endpoint}")
    private String sqsEndpoint;

    @Value("${aws.sqs.queue.transcode}")
    private String transcodeQueueName;

    @Value("${aws.sqs.queue.dlq}")
    private String dlqName;

    public void sendTranscodeJob(Long videoId, String s3Key) {
        String queueUrl = getQueueUrl(transcodeQueueName);
        Map<String, String> body = Map.of(
                "videoId", videoId.toString(),
                "s3Key", s3Key
        );

        try {
            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(objectMapper.writeValueAsString(body))
                    .build());
            log.info("Transcode job sent for videoId={}", videoId);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize transcode job", e);
        }
    }

    public List<Message> receiveMessages(int maxMessages, int waitTimeSeconds) {
        String queueUrl = getQueueUrl(transcodeQueueName);
        ReceiveMessageResponse response = sqsClient.receiveMessage(
                ReceiveMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .maxNumberOfMessages(maxMessages)
                        .waitTimeSeconds(waitTimeSeconds)
                        .visibilityTimeout(300)
                        .build()
        );
        return response.messages();
    }

    public void deleteMessage(String receiptHandle) {
        String queueUrl = getQueueUrl(transcodeQueueName);
        sqsClient.deleteMessage(DeleteMessageRequest.builder()
                .queueUrl(queueUrl)
                .receiptHandle(receiptHandle)
                .build());
    }

    public void sendToDlq(String messageBody) {
        String dlqUrl = getQueueUrl(dlqName);
        sqsClient.sendMessage(SendMessageRequest.builder()
                .queueUrl(dlqUrl)
                .messageBody(messageBody)
                .build());
        log.warn("Message sent to DLQ: {}", messageBody);
    }

    public int getQueueDepth() {
        String queueUrl = getQueueUrl(transcodeQueueName);
        GetQueueAttributesResponse attrs = sqsClient.getQueueAttributes(
                GetQueueAttributesRequest.builder()
                        .queueUrl(queueUrl)
                        .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES)
                        .build()
        );
        return Integer.parseInt(
                attrs.attributes().getOrDefault(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES, "0")
        );
    }

    private String getQueueUrl(String queueName) {
        return sqsClient.getQueueUrl(
                GetQueueUrlRequest.builder().queueName(queueName).build()
        ).queueUrl();
    }
}
