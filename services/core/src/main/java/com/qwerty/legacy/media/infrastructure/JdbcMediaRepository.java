package com.qwerty.legacy.media.infrastructure;

import com.qwerty.legacy.media.domain.Limits;
import com.qwerty.legacy.media.domain.MediaItem;
import com.qwerty.legacy.media.domain.MediaRepository;
import com.qwerty.legacy.media.domain.PreparedFile;
import com.qwerty.legacy.media.domain.StoredFile;
import com.qwerty.legacy.media.domain.Usage;
import com.qwerty.legacy.media.domain.VideoTranscodeJob;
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
                select id, kind, content_type, size_bytes, caption, album, position, cover, description,
                  transcode_status from media
                where memorial_id=? order by cover desc, position, created_at""")
                .param(memorialId).query(MediaItem.class).list();
    }

    @Override
    public Usage usage(UUID memorialId) {
        return db.sql("""
                select count(*) filter (where kind='PHOTO') as photos, count(*) filter (where kind='VIDEO') as videos,
                coalesce(sum(size_bytes + coalesce(rendition_size_bytes,0)),0)::bigint as bytes
                from media where memorial_id=?""")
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
        return db.sql("""
                select coalesce(rendition_storage_key, storage_key) as storage_key,
                  case when rendition_storage_key is null then content_type else 'video/mp4' end as content_type
                from media where id=? and memorial_id=?""")
                .params(mediaId, memorialId).query(StoredFile.class).optional();
    }

    @Override
    public List<String> storageKeys(UUID memorialId) {
        return db.sql("""
                select storage_key from media where memorial_id=?
                union all
                select rendition_storage_key from media where memorial_id=? and rendition_storage_key is not null""")
                .params(memorialId, memorialId).query(String.class).list();
    }

    @Override
    public List<String> deleteAll(UUID memorialId) {
        return db.sql("""
                with deleted as (
                  delete from media where memorial_id=? returning storage_key, rendition_storage_key
                )
                select storage_key from deleted
                union all
                select rendition_storage_key from deleted where rendition_storage_key is not null""")
                .param(memorialId).query(String.class).list();
    }

    @Override
    public Optional<VideoTranscodeJob> claimVideoTranscode() {
        db.sql("""
                update media set transcode_status='PENDING', transcode_started_at=null
                where transcode_status='PROCESSING' and transcode_started_at < now() - interval '30 minutes'""")
                .update();
        return db.sql("""
                with next_video as (
                  select id from media where transcode_status='PENDING'
                  order by created_at, id limit 1 for update skip locked
                )
                update media m set transcode_status='PROCESSING', transcode_started_at=now()
                from next_video n where m.id=n.id
                returning m.id as media_id, m.memorial_id, m.storage_key as original_storage_key""")
                .query(VideoTranscodeJob.class).optional();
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
        if ("VIDEO".equals(file.kind())) {
            db.sql("update media set transcode_status='PENDING' where id=?").param(id).update();
        }
    }

    @Override
    public boolean completeVideoTranscode(UUID mediaId, String renditionKey, long sizeBytes) {
        return db.sql("""
                update media set rendition_storage_key=?, rendition_size_bytes=?, transcode_status='COMPLETED',
                  transcode_started_at=null where id=? and transcode_status='PROCESSING'""")
                .params(renditionKey, sizeBytes, mediaId).update() > 0;
    }

    @Override
    public void failVideoTranscode(UUID mediaId) {
        db.sql("""
                update media set transcode_status='FAILED', transcode_started_at=null
                where id=? and transcode_status='PROCESSING'""").param(mediaId).update();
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
    public List<String> delete(UUID memorialId, UUID mediaId) {
        return db.sql("""
                with deleted as (
                  delete from media where id=? and memorial_id=?
                  returning storage_key, rendition_storage_key
                )
                select storage_key from deleted
                union all
                select rendition_storage_key from deleted where rendition_storage_key is not null""")
                .params(mediaId, memorialId).query(String.class).list();
    }
}
