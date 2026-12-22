package com.qwerty.legacy.account;

import com.qwerty.legacy.common.ApiException;
import java.time.OffsetDateTime;
import java.util.UUID;

public record User(UUID id, String email, String fullName, String mobile, String role, String status,
        OffsetDateTime termsAcceptedAt) {

    public boolean isAdmin() {
        return !"FAMILY".equals(role);
    }

    /** SYSTEM_ADMIN passes every role check. */
    public void require(String... roles) {
        if ("SYSTEM_ADMIN".equals(role)) {
            return;
        }
        for (String r : roles) {
            if (r.equals(role)) {
                return;
            }
        }
        throw ApiException.forbidden("Your role does not allow this");
    }

    public void requireTerms() {
        if (termsAcceptedAt == null) {
            throw ApiException.forbidden("Accept the terms and privacy policy first");
        }
    }
}
