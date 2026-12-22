package com.qwerty.notification;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Sends queued outbox rows. Row locks let several replicas run safely. */
@Component
public class Dispatcher {
    private static final Logger log = LoggerFactory.getLogger(Dispatcher.class);
    private final JdbcClient db;
    private final ObjectProvider<JavaMailSender> mail;
    private final MeterRegistry metrics;
    private final String mode;
    private final String from;

    public Dispatcher(JdbcClient db, ObjectProvider<JavaMailSender> mail, MeterRegistry metrics,
            @Value("${app.notify.email}") String mode, @Value("${app.notify.from}") String from) {
        this.db = db;
        this.mail = mail;
        this.metrics = metrics;
        this.mode = mode;
        this.from = from;
    }

    record Queued(UUID id, String recipient, String event, String subject, String body) {}

    @Scheduled(fixedDelayString = "PT10S")
    @Transactional
    public void dispatch() {
        for (Queued n : db.sql("""
                select id, recipient, event, subject, body from notifications
                where status = 'QUEUED' order by created_at limit 20
                for update skip locked""").query(Queued.class).list()) {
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
                metrics.counter("notifications.dispatched", "result", "sent").increment();
            } catch (RuntimeException e) {
                log.warn("notification {} failed: {}", n.id(), e.getMessage());
                db.sql("""
                        update notifications set attempts=attempts+1,
                        status = case when attempts >= 4 then 'FAILED' else 'QUEUED' end where id=?""")
                        .param(n.id()).update();
                metrics.counter("notifications.dispatched", "result", "error").increment();
            }
        }
    }
}
