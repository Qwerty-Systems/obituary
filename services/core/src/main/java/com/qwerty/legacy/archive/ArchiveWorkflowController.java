package com.qwerty.legacy.archive;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import com.qwerty.legacy.notify.Notifier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ArchiveWorkflowController {
    private final JdbcClient db;
    private final MemorialAccess access;
    private final Audit audit;
    private final Notifier notifier;

    public ArchiveWorkflowController(JdbcClient db, MemorialAccess access, Audit audit, Notifier notifier) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.notifier = notifier;
    }

    record Request(@Size(max = 1000) String message) {}
    record RestoreStatus(UUID id, String status, OffsetDateTime requestedAt, String message) {}
    record PendingRestore(UUID id, UUID memorialId, String memorialName, String ownerEmail,
            String message, OffsetDateTime requestedAt) {}
    record RestoreState(UUID id, UUID memorialId, String status) {}
    record RestoreOwner(UUID id, String email, String memorialName) {}
    record Review(@NotBlank @Size(max = 500) String note) {}

    @PostMapping("/api/memorials/{id}/restore-requests")
    @Transactional
    RestoreStatus request(User user, @PathVariable UUID id, @Valid @RequestBody Request request) {
        var memorial = access.owned(user, id);
        db.sql("select id from memorials where id=? for update").param(id).query(UUID.class).single();
        String state = db.sql("select state from memorials where id=? and purged_at is null")
                .param(id).query(String.class).optional()
                .orElseThrow(() -> ApiException.conflict("This memorial has passed its retention period"));
        String preservation = db.sql("select preservation from memorials where id=?").param(id).query(String.class).single();
        if (!"EXPIRED".equals(state) && !"ARCHIVED".equals(preservation)) {
            throw ApiException.conflict("Only expired or archived memorials can be restored");
        }
        if (db.sql("select count(*) from restore_requests where memorial_id=? and status='PENDING'")
                .param(id).query(Long.class).single() > 0) {
            throw ApiException.conflict("A restoration request is already awaiting review");
        }
        boolean immediate = "IMMEDIATE".equals(db.sql("select value from settings where key='archive_restore_mode'")
                .query(String.class).single());
        UUID requestId = db.sql("""
                insert into restore_requests(memorial_id,user_id,message,status,reviewed_at)
                values (?,?,?,?,case when ? then now() else null end) returning id""")
                .params(id, user.id(), request.message() == null ? "" : request.message(),
                        immediate ? "APPROVED" : "PENDING", immediate)
                .query(UUID.class).single();
        if (immediate) {
            restore(id);
            notifier.send(user.id(), user.email(), "DLP-NOT044", "restore-complete:" + requestId,
                    java.util.Map.of("name", memorial.fullName()));
        }
        audit.log(user.id(), "RESTORE_REQUESTED", "MEMORIAL", id,
                immediate ? "Restored immediately per platform policy" : "Restoration request submitted");
        return db.sql("select id,status,requested_at,message from restore_requests where id=?")
                .param(requestId).query(RestoreStatus.class).single();
    }

    @GetMapping("/api/memorials/{id}/restore-requests")
    List<RestoreStatus> history(User user, @PathVariable UUID id) {
        access.owned(user, id);
        return db.sql("""
                select id,status,requested_at,message from restore_requests
                where memorial_id=? order by requested_at desc""").param(id).query(RestoreStatus.class).list();
    }

    @GetMapping("/api/admin/restore-requests")
    List<PendingRestore> pending(User user) {
        user.require("CONTENT_MODERATOR");
        return db.sql("""
                select r.id,r.memorial_id,m.full_name as memorial_name,u.email as owner_email,
                  r.message,r.requested_at
                from restore_requests r join memorials m on m.id=r.memorial_id
                join users u on u.id=r.user_id
                where r.status='PENDING' order by r.requested_at limit 200""")
                .query(PendingRestore.class).list();
    }

    @PostMapping("/api/admin/restore-requests/{requestId}/{decision}")
    @Transactional
    void review(User user, @PathVariable UUID requestId, @PathVariable String decision,
            @Valid @RequestBody Review review) {
        user.require("CONTENT_MODERATOR");
        RestoreState request = db.sql("""
                select id,memorial_id,status from restore_requests where id=? for update""")
                .param(requestId).query(RestoreState.class).optional()
                .orElseThrow(() -> ApiException.notFound("Restoration request not found"));
        if (!"PENDING".equals(request.status())) {
            throw ApiException.conflict("This restoration request has already been reviewed");
        }
        if ("approve".equals(decision)) {
            restore(request.memorialId());
        } else if (!"reject".equals(decision)) {
            throw ApiException.badRequest("Use approve or reject");
        }
        String status = "approve".equals(decision) ? "APPROVED" : "REJECTED";
        db.sql("""
                update restore_requests set status=?,reviewed_by=?,reviewed_at=now(),review_note=?
                where id=?""").params(status, user.id(), review.note(), requestId).update();
        audit.log(user.id(), "RESTORE_REQUEST_" + status, "MEMORIAL", request.memorialId(), review.note());
        if ("APPROVED".equals(status)) {
            RestoreOwner owner = db.sql("""
                    select u.id,u.email,m.full_name as memorial_name from restore_requests r
                    join users u on u.id=r.user_id join memorials m on m.id=r.memorial_id where r.id=?""")
                    .param(requestId).query(RestoreOwner.class).single();
            notifier.send(owner.id(), owner.email(), "DLP-NOT044", "restore-complete:" + requestId,
                    java.util.Map.of("name", owner.memorialName()));
        }
    }

    private void restore(UUID memorialId) {
        int changed = db.sql("""
                update memorials set state='UNPUBLISHED',preservation='NONE',archive_ends_at=null,
                  archive_package_id=null,archive_reminded=false,retention_expires_at=null,updated_at=now()
                where id=? and purged_at is null and (state='EXPIRED' or preservation='ARCHIVED')""")
                .param(memorialId).update();
        if (changed == 0) {
            throw ApiException.conflict("This memorial can no longer be restored");
        }
    }
}
