package com.qwerty.legacy.memorial;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record Memorial(UUID id, UUID ownerId, UUID templateId, String fullName, LocalDate bornOn, LocalDate diedOn,
        String accent, String font, String layout, String state, boolean suspendedByAdmin, String preservation,
        String visibility, boolean tributesEnabled, boolean tributesModerated, UUID packageId, String slug,
        OffsetDateTime publishedAt, OffsetDateTime accessEndsAt, OffsetDateTime archiveEndsAt, long visits,
        OffsetDateTime createdAt, OffsetDateTime updatedAt) {

    public static final String COLUMNS = """
            id, owner_id, template_id, full_name, born_on, died_on, accent, font, layout, state, suspended_by_admin,
            preservation, visibility, tributes_enabled, tributes_moderated, package_id, slug, published_at,
            access_ends_at, archive_ends_at, visits, created_at, updated_at""";

    public boolean isLive() {
        return "PUBLISHED".equals(state) && accessEndsAt != null && accessEndsAt.isAfter(OffsetDateTime.now());
    }
}
