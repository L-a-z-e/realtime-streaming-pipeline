CREATE TABLE IF NOT EXISTS videos (
    id              BIGSERIAL PRIMARY KEY,
    title           VARCHAR(255) NOT NULL,
    original_key    VARCHAR(512) NOT NULL,
    status          VARCHAR(20) NOT NULL DEFAULT 'UPLOADED',
    duration_sec    INTEGER,
    file_size_bytes BIGINT,
    created_at      TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS video_variants (
    id              BIGSERIAL PRIMARY KEY,
    video_id        BIGINT NOT NULL REFERENCES videos(id),
    resolution      VARCHAR(10) NOT NULL,
    codec           VARCHAR(20) NOT NULL,
    bitrate_kbps    INTEGER NOT NULL,
    manifest_key    VARCHAR(512) NOT NULL,
    segment_count   INTEGER,
    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at      TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS transcode_jobs (
    id              BIGSERIAL PRIMARY KEY,
    video_id        BIGINT NOT NULL REFERENCES videos(id),
    variant_id      BIGINT REFERENCES video_variants(id),
    status          VARCHAR(20) NOT NULL DEFAULT 'QUEUED',
    retry_count     INTEGER NOT NULL DEFAULT 0,
    error_message   TEXT,
    started_at      TIMESTAMP,
    completed_at    TIMESTAMP,
    created_at      TIMESTAMP NOT NULL DEFAULT NOW()
);
