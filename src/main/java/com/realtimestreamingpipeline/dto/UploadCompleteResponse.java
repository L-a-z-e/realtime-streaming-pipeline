package com.realtimestreamingpipeline.dto;

public record UploadCompleteResponse(
        Long videoId,
        String key,
        String status
) {}
