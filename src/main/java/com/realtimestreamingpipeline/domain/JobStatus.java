package com.realtimestreamingpipeline.domain;

public enum JobStatus {
    QUEUED,
    PROCESSING,
    COMPLETED,
    FAILED,
    DLQ
}
