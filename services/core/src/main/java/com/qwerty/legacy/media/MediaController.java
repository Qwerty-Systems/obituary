package com.qwerty.legacy.media;

import com.qwerty.legacy.storage.Storage;
import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/memorials/{memorialId}/media")
public class MediaController {
    private final JdbcClient db;
    private final MemorialAccess access;
    private final MediaService media;
    private final Storage storage;
    private final Audit audit;
    private final Scanner scanner;

    public MediaController(JdbcClient db, MemorialAccess access, MediaService media, Storage storage, Audit audit, Scanner scanner) {
        this.scanner = scanner;
        this.db = db;
        this.access = access;
        this.media = media;
        this.storage = storage;
        this.audit = audit;
    }

    record Meta(@NotNull @Size(max = 300) String caption, @NotNull @Size(max = 80) String album,
            @NotNull Integer position, @NotNull Boolean cover) {}

    @GetMapping
    Map<String, Object> list(User user, @PathVariable UUID memorialId) {
        access.editable(user, memorialId);
        return Map.of("items", media.list(memorialId), "usage", media.usage(memorialId),
                "limits", media.limits(memorialId));
    }

    @PostMapping
    @Transactional
    Map<String, UUID> upload(User user, @PathVariable UUID memorialId, @RequestParam("file") MultipartFile file)
            throws IOException {
        access.editable(user, memorialId);
        byte[] original = file.getBytes();
        scanner.check(original);
        var prepared = Files.prepare(original);
        String hash = sha256(original);
        // Serialise uploads per memorial so the quota cannot be raced past.
        db.sql("select id from memorials where id=? for update").param(memorialId).query(UUID.class).single();
        long same = db.sql("select count(*) from media where memorial_id=? and sha256=?")
                .params(memorialId, hash).query(Long.class).single();
        if (same > 0) {
            throw ApiException.conflict("That file is already on this memorial");
        }
        var used = media.usage(memorialId);
        boolean photo = "PHOTO".equals(prepared.kind());
        var after = new MediaService.Usage(used.photos() + (photo ? 1 : 0), used.videos() + (photo ? 0 : 1),
                used.bytes() + prepared.data().length);
        if (!media.limits(memorialId).covers(after)) {
            throw ApiException.conflict("This would exceed your photo, video or storage allowance");
        }
        UUID id = UUID.randomUUID();
        String key = memorialId + "/" + id + "." + prepared.extension();
        db.sql("""
                insert into media(id, memorial_id, kind, content_type, size_bytes, sha256, storage_key, position, cover)
                values (?,?,?,?,?,?,?,
                  (select coalesce(max(position),0)+1 from media where memorial_id=?),
                  ? and not exists (select 1 from media where memorial_id=? and cover))""")
                .params(id, memorialId, prepared.kind(), prepared.contentType(), prepared.data().length, hash, key,
                        memorialId, photo, memorialId)
                .update();
        storage.put(key, prepared.data(), prepared.contentType());
        audit.log(user.id(), "MEDIA_UPLOAD", "MEMORIAL", memorialId, id.toString());
        return Map.of("id", id);
    }

    @GetMapping("/{id}/file")
    ResponseEntity<Resource> file(User user, @PathVariable UUID memorialId, @PathVariable UUID id) {
        access.editable(user, memorialId);
        return media.serve(memorialId, id);
    }

    @PutMapping("/{id}")
    @Transactional
    void update(User user, @PathVariable UUID memorialId, @PathVariable UUID id, @Valid @RequestBody Meta meta) {
        access.editable(user, memorialId);
        if (meta.cover()) {
            db.sql("update media set cover=false where memorial_id=? and id<>?").params(memorialId, id).update();
        }
        int n = db.sql("""
                update media set caption=?, album=?, position=?, cover = ? and kind='PHOTO'
                where id=? and memorial_id=?""")
                .params(meta.caption(), meta.album(), meta.position(), meta.cover(), id, memorialId).update();
        if (n == 0) {
            throw ApiException.notFound("File not found");
        }
    }

    @DeleteMapping("/{id}")
    @Transactional
    void delete(User user, @PathVariable UUID memorialId, @PathVariable UUID id) {
        access.editable(user, memorialId);
        String key = db.sql("delete from media where id=? and memorial_id=? returning storage_key")
                .params(id, memorialId).query(String.class).optional()
                .orElseThrow(() -> ApiException.notFound("File not found"));
        storage.delete(key);
        audit.log(user.id(), "MEDIA_DELETE", "MEMORIAL", memorialId, id.toString());
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
