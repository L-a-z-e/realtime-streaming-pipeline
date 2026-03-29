package com.realtimestreamingpipeline.service;

import com.realtimestreamingpipeline.domain.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class TranscodeService {

    private final S3Client s3Client;
    private final VideoRepository videoRepository;
    private final VideoVariantRepository variantRepository;
    private final TranscodeJobRepository jobRepository;

    @Value("${aws.s3.bucket.videos}")
    private String videoBucket;

    @Value("${aws.s3.bucket.hls}")
    private String hlsBucket;

    public record Resolution(String name, int width, int height, int bitrateKbps) {}

    private static final List<Resolution> RESOLUTIONS = List.of(
            new Resolution("1080p", 1920, 1080, 5000),
            new Resolution("720p", 1280, 720, 2500),
            new Resolution("480p", 854, 480, 1000),
            new Resolution("360p", 640, 360, 500)
    );

    public void processVideo(Long videoId, String s3Key) throws IOException, InterruptedException {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new IllegalArgumentException("Video not found: " + videoId));
        video.startProcessing();
        videoRepository.save(video);

        Path tempDir = Files.createTempDirectory("transcode-" + videoId);
        try {
            Path inputFile = downloadFromS3(s3Key, tempDir);

            for (Resolution res : RESOLUTIONS) {
                transcodeToHls(video, inputFile, res, tempDir);
            }

            generateMasterManifest(video, tempDir);

            int duration = probeDuration(inputFile);
            video.complete(duration);
            videoRepository.save(video);
        } catch (Exception e) {
            video.fail();
            videoRepository.save(video);
            throw e;
        } finally {
            deleteDirectory(tempDir);
        }
    }

    private Path downloadFromS3(String key, Path tempDir) throws IOException {
        Path inputFile = tempDir.resolve("input.mkv");
        s3Client.getObject(
                GetObjectRequest.builder().bucket(videoBucket).key(key).build(),
                inputFile
        );
        log.info("Downloaded {} to {}", key, inputFile);
        return inputFile;
    }

    void transcodeToHls(Video video, Path inputFile, Resolution res, Path tempDir)
            throws IOException, InterruptedException {
        Path resDir = tempDir.resolve(res.name());
        Files.createDirectories(resDir);

        String manifestKey = "hls/" + video.getId() + "/" + res.name() + "/playlist.m3u8";

        VideoVariant variant = VideoVariant.builder()
                .videoId(video.getId())
                .resolution(res.name())
                .codec("H.264")
                .bitrateKbps(res.bitrateKbps())
                .manifestKey(manifestKey)
                .build();
        variantRepository.save(variant);

        List<String> command = List.of(
                "ffmpeg", "-i", inputFile.toString(),
                "-vf", "scale=" + res.width() + ":" + res.height(),
                "-c:v", "libx264",
                "-b:v", res.bitrateKbps() + "k",
                "-c:a", "aac", "-b:a", "128k",
                "-hls_time", "6",
                "-hls_list_size", "0",
                "-hls_segment_filename", resDir.resolve("seg-%03d.ts").toString(),
                "-f", "hls",
                resDir.resolve("playlist.m3u8").toString(),
                "-y", "-loglevel", "warning"
        );

        log.info("Transcoding {} to {}", video.getId(), res.name());
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes());
        int exitCode = process.waitFor();

        if (exitCode != 0) {
            variant.fail();
            variantRepository.save(variant);
            throw new RuntimeException("FFmpeg failed for " + res.name() + ": " + output);
        }

        int segmentCount = uploadHlsFiles(resDir, "hls/" + video.getId() + "/" + res.name());
        variant.complete(segmentCount);
        variantRepository.save(variant);
        log.info("Completed {} for video {}: {} segments", res.name(), video.getId(), segmentCount);
    }

    private int uploadHlsFiles(Path dir, String prefix) throws IOException {
        int segmentCount = 0;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.toList()) {
                String key = prefix + "/" + file.getFileName().toString();
                String contentType = file.toString().endsWith(".m3u8")
                        ? "application/vnd.apple.mpegurl"
                        : "video/mp2t";
                s3Client.putObject(
                        PutObjectRequest.builder()
                                .bucket(hlsBucket)
                                .key(key)
                                .contentType(contentType)
                                .build(),
                        RequestBody.fromFile(file)
                );
                if (file.toString().endsWith(".ts")) segmentCount++;
            }
        }
        return segmentCount;
    }

    void generateMasterManifest(Video video, Path tempDir) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("#EXTM3U\n");

        List<VideoVariant> variants = variantRepository.findByVideoIdAndStatus(
                video.getId(), VariantStatus.COMPLETED);

        for (VideoVariant v : variants) {
            Resolution res = RESOLUTIONS.stream()
                    .filter(r -> r.name().equals(v.getResolution()))
                    .findFirst().orElseThrow();
            sb.append("#EXT-X-STREAM-INF:BANDWIDTH=")
                    .append(res.bitrateKbps() * 1000)
                    .append(",RESOLUTION=")
                    .append(res.width()).append("x").append(res.height())
                    .append("\n");
            sb.append(v.getResolution()).append("/playlist.m3u8\n");
        }

        String masterKey = "hls/" + video.getId() + "/master.m3u8";
        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(hlsBucket)
                        .key(masterKey)
                        .contentType("application/vnd.apple.mpegurl")
                        .build(),
                RequestBody.fromString(sb.toString())
        );
        log.info("Master manifest uploaded: {}", masterKey);
    }

    private int probeDuration(Path inputFile) {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "ffprobe", "-v", "error",
                    "-show_entries", "format=duration",
                    "-of", "default=noprint_wrappers=1:nokey=1",
                    inputFile.toString()
            );
            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes()).trim();
            process.waitFor();
            return (int) Double.parseDouble(output);
        } catch (Exception e) {
            log.warn("Failed to probe duration", e);
            return 0;
        }
    }

    private void deleteDirectory(Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                    });
        } catch (IOException ignored) {}
    }
}
