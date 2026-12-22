package com.qwerty.legacy.media.api;

import com.qwerty.legacy.media.application.MediaService;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class MediaResponses {
    private MediaResponses() {}

    public static ResponseEntity<Resource> of(MediaService.Download file) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(file.content());
    }
}
