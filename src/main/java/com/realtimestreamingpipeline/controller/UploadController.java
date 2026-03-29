package com.realtimestreamingpipeline.controller;

import com.realtimestreamingpipeline.dto.*;
import com.realtimestreamingpipeline.service.UploadService;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/uploads")
@RequiredArgsConstructor
public class UploadController {

    private final UploadService uploadService;
    private final Bulkhead uploadBulkhead;

    @PostMapping("/init")
    public ResponseEntity<UploadInitResponse> initUpload(@RequestBody UploadInitRequest request) {
        return Bulkhead.decorateSupplier(uploadBulkhead,
                () -> ResponseEntity.ok(uploadService.initMultipartUpload(request))
        ).get();
    }

    @ExceptionHandler(BulkheadFullException.class)
    public ResponseEntity<String> handleBulkheadFull(BulkheadFullException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body("Too many concurrent uploads. Please try again later.");
    }

    @PostMapping("/complete")
    public ResponseEntity<UploadCompleteResponse> completeUpload(@RequestBody UploadCompleteRequest request) {
        return ResponseEntity.ok(uploadService.completeMultipartUpload(request));
    }
}
