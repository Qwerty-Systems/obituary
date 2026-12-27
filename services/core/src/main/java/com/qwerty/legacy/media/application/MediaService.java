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
import com.qwerty.legacy.memorial.application.MemorialAccess;
import com.qwerty.legacy.storage.Storage;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.Resource;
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

    MediaService(MediaRepository media, Storage storage, StoredFiles files, FileScanner scanner,
            FileProcessor processor, MemorialAccess access, Audit audit) {
        this.media = media;
        this.storage = storage;
        this.files = files;
        this.scanner = scanner;
        this.processor = processor;
        this.access = access;
        this.audit = audit;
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
        return id;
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
        String key = media.delete(memorialId, mediaId).orElseThrow(() -> ApiException.notFound("File not found"));
        files.deleteAfterCommit(List.of(key));
        audit.log(user.id(), "MEDIA_DELETE", "MEMORIAL", memorialId, mediaId.toString());
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
