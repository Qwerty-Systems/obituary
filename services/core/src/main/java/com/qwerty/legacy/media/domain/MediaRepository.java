package com.qwerty.legacy.media.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MediaRepository {
    List<MediaItem> list(UUID memorialId);
    Usage usage(UUID memorialId);
    Optional<Limits> packageLimits(UUID memorialId);
    Optional<StoredFile> find(UUID memorialId, UUID mediaId);
    List<String> storageKeys(UUID memorialId);
    List<String> deleteAll(UUID memorialId);
    Optional<VideoTranscodeJob> claimVideoTranscode();
    /** Holds a row lock so parallel uploads cannot race past the quota. */
    void lockMemorial(UUID memorialId);
    boolean hasHash(UUID memorialId, String sha256);
    void insert(UUID id, UUID memorialId, PreparedFile file, String sha256, String storageKey);
    boolean completeVideoTranscode(UUID mediaId, String renditionKey, long sizeBytes);
    void failVideoTranscode(UUID mediaId);
    void clearOtherCovers(UUID memorialId, UUID mediaId);
    boolean update(UUID memorialId, UUID mediaId, String caption, String album, int position, boolean cover,
            String description);
    List<String> delete(UUID memorialId, UUID mediaId);
}
