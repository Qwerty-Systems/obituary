package com.qwerty.legacy.media.domain;

import java.util.UUID;

public record VideoTranscodeJob(UUID mediaId, UUID memorialId, String originalStorageKey) {}
