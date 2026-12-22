package com.qwerty.legacy.notify;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Outbox: rows are written in the caller's transaction; the notification service sends them. */
@Service
public class Notifier {
    private final JdbcClient db;

    public Notifier(JdbcClient db) {
        this.db = db;
    }

    /** Queue an email and an in-app notice. The same dedupeKey is only ever queued once. */
    public void send(UUID userId, String email, String event, String dedupeKey, String subject, String body) {
        insert(userId, "EMAIL", email, event, dedupeKey + ":email", subject, body, "QUEUED");
        if (userId != null) {
            insert(userId, "IN_APP", email, event, dedupeKey + ":app", subject, body, "SENT");
        }
    }

    private void insert(UUID userId, String channel, String to, String event, String key,
            String subject, String body, String status) {
        db.sql("""
                insert into notifications(user_id, channel, recipient, event, dedupe_key, subject, body, status)
                values (?,?,?,?,?,?,?,?) on conflict (dedupe_key) do nothing""")
                .params(userId, channel, to, event, key, subject, body, status)
                .update();
    }
}
