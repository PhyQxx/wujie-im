package com.wujie.im.controller;

import com.wujie.im.common.RateLimit;
import com.wujie.im.common.Result;
import com.wujie.im.service.AvatarService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/upload/avatar")
@RequiredArgsConstructor
public class AvatarController {
    private final AvatarService avatars;

    @PostMapping
    @RateLimit
    public Result<Map<String, String>> upload(@RequestParam("file") MultipartFile file) {
        return Result.success(Map.of("url", "/api/upload/avatar/" + avatars.upload(file)));
    }

    @GetMapping(value = "/{id:[0-9a-f-]{36}}", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> image(@PathVariable String id) {
        byte[] image = avatars.find(id);
        if (image == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.IMAGE_PNG)
                .body(image);
    }
}
