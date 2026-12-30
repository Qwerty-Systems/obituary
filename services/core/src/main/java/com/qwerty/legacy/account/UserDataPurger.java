package com.qwerty.legacy.account;

import com.qwerty.legacy.audit.Audit;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserDataPurger {
    private final JdbcClient db;
    private final Audit audit;

    public UserDataPurger(JdbcClient db, Audit audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public void purge(UUID actorId, UUID targetId, String email, String role) {
        db.sql("delete from payments where user_id=? or memorial_id in (select id from memorials where owner_id=?)")
                .params(targetId, targetId).update();
        db.sql("delete from notifications where user_id=?").param(targetId).update();
        db.sql("update audit_events set actor_id=null where actor_id=?").param(targetId).update();
        db.sql("delete from memorials where owner_id=?").param(targetId).update();
        db.sql("delete from users where id=?").param(targetId).update();
        audit.log(actorId, "AUTH0_USER_DELETED", "USER", targetId,
                "Auth0 identity and local account with owned application records permanently deleted",
                Map.of("before", Map.of("email", email, "role", role)));
    }
}
