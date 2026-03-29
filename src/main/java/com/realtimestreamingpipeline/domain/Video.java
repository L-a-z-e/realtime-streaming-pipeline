package com.realtimestreamingpipeline.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "videos")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Video {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(name = "original_key", nullable = false)
    private String originalKey;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private VideoStatus status = VideoStatus.UPLOADED;

    @Column(name = "duration_sec")
    private Integer durationSec;

    @Column(name = "file_size_bytes")
    private Long fileSizeBytes;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Builder
    public Video(String title, String originalKey, Long fileSizeBytes) {
        this.title = title;
        this.originalKey = originalKey;
        this.fileSizeBytes = fileSizeBytes;
        this.status = VideoStatus.UPLOADED;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    public void startProcessing() {
        this.status = VideoStatus.PROCESSING;
        this.updatedAt = LocalDateTime.now();
    }

    public void complete(int durationSec) {
        this.status = VideoStatus.COMPLETED;
        this.durationSec = durationSec;
        this.updatedAt = LocalDateTime.now();
    }

    public void fail() {
        this.status = VideoStatus.FAILED;
        this.updatedAt = LocalDateTime.now();
    }
}
