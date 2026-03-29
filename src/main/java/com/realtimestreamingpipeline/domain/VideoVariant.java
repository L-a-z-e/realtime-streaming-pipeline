package com.realtimestreamingpipeline.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "video_variants")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VideoVariant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "video_id", nullable = false)
    private Long videoId;

    @Column(nullable = false)
    private String resolution;

    @Column(nullable = false)
    private String codec;

    @Column(name = "bitrate_kbps", nullable = false)
    private int bitrateKbps;

    @Column(name = "manifest_key", nullable = false)
    private String manifestKey;

    @Column(name = "segment_count")
    private Integer segmentCount;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private VariantStatus status = VariantStatus.PENDING;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Builder
    public VideoVariant(Long videoId, String resolution, String codec, int bitrateKbps, String manifestKey) {
        this.videoId = videoId;
        this.resolution = resolution;
        this.codec = codec;
        this.bitrateKbps = bitrateKbps;
        this.manifestKey = manifestKey;
        this.status = VariantStatus.PENDING;
        this.createdAt = LocalDateTime.now();
    }

    public void complete(int segmentCount) {
        this.status = VariantStatus.COMPLETED;
        this.segmentCount = segmentCount;
    }

    public void fail() {
        this.status = VariantStatus.FAILED;
    }
}
