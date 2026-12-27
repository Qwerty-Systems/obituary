package com.qwerty.legacy.publish;

import com.qwerty.legacy.notify.Notifier;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Expiry and reminders. Expiry hides a memorial and never deletes anything. */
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
            db.sql("update memorials set state='EXPIRED' where id=?").param(d.id()).update();
            notify(d, "DLP-NOT025", "expired", "Public access has ended",
                    "The memorial for " + d.fullName() + " is no longer public. Your content is kept; you can extend access.");
        }
        for (Due d : due("m.state='PUBLISHED' and not m.expiry_reminded and m.access_ends_at <= now() + make_interval(days => (select value::int from settings where key='expiry_reminder_days'))",
                "m.access_ends_at")) {
            db.sql("update memorials set expiry_reminded=true where id=?").param(d.id()).update();
            notify(d, "DLP-NOT024", "expiring", "Public access ends soon",
                    "Public access to " + d.fullName() + "'s memorial ends on " + d.at().toLocalDate() + ".");
        }
        for (Due d : due("m.preservation='ARCHIVED' and not m.archive_reminded and m.archive_ends_at <= now() + make_interval(days => (select value::int from settings where key='archive_reminder_days'))",
                "m.archive_ends_at")) {
            db.sql("update memorials set archive_reminded=true where id=?").param(d.id()).update();
            notify(d, "DLP-NOT042", "archive-expiring", "Archive period ending",
                    "The archive for " + d.fullName() + " ends on " + d.at().toLocalDate() + ". Extend it to keep preserving it.");
        }
    }

    // Both arguments are constants from this class, never user input.
    private java.util.List<Due> due(String where, String at) {
        return db.sql("select m.id, m.full_name, m.owner_id, u.email, " + at + " as at from memorials m "
                + "join users u on u.id=m.owner_id where " + where + " limit 200").query(Due.class).list();
    }

    private void notify(Due d, String event, String key, String subject, String body) {
        notifier.send(d.ownerId(), d.email(), event, key + ":" + d.id() + ":" + d.at().toEpochSecond(), subject, body);
    }
}
