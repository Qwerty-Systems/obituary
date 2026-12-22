package com.qwerty.legacy.memorial.domain;

import java.util.UUID;

public record Template(UUID id, String name, String category, String layout, String accent, String font, int tier) {}
