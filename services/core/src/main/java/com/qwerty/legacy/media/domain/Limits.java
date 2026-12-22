package com.qwerty.legacy.media.domain;


public record Limits(int maxPhotos, int maxVideos, int storageMb) {
    /** Allowance before a package is bought, so families can prepare in full. */
    public static final Limits DRAFT = new Limits(50, 3, 1000);

    public boolean covers(Usage u) {
        return u.photos() <= maxPhotos && u.videos() <= maxVideos && u.bytes() <= storageMb * 1024L * 1024L;
    }
}
