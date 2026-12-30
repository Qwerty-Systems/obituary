package com.qwerty.legacy.publish;

import com.qwerty.legacy.notify.Notifier;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Expires public access and queues the configured reminders. */
@Component
public class Lifecycle {
    private final JdbcClient db;
    private final Notifier notifier;

    public Lifecycle(JdbcClient db, Notifier notifier) {
        this.db = db;
        this.notifier = notifier;
    }

    record Due(UUID id, String fullName, UUID ownerId, String email, OffsetDateTime at) {}

    @Scheduled(fixedDelayString = "PT5M")
    public void run() {
        for (Due d : due("m.state='PUBLISHED' and m.access_ends_at <= now()", "m.access_ends_at")) {
            db.sql("""
                    update memorials m set state='EXPIRED', retention_expires_at =
                      case when (select value::int from settings where key='retention_days') = 0 then null
                        else greatest(m.access_ends_at, coalesce(m.archive_ends_at, m.access_ends_at))
                          + make_interval(days => (select value::int from settings where key='retention_days')) end
                    where m.id=? and m.purged_at is null""").param(d.id()).update();
            notify(d, "DLP-NOT025", "expired", java.util.Map.of("name", d.fullName()));
        }
        for (Due d : due("m.state='PUBLISHED' and not m.expiry_reminded and m.access_ends_at <= now() + make_interval(days => (select value::int from settings where key='expiry_reminder_days'))",
                "m.access_ends_at")) {
            db.sql("update memorials set expiry_reminded=true where id=?").param(d.id()).update();
            notify(d, "DLP-NOT024", "expiring", java.util.Map.of(
                    "name", d.fullName(), "date", d.at().toLocalDate().toString()));
        }
        for (Due d : due("m.preservation='ARCHIVED' and not m.archive_reminded and m.archive_ends_at <= now() + make_interval(days => (select value::int from settings where key='archive_reminder_days'))",
                "m.archive_ends_at")) {
            db.sql("update memorials set archive_reminded=true where id=?").param(d.id()).update();
            notify(d, "DLP-NOT042", "archive-expiring", java.util.Map.of(
                    "name", d.fullName(), "date", d.at().toLocalDate().toString()));
        }
    }

    // Both arguments are constants from this class, never user input.
    private java.util.List<Due> due(String where, String at) {
        return db.sql("select m.id, m.full_name, m.owner_id, u.email, " + at + " as at from memorials m "
                + "join users u on u.id=m.owner_id where " + where + " limit 200").query(Due.class).list();
    }

    private void notify(Due d, String event, String key, java.util.Map<String, String> values) {
        notifier.send(d.ownerId(), d.email(), event,
                key + ":" + d.id() + ":" + d.at().toEpochSecond(), values);
    }
}
