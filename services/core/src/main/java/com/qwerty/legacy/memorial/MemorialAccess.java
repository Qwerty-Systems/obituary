package com.qwerty.legacy.memorial;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.common.ApiException;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Object-level authorisation. Strangers get "not found" so ids reveal nothing. */
@Component
public class MemorialAccess {
    private final JdbcClient db;

    public MemorialAccess(JdbcClient db) {
        this.db = db;
    }

    public Memorial find(UUID id) {
        return db.sql("select " + Memorial.COLUMNS + " from memorials where id=?").param(id)
                .query(Memorial.class).optional().orElseThrow(() -> ApiException.notFound("Memorial not found"));
    }

    /** Owner or invited contributor. */
    public Memorial editable(User user, UUID id) {
        Memorial m = find(id);
        if (m.ownerId().equals(user.id())) {
            return m;
        }
        long invited = db.sql("select count(*) from collaborators where memorial_id=? and email=lower(?)")
                .params(id, user.email()).query(Long.class).single();
        if (invited == 0) {
            throw ApiException.notFound("Memorial not found");
        }
        return m;
    }

    public Memorial owned(User user, UUID id) {
        Memorial m = editable(user, id);
        if (!m.ownerId().equals(user.id())) {
            throw ApiException.forbidden("Only the memorial owner can do this");
        }
        return m;
    }
}
