package com.realtimestreamingpipeline.controller;

import com.realtimestreamingpipeline.service.StreamService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/videos")
@RequiredArgsConstructor
public class StreamController {

    private final StreamService streamService;

    @GetMapping("/{videoId}/stream/master.m3u8")
    public ResponseEntity<byte[]> getMasterManifest(@PathVariable Long videoId) {
        byte[] manifest = streamService.getMasterManifest(videoId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "application/vnd.apple.mpegurl")
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=5")
                .body(manifest);
    }

    @GetMapping("/{videoId}/stream/{resolution}/playlist.m3u8")
    public ResponseEntity<byte[]> getVariantManifest(
            @PathVariable Long videoId,
            @PathVariable String resolution) {
        byte[] manifest = streamService.getVariantManifest(videoId, resolution);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "application/vnd.apple.mpegurl")
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=5")
                .body(manifest);
    }

    @GetMapping("/{videoId}/stream/{resolution}/{segment}")
    public ResponseEntity<byte[]> getSegment(
            @PathVariable Long videoId,
            @PathVariable String resolution,
            @PathVariable String segment) {
        byte[] data = streamService.getSegment(videoId, resolution, segment);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "video/mp2t")
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=604800")
                .body(data);
    }

    @GetMapping("/{videoId}/player")
    public ResponseEntity<String> getPlayer(@PathVariable Long videoId) {
        String html = streamService.getPlayerHtml(videoId);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(html);
    }
}
