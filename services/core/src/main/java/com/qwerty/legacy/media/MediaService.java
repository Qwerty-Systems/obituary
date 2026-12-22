package com.qwerty.legacy.media;

import com.qwerty.legacy.storage.Storage;
import com.qwerty.legacy.common.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class MediaService {
    private final JdbcClient db;
    private final Storage storage;

    public MediaService(JdbcClient db, Storage storage) {
        this.db = db;
        this.storage = storage;
    }

    public record Item(UUID id, String kind, String contentType, long sizeBytes, String caption, String album,
            int position, boolean cover) {}

    public record Usage(long photos, long videos, long bytes) {}

    public record Limits(int maxPhotos, int maxVideos, int storageMb) {
        /** Allowance before a package is bought, so families can prepare in full. */
        static final Limits DRAFT = new Limits(50, 3, 1000);

        public boolean covers(Usage u) {
            return u.photos() <= maxPhotos && u.videos() <= maxVideos && u.bytes() <= storageMb * 1024L * 1024L;
        }
    }

    public List<Item> list(UUID memorialId) {
        return db.sql("""
                select id, kind, content_type, size_bytes, caption, album, position, cover from media
                where memorial_id=? order by cover desc, position, created_at""").param(memorialId).query(Item.class).list();
    }

    public Usage usage(UUID memorialId) {
        return db.sql("""
                select count(*) filter (where kind='PHOTO') as photos, count(*) filter (where kind='VIDEO') as videos,
                coalesce(sum(size_bytes),0)::bigint as bytes from media where memorial_id=?""")
                .param(memorialId).query(Usage.class).single();
    }

    public Limits limits(UUID memorialId) {
        return db.sql("""
                select p.max_photos, p.max_videos, p.storage_mb from memorials m join packages p on p.id=m.package_id
                where m.id=?""").param(memorialId).query(Limits.class).optional().orElse(Limits.DRAFT);
    }

    /** Serve a file. Callers must already have checked the viewer's access. */
    public ResponseEntity<Resource> serve(UUID memorialId, UUID mediaId) {
        record Stored(String storageKey, String contentType) {}
        Stored s = db.sql("select storage_key, content_type from media where id=? and memorial_id=?")
                .params(mediaId, memorialId).query(Stored.class).optional()
                .orElseThrow(() -> ApiException.notFound("File not found"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(s.contentType()))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(storage.load(s.storageKey()));
    }
}
