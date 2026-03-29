package com.realtimestreamingpipeline.dto;

import java.util.List;

public record UploadInitResponse(
        String uploadId,
        String key,
        List<PresignedPart> parts
) {
    public record PresignedPart(
            int partNumber,
            String presignedUrl
    ) {}
}
