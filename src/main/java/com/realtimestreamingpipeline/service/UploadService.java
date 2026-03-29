package com.realtimestreamingpipeline.service;

import com.realtimestreamingpipeline.domain.Video;
import com.realtimestreamingpipeline.domain.VideoRepository;
import com.realtimestreamingpipeline.dto.*;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedUploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UploadService {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final VideoRepository videoRepository;
    private final TranscodeQueueService transcodeQueueService;
    private final MeterRegistry meterRegistry;

    @Value("${aws.s3.bucket.videos}")
    private String videoBucket;

    @Value("${upload.multipart.part-size-mb}")
    private int partSizeMb;

    private static final Duration PRESIGN_EXPIRATION = Duration.ofMinutes(30);

    public UploadInitResponse initMultipartUpload(UploadInitRequest request) {
        String key = "uploads/" + UUID.randomUUID() + "/" + request.fileName();

        CreateMultipartUploadResponse createResponse = s3Client.createMultipartUpload(
                CreateMultipartUploadRequest.builder()
                        .bucket(videoBucket)
                        .key(key)
                        .contentType(request.contentType())
                        .build()
        );

        String uploadId = createResponse.uploadId();
        long partSize = (long) partSizeMb * 1024 * 1024;
        int partCount = (int) Math.ceil((double) request.fileSize() / partSize);

        List<UploadInitResponse.PresignedPart> parts = new ArrayList<>();
        for (int i = 1; i <= partCount; i++) {
            PresignedUploadPartRequest presigned = s3Presigner.presignUploadPart(
                    UploadPartPresignRequest.builder()
                            .signatureDuration(PRESIGN_EXPIRATION)
                            .uploadPartRequest(UploadPartRequest.builder()
                                    .bucket(videoBucket)
                                    .key(key)
                                    .uploadId(uploadId)
                                    .partNumber(i)
                                    .build())
                            .build()
            );
            parts.add(new UploadInitResponse.PresignedPart(i, presigned.url().toString()));
        }

        return new UploadInitResponse(uploadId, key, parts);
    }

    public UploadCompleteResponse completeMultipartUpload(UploadCompleteRequest request) {
        List<CompletedPart> s3Parts = request.parts().stream()
                .map(p -> CompletedPart.builder()
                        .partNumber(p.partNumber())
                        .eTag(p.eTag())
                        .build())
                .toList();

        s3Client.completeMultipartUpload(
                CompleteMultipartUploadRequest.builder()
                        .bucket(videoBucket)
                        .key(request.key())
                        .uploadId(request.uploadId())
                        .multipartUpload(CompletedMultipartUpload.builder()
                                .parts(s3Parts)
                                .build())
                        .build()
        );

        HeadObjectResponse head = s3Client.headObject(
                HeadObjectRequest.builder()
                        .bucket(videoBucket)
                        .key(request.key())
                        .build()
        );

        Video video = Video.builder()
                .title(request.title())
                .originalKey(request.key())
                .fileSizeBytes(head.contentLength())
                .build();
        videoRepository.save(video);

        transcodeQueueService.sendTranscodeJob(video.getId(), request.key());

        Counter.builder("upload.completed")
                .description("Completed uploads")
                .register(meterRegistry).increment();

        return new UploadCompleteResponse(video.getId(), request.key(), video.getStatus().name());
    }
}
