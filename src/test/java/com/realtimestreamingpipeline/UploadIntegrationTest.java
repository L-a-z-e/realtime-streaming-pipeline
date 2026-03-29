package com.realtimestreamingpipeline;

import com.realtimestreamingpipeline.domain.VideoRepository;
import com.realtimestreamingpipeline.domain.VideoStatus;
import com.realtimestreamingpipeline.dto.*;
import com.realtimestreamingpipeline.service.UploadService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.model.UploadPartResponse;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UploadIntegrationTest extends IntegrationTestBase {

    @Autowired
    private UploadService uploadService;

    @Autowired
    private VideoRepository videoRepository;

    @Autowired
    private S3Client s3Client;

    @Test
    @DisplayName("Multipart Upload: init -> 파트 업로드 -> complete -> DB 저장")
    void multipartUpload_fullFlow() {
        // Given: 10MB 파일을 5MB 파트로 분할 (2파트)
        int fileSize = 10 * 1024 * 1024;
        int partSize = 5 * 1024 * 1024;
        UploadInitRequest initRequest = new UploadInitRequest("test-video.mp4", fileSize, "video/mp4");

        // When: init
        UploadInitResponse initResponse = uploadService.initMultipartUpload(initRequest);

        // Then: uploadId, key, 2개 파트 URL
        assertThat(initResponse.uploadId()).isNotBlank();
        assertThat(initResponse.key()).startsWith("uploads/");
        assertThat(initResponse.parts()).hasSize(2);
        assertThat(initResponse.parts().get(0).partNumber()).isEqualTo(1);
        assertThat(initResponse.parts().get(1).partNumber()).isEqualTo(2);

        // When: 실제 파트 업로드 (Presigned URL 대신 SDK 직접 사용 — 테스트 환경)
        List<UploadCompleteRequest.CompletedPart> completedParts = new ArrayList<>();
        for (int i = 1; i <= 2; i++) {
            byte[] data = new byte[i < 2 ? partSize : fileSize - partSize];
            UploadPartResponse uploadPartResponse = s3Client.uploadPart(
                    UploadPartRequest.builder()
                            .bucket("streaming-videos")
                            .key(initResponse.key())
                            .uploadId(initResponse.uploadId())
                            .partNumber(i)
                            .build(),
                    RequestBody.fromBytes(data)
            );
            completedParts.add(new UploadCompleteRequest.CompletedPart(i, uploadPartResponse.eTag()));
        }

        // When: complete
        UploadCompleteRequest completeRequest = new UploadCompleteRequest(
                initResponse.uploadId(),
                initResponse.key(),
                "Test Video",
                completedParts
        );
        UploadCompleteResponse completeResponse = uploadService.completeMultipartUpload(completeRequest);

        // Then: DB에 비디오 저장됨
        assertThat(completeResponse.videoId()).isNotNull();
        assertThat(completeResponse.status()).isEqualTo("UPLOADED");

        var video = videoRepository.findById(completeResponse.videoId()).orElseThrow();
        assertThat(video.getTitle()).isEqualTo("Test Video");
        assertThat(video.getOriginalKey()).isEqualTo(initResponse.key());
        assertThat(video.getFileSizeBytes()).isEqualTo(fileSize);
        assertThat(video.getStatus()).isEqualTo(VideoStatus.UPLOADED);

        // Then: S3에 파일 존재
        HeadObjectResponse head = s3Client.headObject(
                HeadObjectRequest.builder()
                        .bucket("streaming-videos")
                        .key(initResponse.key())
                        .build()
        );
        assertThat(head.contentLength()).isEqualTo(fileSize);
    }

    @Test
    @DisplayName("Multipart Upload: init에서 파트 수 계산이 정확해야 한다")
    void initUpload_calculatesPartCount() {
        // 13MB 파일, 5MB 파트 → 3파트 (5+5+3)
        UploadInitRequest request = new UploadInitRequest("video.mp4", 13 * 1024 * 1024, "video/mp4");

        UploadInitResponse response = uploadService.initMultipartUpload(request);

        assertThat(response.parts()).hasSize(3);
        assertThat(response.parts().get(2).partNumber()).isEqualTo(3);
    }

    @Test
    @DisplayName("Multipart Upload: 각 파트의 Presigned URL이 유효해야 한다")
    void initUpload_presignedUrlsAreValid() {
        UploadInitRequest request = new UploadInitRequest("video.mp4", 10 * 1024 * 1024, "video/mp4");

        UploadInitResponse response = uploadService.initMultipartUpload(request);

        for (var part : response.parts()) {
            assertThat(part.presignedUrl())
                    .contains("streaming-videos")
                    .contains("uploadId")
                    .contains("partNumber=" + part.partNumber());
        }
    }
}
