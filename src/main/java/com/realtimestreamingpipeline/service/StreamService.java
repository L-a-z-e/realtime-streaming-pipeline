package com.realtimestreamingpipeline.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

@Service
@RequiredArgsConstructor
public class StreamService {

    private final S3Client s3Client;

    @Value("${aws.s3.bucket.hls}")
    private String hlsBucket;

    public byte[] getMasterManifest(Long videoId) {
        return getS3Object("hls/" + videoId + "/master.m3u8");
    }

    public byte[] getVariantManifest(Long videoId, String resolution) {
        return getS3Object("hls/" + videoId + "/" + resolution + "/playlist.m3u8");
    }

    public byte[] getSegment(Long videoId, String resolution, String segment) {
        return getS3Object("hls/" + videoId + "/" + resolution + "/" + segment);
    }

    public String getPlayerHtml(Long videoId) {
        return """
                <!DOCTYPE html>
                <html>
                <head>
                    <title>Video Player - %d</title>
                    <script src="https://cdn.jsdelivr.net/npm/hls.js@latest"></script>
                    <style>
                        body { margin: 0; background: #000; display: flex; justify-content: center; align-items: center; height: 100vh; flex-direction: column; }
                        video { max-width: 90vw; max-height: 80vh; }
                        #info { color: #fff; font-family: monospace; margin-top: 10px; }
                    </style>
                </head>
                <body>
                    <video id="video" controls></video>
                    <div id="info"></div>
                    <script>
                        const video = document.getElementById('video');
                        const info = document.getElementById('info');
                        const src = '/api/videos/%d/stream/master.m3u8';
                       \s
                        if (Hls.isSupported()) {
                            const hls = new Hls({ debug: false });
                            hls.loadSource(src);
                            hls.attachMedia(video);
                            hls.on(Hls.Events.MANIFEST_PARSED, () => video.play());
                            hls.on(Hls.Events.LEVEL_SWITCHED, (_, data) => {
                                const level = hls.levels[data.level];
                                info.textContent = `Quality: ${level.width}x${level.height} @ ${Math.round(level.bitrate/1000)}kbps`;
                            });
                        } else if (video.canPlayType('application/vnd.apple.mpegurl')) {
                            video.src = src;
                            video.addEventListener('loadedmetadata', () => video.play());
                        }
                    </script>
                </body>
                </html>
                """.formatted(videoId, videoId);
    }

    private byte[] getS3Object(String key) {
        ResponseBytes<GetObjectResponse> response = s3Client.getObjectAsBytes(
                GetObjectRequest.builder()
                        .bucket(hlsBucket)
                        .key(key)
                        .build()
        );
        return response.asByteArray();
    }
}
