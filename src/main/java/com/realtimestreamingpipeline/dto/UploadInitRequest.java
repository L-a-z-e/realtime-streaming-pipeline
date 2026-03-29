package com.realtimestreamingpipeline.dto;

public record UploadInitRequest(
        String fileName,
        long fileSize,
        String contentType
) {}
