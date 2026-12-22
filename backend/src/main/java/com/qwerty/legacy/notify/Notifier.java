package com.qwerty.legacy.notify;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Outbox: rows are written in the caller's transaction and sent later. */
@Service
public class Notifier {
    private static final Logger log = LoggerFactory.getLogger(Notifier.class);
    private final JdbcClient db;
    private final ObjectProvider<JavaMailSender> mail;
    private final String mode;
    private final String from;

    public Notifier(JdbcClient db, ObjectProvider<JavaMailSender> mail,
            @Value("${app.notify.email}") String mode, @Value("${app.notify.from}") String from) {
        this.db = db;
        this.mail = mail;
        this.mode = mode;
        this.from = from;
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

    record Queued(UUID id, String recipient, String event, String subject, String body) {}

    // Single-instance dispatcher. Running several replicas needs row locking here.
    @Scheduled(fixedDelayString = "PT10S")
    void dispatch() {
        for (Queued n : db.sql("""
                select id, recipient, event, subject, body from notifications
                where status = 'QUEUED' order by created_at limit 20""").query(Queued.class).list()) {
            try {
                if ("smtp".equals(mode)) {
                    SimpleMailMessage m = new SimpleMailMessage();
                    m.setFrom(from);
                    m.setTo(n.recipient());
                    m.setSubject(n.subject());
                    m.setText(n.body());
                    mail.getObject().send(m);
                } else {
                    log.info("notification {} {} (email sending is in log mode)", n.event(), n.id());
                }
                db.sql("update notifications set status='SENT', attempts=attempts+1 where id=?").param(n.id()).update();
            } catch (RuntimeException e) {
                log.warn("notification {} failed: {}", n.id(), e.getMessage());
                db.sql("""
                        update notifications set attempts=attempts+1,
                        status = case when attempts >= 4 then 'FAILED' else 'QUEUED' end where id=?""")
                        .param(n.id()).update();
            }
        }
    }
}
