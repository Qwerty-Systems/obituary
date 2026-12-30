package com.qwerty.legacy.media.application;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.media.domain.FileProcessor;
import com.qwerty.legacy.media.domain.FileScanner;
import com.qwerty.legacy.media.domain.Limits;
import com.qwerty.legacy.media.domain.MediaItem;
import com.qwerty.legacy.media.domain.MediaRepository;
import com.qwerty.legacy.media.domain.StoredFile;
import com.qwerty.legacy.media.domain.Usage;
import com.qwerty.legacy.media.domain.VideoTranscodeJob;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import com.qwerty.legacy.notify.Notifier;
import com.qwerty.legacy.storage.Storage;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MediaService {
    private final MediaRepository media;
    private final Storage storage;
    private final StoredFiles files;
    private final FileScanner scanner;
    private final FileProcessor processor;
    private final MemorialAccess access;
    private final Audit audit;
    private final JdbcClient db;
    private final Notifier notifier;

    MediaService(MediaRepository media, Storage storage, StoredFiles files, FileScanner scanner,
            FileProcessor processor, MemorialAccess access, Audit audit, JdbcClient db, Notifier notifier) {
        this.media = media;
        this.storage = storage;
        this.files = files;
        this.scanner = scanner;
        this.processor = processor;
        this.access = access;
        this.audit = audit;
        this.db = db;
        this.notifier = notifier;
    }

    public record Gallery(List<MediaItem> items, Usage usage, Limits limits) {}

    public record Download(String contentType, Resource content) {}

    public List<MediaItem> list(UUID memorialId) {
        return media.list(memorialId);
    }

    public Usage usage(UUID memorialId) {
        return media.usage(memorialId);
    }

    public Limits limits(UUID memorialId) {
        return media.packageLimits(memorialId).orElse(Limits.DRAFT);
    }

    public Gallery gallery(User user, UUID memorialId) {
        access.editable(user, memorialId);
        return new Gallery(list(memorialId), usage(memorialId), limits(memorialId));
    }

    /** Callers must already have checked the viewer's access. */
    public Download open(UUID memorialId, UUID mediaId) {
        StoredFile file = media.find(memorialId, mediaId)
                .orElseThrow(() -> ApiException.notFound("File not found"));
        return new Download(file.contentType(), storage.load(file.storageKey()));
    }

    public Download openForEditor(User user, UUID memorialId, UUID mediaId) {
        access.editable(user, memorialId);
        return open(memorialId, mediaId);
    }

    @Transactional
    public UUID upload(User user, UUID memorialId, byte[] original) {
        access.editable(user, memorialId);
        scanner.check(original);
        var prepared = processor.prepare(original);
        String hash = sha256(original);
        media.lockMemorial(memorialId);
        if (media.hasHash(memorialId, hash)) {
            throw ApiException.conflict("That file is already on this memorial");
        }
        Usage used = usage(memorialId);
        boolean photo = "PHOTO".equals(prepared.kind());
        var after = new Usage(used.photos() + (photo ? 1 : 0), used.videos() + (photo ? 0 : 1),
                used.bytes() + prepared.data().length);
        if (!limits(memorialId).covers(after)) {
            throw ApiException.conflict("This would exceed your photo, video or storage allowance");
        }
        UUID id = UUID.randomUUID();
        String key = memorialId + "/" + id + "." + prepared.extension();
        media.insert(id, memorialId, prepared, hash, key);
        storage.put(key, prepared.data(), prepared.contentType());
        audit.log(user.id(), "MEDIA_UPLOAD", "MEMORIAL", memorialId, id.toString());
        String memorialName = db.sql("select full_name from memorials where id=?").param(memorialId)
                .query(String.class).single();
        notifier.send(user.id(), user.email(), "DLP-NOT013", "media-upload:" + id,
                Map.of("mediaType", photo ? "photo" : "video", "name", memorialName));
        return id;
    }

    @Transactional
    public boolean storeVideoRendition(VideoTranscodeJob job, Path file, long sizeBytes) {
        media.lockMemorial(job.memorialId());
        Usage used = usage(job.memorialId());
        Usage after = new Usage(used.photos(), used.videos(), used.bytes() + sizeBytes);
        if (!limits(job.memorialId()).covers(after)) {
            media.failVideoTranscode(job.mediaId());
            return false;
        }
        String key = job.memorialId() + "/" + job.mediaId() + ".transcoded.mp4";
        storage.put(key, file, "video/mp4");
        if (!media.completeVideoTranscode(job.mediaId(), key, sizeBytes)) {
            storage.delete(key);
            return false;
        }
        return true;
    }

    @Transactional
    public void update(User user, UUID memorialId, UUID mediaId, String caption, String album, int position,
            boolean cover, String description) {
        access.editable(user, memorialId);
        if (cover) {
            media.clearOtherCovers(memorialId, mediaId);
        }
        if (!media.update(memorialId, mediaId, caption, album, position, cover, description)) {
            throw ApiException.notFound("File not found");
        }
    }

    @Transactional
    public void delete(User user, UUID memorialId, UUID mediaId) {
        access.editable(user, memorialId);
        String memorialName = db.sql("select full_name from memorials where id=?").param(memorialId)
                .query(String.class).single();
        List<String> keys = media.delete(memorialId, mediaId);
        if (keys.isEmpty()) {
            throw ApiException.notFound("File not found");
        }
        files.deleteAfterCommit(keys);
        audit.log(user.id(), "MEDIA_DELETE", "MEMORIAL", memorialId, mediaId.toString());
        notifier.send(user.id(), user.email(), "DLP-NOT017", "media-delete:" + mediaId,
                Map.of("name", memorialName));
    }

    @Transactional
    public void deleteForModeration(User user, UUID memorialId, UUID mediaId, String reason) {
        user.require("CONTENT_MODERATOR");
        List<String> keys = media.delete(memorialId, mediaId);
        if (keys.isEmpty()) {
            throw ApiException.notFound("File not found");
        }
        files.deleteAfterCommit(keys);
        audit.log(user.id(), "ADMIN_MEDIA_DELETE", "MEDIA", mediaId, reason);
    }

    @Transactional
    public void purgeForRetention(UUID memorialId) {
        files.deleteAfterCommit(media.deleteAll(memorialId));
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
