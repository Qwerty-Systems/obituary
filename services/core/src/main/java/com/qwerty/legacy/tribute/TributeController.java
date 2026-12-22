package com.qwerty.legacy.tribute;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The family's moderation queue. */
@RestController
@RequestMapping("/api/memorials/{memorialId}/tributes")
public class TributeController {
    private final JdbcClient db;
    private final MemorialAccess access;
    private final Audit audit;

    public TributeController(JdbcClient db, MemorialAccess access, Audit audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    record Tribute(UUID id, String name, String message, String status, boolean reported, OffsetDateTime createdAt) {}

    @GetMapping
    List<Tribute> list(User user, @PathVariable UUID memorialId) {
        access.editable(user, memorialId);
        return db.sql("""
                select id, name, message, status, reported, created_at from tributes
                where memorial_id=? order by created_at desc limit 500""").param(memorialId).query(Tribute.class).list();
    }

    @PostMapping("/{id}/{decision}")
    void decide(User user, @PathVariable UUID memorialId, @PathVariable UUID id, @PathVariable String decision) {
        access.owned(user, memorialId);
        String status = switch (decision) {
            case "approve" -> "APPROVED";
            case "reject" -> "REJECTED";
            default -> throw ApiException.badRequest("Use approve or reject");
        };
        int n = db.sql("update tributes set status=? where id=? and memorial_id=?").params(status, id, memorialId).update();
        if (n == 0) {
            throw ApiException.notFound("Tribute not found");
        }
        audit.log(user.id(), "TRIBUTE_" + status, "TRIBUTE", id, null);
    }
}
