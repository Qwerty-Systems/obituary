package com.qwerty.legacy.media.domain;


public record PreparedFile(String kind, String contentType, String extension, byte[] data) {}
