package com.qwerty.legacy.memorial.domain;

import java.util.UUID;

/** Published before a memorial is removed, so other features can clean up what they hold. */
public record MemorialDeleting(UUID memorialId) {}
