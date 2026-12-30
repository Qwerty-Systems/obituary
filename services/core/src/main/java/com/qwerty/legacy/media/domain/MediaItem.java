package com.qwerty.legacy.media.domain;

import java.util.UUID;

public record MediaItem(UUID id, String kind, String contentType, long sizeBytes, String caption, String album,
        int position, boolean cover, String description, String transcodeStatus) {}
