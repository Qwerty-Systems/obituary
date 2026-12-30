package com.qwerty.legacy.notify;

import java.util.UUID;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Outbox: rows are written in the caller's transaction; the notification service sends them. */
@Service
public class Notifier {
    private final JdbcClient db;

    public Notifier(JdbcClient db) {
        this.db = db;
    }

    record Template(String subject, String body, String smsBody, boolean emailEnabled,
            boolean inAppEnabled, boolean smsEnabled) {}
    record Recipient(UUID id, String email) {}

    public void sendToRole(String role, String event, String dedupeKey, Map<String, String> values) {
        if (!Set.of("SYSTEM_ADMIN", "CONTENT_MODERATOR", "SUPPORT_ADMIN", "FINANCE_ADMIN").contains(role)) {
            throw new IllegalArgumentException("Unsupported notification recipient role");
        }
        for (Recipient recipient : db.sql("""
                select id,email from users where role=? and status='ACTIVE' order by id""")
                .param(role).query(Recipient.class).list()) {
            send(recipient.id(), recipient.email(), event, dedupeKey + ":" + recipient.id(), values);
        }
    }

    /** Queue enabled channels using the administrator-managed event template. */
    public void send(UUID userId, String email, String event, String dedupeKey, Map<String, String> values) {
        Template template = db.sql("""
                select subject,body,sms_body,email_enabled,in_app_enabled,sms_enabled
                from notification_templates where event=?""").param(event).query(Template.class).optional()
                .orElseThrow(() -> new IllegalStateException("No notification template configured for " + event));
        String subject = render(template.subject(), values);
        String body = render(template.body(), values);
        String smsBody = render(template.smsBody().isBlank() ? template.body() : template.smsBody(), values);
        if (template.emailEnabled()) {
            insert(userId, "EMAIL", email, event, dedupeKey + ":email", subject, body, smsBody, "QUEUED");
        }
        if (userId != null && template.inAppEnabled()) {
            insert(userId, "IN_APP", email, event, dedupeKey + ":app", subject, body, smsBody, "SENT");
        }
        if (userId != null && template.smsEnabled()
                && db.sql("select value from settings where key='sms_enabled'").query(String.class)
                        .optional().map(Boolean::parseBoolean).orElse(false)) {
            db.sql("select mobile from users where id=? and coalesce(mobile,'')<>?")
                    .params(userId, "").query(String.class).optional()
                    .ifPresent(mobile -> insert(userId, "SMS", mobile, event, dedupeKey + ":sms",
                            subject, smsBody, smsBody, "QUEUED"));
        }
    }

    private void insert(UUID userId, String channel, String to, String event, String key,
            String subject, String body, String smsBody, String status) {
        db.sql("""
                insert into notifications(user_id,channel,recipient,event,dedupe_key,subject,body,sms_body,status)
                values (?,?,?,?,?,?,?,?,?) on conflict (dedupe_key) do nothing""")
                .params(userId, channel, to, event, key, subject, body, smsBody, status)
                .update();
    }

    private static String render(String template, Map<String, String> values) {
        String rendered = template;
        for (var entry : values.entrySet()) {
            rendered = rendered.replace("{{" + entry.getKey() + "}}", entry.getValue());
        }
        return rendered;
    }
}
