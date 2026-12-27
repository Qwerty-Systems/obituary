package com.qwerty.legacy.media.infrastructure;

import com.qwerty.legacy.media.domain.Limits;
import com.qwerty.legacy.media.domain.MediaItem;
import com.qwerty.legacy.media.domain.MediaRepository;
import com.qwerty.legacy.media.domain.PreparedFile;
import com.qwerty.legacy.media.domain.StoredFile;
import com.qwerty.legacy.media.domain.Usage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMediaRepository implements MediaRepository {
    private final JdbcClient db;

    JdbcMediaRepository(JdbcClient db) {
        this.db = db;
    }

    @Override
    public List<MediaItem> list(UUID memorialId) {
        return db.sql("""
                select id, kind, content_type, size_bytes, caption, album, position, cover, description from media
                where memorial_id=? order by cover desc, position, created_at""")
                .param(memorialId).query(MediaItem.class).list();
    }

    @Override
    public Usage usage(UUID memorialId) {
        return db.sql("""
                select count(*) filter (where kind='PHOTO') as photos, count(*) filter (where kind='VIDEO') as videos,
                coalesce(sum(size_bytes),0)::bigint as bytes from media where memorial_id=?""")
                .param(memorialId).query(Usage.class).single();
    }

    @Override
    public Optional<Limits> packageLimits(UUID memorialId) {
        return db.sql("""
                select p.max_photos, p.max_videos, p.storage_mb from memorials m join packages p on p.id=m.package_id
                where m.id=?""").param(memorialId).query(Limits.class).optional();
    }

    @Override
    public Optional<StoredFile> find(UUID memorialId, UUID mediaId) {
        return db.sql("select storage_key, content_type from media where id=? and memorial_id=?")
                .params(mediaId, memorialId).query(StoredFile.class).optional();
    }

    @Override
    public List<String> storageKeys(UUID memorialId) {
        return db.sql("select storage_key from media where memorial_id=?").param(memorialId).query(String.class).list();
    }

    @Override
    public void lockMemorial(UUID memorialId) {
        db.sql("select id from memorials where id=? for update").param(memorialId).query(UUID.class).single();
    }

    @Override
    public boolean hasHash(UUID memorialId, String sha256) {
        return db.sql("select count(*) from media where memorial_id=? and sha256=?")
                .params(memorialId, sha256).query(Long.class).single() > 0;
    }

    @Override
    public void insert(UUID id, UUID memorialId, PreparedFile file, String sha256, String storageKey) {
        db.sql("""
                insert into media(id, memorial_id, kind, content_type, size_bytes, sha256, storage_key, position, cover)
                values (?,?,?,?,?,?,?,
                  (select coalesce(max(position),0)+1 from media where memorial_id=?),
                  ? and not exists (select 1 from media where memorial_id=? and cover))""")
                .params(id, memorialId, file.kind(), file.contentType(), file.data().length, sha256, storageKey,
                        memorialId, "PHOTO".equals(file.kind()), memorialId)
                .update();
    }

    @Override
    public void clearOtherCovers(UUID memorialId, UUID mediaId) {
        db.sql("update media set cover=false where memorial_id=? and id<>?").params(memorialId, mediaId).update();
    }

    @Override
    public boolean update(UUID memorialId, UUID mediaId, String caption, String album, int position, boolean cover,
            String description) {
        return db.sql("""
                update media set caption=?, album=?, position=?, cover = ? and kind='PHOTO',
                description=coalesce(?, description)
                where id=? and memorial_id=?""")
                .params(caption, album, position, cover, description, mediaId, memorialId).update() > 0;
    }

    @Override
    public Optional<String> delete(UUID memorialId, UUID mediaId) {
        return db.sql("delete from media where id=? and memorial_id=? returning storage_key")
                .params(mediaId, memorialId).query(String.class).optional();
    }
}
