package com.realtimestreamingpipeline.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VideoVariantRepository extends JpaRepository<VideoVariant, Long> {
    List<VideoVariant> findByVideoId(Long videoId);
    List<VideoVariant> findByVideoIdAndStatus(Long videoId, VariantStatus status);
}
