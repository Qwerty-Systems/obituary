package com.qwerty.legacy.audit;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Append-only record of significant actions (FR070). */
@Component
public class Audit {
    private final JdbcClient db;

    public Audit(JdbcClient db) {
        this.db = db;
    }

    public void log(UUID actor, String action, String type, Object objectId, String detail) {
        db.sql("insert into audit_events(actor_id, action, object_type, object_id, detail) values (?,?,?,?,?)")
                .params(actor, action, type, objectId == null ? null : objectId.toString(), detail)
                .update();
    }
}
