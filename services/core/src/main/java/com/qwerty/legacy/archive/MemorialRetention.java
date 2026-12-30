package com.qwerty.legacy.archive;

import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.media.application.MediaService;
import com.qwerty.legacy.notify.Notifier;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Removes memorial content only after its configured retention deadline. */
@Component
public class MemorialRetention {
    private static final Logger log = LoggerFactory.getLogger(MemorialRetention.class);
    private final JdbcClient db;
    private final MediaService media;
    private final Audit audit;
    private final TransactionTemplate tx;
    private final Notifier notifier;

    public MemorialRetention(JdbcClient db, MediaService media, Audit audit, TransactionTemplate tx,
            Notifier notifier) {
        this.db = db;
        this.media = media;
        this.audit = audit;
        this.tx = tx;
        this.notifier = notifier;
    }

    record Upcoming(UUID id, UUID ownerId, String email, String name, OffsetDateTime expiresAt) {}

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    public void notifyUpcomingDeletion() {
        List<Upcoming> upcoming = db.sql("""
                select m.id,u.id as owner_id,u.email,m.full_name as name,m.retention_expires_at as expires_at
                from memorials m join users u on u.id=m.owner_id
                where m.state='EXPIRED' and m.purged_at is null
                  and m.retention_expires_at > now()
                  and m.retention_expires_at <= now() + interval '30 days'
                order by m.retention_expires_at limit 100""").query(Upcoming.class).list();
        for (Upcoming item : upcoming) {
            notifier.send(item.ownerId(), item.email(), "DLP-NOT046",
                    "retention-delete:" + item.id() + ":" + item.expiresAt(),
                    Map.of("name", item.name(), "date", item.expiresAt().toLocalDate().toString()));
        }
    }

    @Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT1M")
    public void purgeExpired() {
        List<UUID> due = db.sql("""
                select id from memorials
                where state='EXPIRED' and purged_at is null and retention_expires_at <= now()
                order by retention_expires_at limit 20""").query(UUID.class).list();
        for (UUID id : due) {
            try {
                tx.executeWithoutResult(status -> purgeOne(id));
            } catch (RuntimeException e) {
                log.error("Retention purge failed for memorial {}", id, e);
            }
        }
    }

    private void purgeOne(UUID id) {
        if (db.sql("""
                select id from memorials
                where id=? and state='EXPIRED' and purged_at is null and retention_expires_at <= now()
                for update skip locked""").param(id).query(UUID.class).optional().isEmpty()) {
            return;
        }
        media.purgeForRetention(id);
        db.sql("delete from sections where memorial_id=?").param(id).update();
        db.sql("delete from collaborators where memorial_id=?").param(id).update();
        db.sql("delete from tributes where memorial_id=?").param(id).update();
        db.sql("delete from shares where memorial_id=?").param(id).update();
        db.sql("""
                update restore_requests set status='REJECTED', message='', review_note='Content removed by retention policy'
                where memorial_id=? and status='PENDING'""").param(id).update();
        db.sql("""
                update restore_requests set message='', review_note=null where memorial_id=?""").param(id).update();
        int changed = db.sql("""
                update memorials set state='PURGED', full_name='Memorial content removed',
                  born_on=null, died_on=null, slug=null, preservation='NONE', visibility='LINK_ONLY',
                  access_code_hash=null, package_id=null, archive_package_id=null, retention_expires_at=null,
                  purged_at=now(), updated_at=now()
                where id=? and state='EXPIRED' and purged_at is null""").param(id).update();
        if (changed == 1) {
            audit.log(null, "RETENTION_PURGE", "MEMORIAL", id, "Content removed after configured retention period");
        }
    }
}
