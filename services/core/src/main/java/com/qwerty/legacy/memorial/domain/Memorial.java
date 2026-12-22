package com.qwerty.legacy.memorial.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record Memorial(UUID id, UUID ownerId, UUID templateId, String fullName, LocalDate bornOn, LocalDate diedOn,
        String accent, String font, String layout, String state, boolean suspendedByAdmin, String preservation,
        String visibility, boolean tributesEnabled, boolean tributesModerated, UUID packageId, String slug,
        OffsetDateTime publishedAt, OffsetDateTime accessEndsAt, OffsetDateTime archiveEndsAt, long visits,
        OffsetDateTime createdAt, OffsetDateTime updatedAt) {

    public boolean isLive() {
        return "PUBLISHED".equals(state) && accessEndsAt != null && accessEndsAt.isAfter(OffsetDateTime.now());
    }
}
