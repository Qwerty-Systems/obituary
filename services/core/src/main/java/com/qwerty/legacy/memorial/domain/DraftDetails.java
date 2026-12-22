package com.qwerty.legacy.memorial.domain;

import java.time.LocalDate;
import java.util.UUID;

public record DraftDetails(UUID templateId, String fullName, LocalDate bornOn, LocalDate diedOn,
        String accent, String font, String layout) {

    public boolean datesInOrder() {
        return bornOn == null || diedOn == null || !diedOn.isBefore(bornOn);
    }
}
