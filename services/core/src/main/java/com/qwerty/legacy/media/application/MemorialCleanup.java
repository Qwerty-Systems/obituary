package com.qwerty.legacy.media.application;

import com.qwerty.legacy.media.domain.MediaRepository;
import com.qwerty.legacy.memorial.domain.MemorialDeleting;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class MemorialCleanup {
    private final MediaRepository media;
    private final StoredFiles files;

    MemorialCleanup(MediaRepository media, StoredFiles files) {
        this.media = media;
        this.files = files;
    }

    @EventListener
    void on(MemorialDeleting event) {
        files.deleteAfterCommit(media.storageKeys(event.memorialId()));
    }
}
