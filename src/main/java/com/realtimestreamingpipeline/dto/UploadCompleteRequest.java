package com.realtimestreamingpipeline.dto;

import java.util.List;

public record UploadCompleteRequest(
        String uploadId,
        String key,
        String title,
        List<CompletedPart> parts
) {
    public record CompletedPart(
            int partNumber,
            String eTag
    ) {}
}
