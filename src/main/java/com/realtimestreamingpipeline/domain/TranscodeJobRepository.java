package com.realtimestreamingpipeline.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TranscodeJobRepository extends JpaRepository<TranscodeJob, Long> {
    List<TranscodeJob> findByVideoId(Long videoId);
}
