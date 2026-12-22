package com.qwerty.legacy.admin;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Separation of duties: each operation names the roles allowed. SYSTEM_ADMIN may do all. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final JdbcClient db;
    private final Audit audit;

    public AdminController(JdbcClient db, Audit audit) {
        this.db = db;
        this.audit = audit;
    }

    record Account(UUID id, String email, String fullName, String role, String status, OffsetDateTime createdAt) {}

    record AccountChange(@Pattern(regexp = "FAMILY|SYSTEM_ADMIN|CONTENT_MODERATOR|SUPPORT_ADMIN|FINANCE_ADMIN") String role,
            @NotNull @Pattern(regexp = "ACTIVE|SUSPENDED") String status) {}

    record Listing(UUID id, String fullName, String state, boolean suspendedByAdmin, String slug, String ownerEmail) {}

    record Reported(UUID id, UUID memorialId, String fullName, String name, String message, String status) {}

    record Transaction(UUID id, String email, int amountKes, String status, String receipt, OffsetDateTime createdAt) {}

    record Event(long id, UUID actorId, String action, String objectType, String objectId, String detail,
            OffsetDateTime createdAt) {}

    record PackageChange(@NotBlank @Size(max = 60) String name, @NotNull @Min(0) Integer priceKes,
            @NotNull @Min(0) Integer maxPhotos, @NotNull @Min(0) Integer maxVideos, @NotNull @Min(0) Integer storageMb,
            @NotNull @Min(0) Integer accessDays, @NotNull @Min(0) Integer archiveDays, @NotNull Boolean active) {}

    record TemplateChange(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 60) String category,
            @NotNull @Pattern(regexp = "classic|gallery|minimal") String layout,
            @NotNull @Pattern(regexp = "^#[0-9a-fA-F]{6}$") String accent,
            @NotNull @Pattern(regexp = "serif|sans") String font, @NotNull @Min(1) Integer tier, @NotNull Boolean active) {}

    record Reason(@NotBlank @Size(max = 500) String reason) {}

    @GetMapping("/stats")
    Map<String, Object> stats(User user) {
        user.require("CONTENT_MODERATOR", "SUPPORT_ADMIN", "FINANCE_ADMIN");
        Map<String, Object> out = db.sql("""
                select (select count(*) from users) as users,
                  (select count(*) from memorials) as memorials,
                  (select count(*) from memorials where state='PUBLISHED') as published,
                  (select count(*) from memorials where preservation='ARCHIVED') as archived,
                  (select count(*) from memorials where state in ('DRAFT','READY')) as pending,
                  (select count(*) from memorials where state='EXPIRED') as expired,
                  (select coalesce(sum(size_bytes),0)::bigint from media) as storage_bytes,
                  (select count(*) from tributes where status='PENDING' or reported) as reviews""").query().singleRow();
        if ("SYSTEM_ADMIN".equals(user.role()) || "FINANCE_ADMIN".equals(user.role())) {
            out.putAll(db.sql("""
                    select count(*) as transactions,
                      count(*) filter (where status='FAILED') as failed_transactions,
                      coalesce(sum(amount_kes) filter (where status='SUCCEEDED'),0) as revenue_kes,
                      (select count(*) from memorials where access_ends_at > now()) as active_subscriptions
                    from payments""").query().singleRow());
        }
        return out;
    }

    @GetMapping("/users")
    List<Account> users(User user, @RequestParam(defaultValue = "") String q) {
        user.require("SUPPORT_ADMIN");
        return db.sql("""
                select id, email, full_name, role, status, created_at from users
                where strpos(lower(email), lower(?)) > 0 or ? = '' order by created_at desc limit 100""")
                .params(q, q).query(Account.class).list();
    }

    @PutMapping("/users/{id}")
    void changeUser(User user, @PathVariable UUID id, @Valid @RequestBody AccountChange change) {
        user.require("SUPPORT_ADMIN");
        if (user.id().equals(id)) {
            throw ApiException.conflict("You cannot change your own account here");
        }
        String current = db.sql("select role from users where id=?").param(id).query(String.class).optional()
                .orElseThrow(() -> ApiException.notFound("User not found"));
        String role = change.role() == null ? current : change.role();
        if (!role.equals(current) || !"FAMILY".equals(current)) {
            user.require(); // only a system administrator touches roles or other administrators
        }
        db.sql("update users set role=?, status=? where id=?").params(role, change.status(), id).update();
        audit.log(user.id(), "USER_CHANGE", "USER", id, role + "/" + change.status());
    }

    @GetMapping("/memorials")
    List<Listing> memorials(User user) {
        user.require("CONTENT_MODERATOR");
        return db.sql("""
                select m.id, m.full_name, m.state, m.suspended_by_admin, m.slug, u.email as owner_email
                from memorials m join users u on u.id=m.owner_id order by m.created_at desc limit 200""")
                .query(Listing.class).list();
    }

    @PostMapping("/memorials/{id}/suspend")
    void suspend(User user, @PathVariable UUID id, @Valid @RequestBody Reason reason) {
        user.require("CONTENT_MODERATOR");
        int n = db.sql("""
                update memorials set state='SUSPENDED', suspended_by_admin=true, updated_at=now()
                where id=? and state in ('PUBLISHED','SUSPENDED','UNPUBLISHED','EXPIRED')""").param(id).update();
        if (n == 0) {
            throw ApiException.conflict("Only published memorials can be suspended");
        }
        audit.log(user.id(), "ADMIN_SUSPEND", "MEMORIAL", id, reason.reason());
    }

    @PostMapping("/memorials/{id}/restore")
    void restore(User user, @PathVariable UUID id) {
        user.require("CONTENT_MODERATOR");
        db.sql("""
                update memorials set suspended_by_admin=false, updated_at=now(),
                state = case when access_ends_at > now() then 'PUBLISHED' else 'EXPIRED' end
                where id=? and suspended_by_admin""").param(id).update();
        audit.log(user.id(), "ADMIN_RESTORE", "MEMORIAL", id, null);
    }

    @GetMapping("/reports")
    List<Reported> reports(User user) {
        user.require("CONTENT_MODERATOR");
        return db.sql("""
                select t.id, t.memorial_id, m.full_name, t.name, t.message, t.status from tributes t
                join memorials m on m.id=t.memorial_id where t.reported order by t.created_at limit 200""")
                .query(Reported.class).list();
    }

    @PostMapping("/reports/{id}/{decision}")
    void decide(User user, @PathVariable UUID id, @PathVariable String decision) {
        user.require("CONTENT_MODERATOR");
        String sql = switch (decision) {
            case "remove" -> "update tributes set status='REJECTED', reported=false where id=?";
            case "dismiss" -> "update tributes set reported=false where id=?";
            default -> throw ApiException.badRequest("Use remove or dismiss");
        };
        db.sql(sql).param(id).update();
        audit.log(user.id(), "REPORT_" + decision.toUpperCase(), "TRIBUTE", id, null);
    }

    @GetMapping("/payments")
    List<Transaction> payments(User user) {
        user.require("FINANCE_ADMIN");
        return db.sql("""
                select p.id, u.email, p.amount_kes, p.status, p.receipt, p.created_at from payments p
                join users u on u.id=p.user_id order by p.created_at desc limit 500""").query(Transaction.class).list();
    }

    /** Records a reversal made at M-Pesa and takes the memorial offline for review. No money is moved here. */
    @PostMapping("/payments/{id}/reversed")
    @Transactional
    void reversed(User user, @PathVariable UUID id) {
        user.require("FINANCE_ADMIN");
        UUID memorial = db.sql("""
                update payments set status='REVERSED', updated_at=now() where id=? and status='SUCCEEDED'
                returning memorial_id""").param(id).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.conflict("Only successful payments can be reversed"));
        db.sql("update memorials set state='SUSPENDED', suspended_by_admin=true where id=? and state='PUBLISHED'")
                .param(memorial).update();
        audit.log(user.id(), "PAYMENT_REVERSED", "PAYMENT", id, null);
    }

    @PostMapping("/packages/{id}")
    void updatePackage(User user, @PathVariable UUID id, @Valid @RequestBody PackageChange p) {
        user.require();
        db.sql("""
                update packages set name=?, price_kes=?, max_photos=?, max_videos=?, storage_mb=?, access_days=?,
                archive_days=?, active=? where id=?""")
                .params(p.name(), p.priceKes(), p.maxPhotos(), p.maxVideos(), p.storageMb(), p.accessDays(),
                        p.archiveDays(), p.active(), id).update();
        audit.log(user.id(), "PACKAGE_UPDATE", "PACKAGE", id, "KES " + p.priceKes());
    }

    @PostMapping("/templates")
    Map<String, UUID> createTemplate(User user, @Valid @RequestBody TemplateChange t) {
        user.require();
        UUID id = db.sql("""
                insert into templates(name, category, layout, accent, font, tier, active)
                values (?,?,?,?,?,?,?) returning id""")
                .params(t.name(), t.category(), t.layout(), t.accent(), t.font(), t.tier(), t.active())
                .query(UUID.class).single();
        audit.log(user.id(), "TEMPLATE_CREATE", "TEMPLATE", id, t.name());
        return Map.of("id", id);
    }

    @PutMapping("/templates/{id}")
    void updateTemplate(User user, @PathVariable UUID id, @Valid @RequestBody TemplateChange t) {
        user.require();
        db.sql("update templates set name=?, category=?, layout=?, accent=?, font=?, tier=?, active=? where id=?")
                .params(t.name(), t.category(), t.layout(), t.accent(), t.font(), t.tier(), t.active(), id).update();
        audit.log(user.id(), "TEMPLATE_UPDATE", "TEMPLATE", id, t.name());
    }

    @GetMapping("/audit")
    List<Event> audit(User user) {
        user.require();
        return db.sql("""
                select id, actor_id, action, object_type, object_id, detail, created_at from audit_events
                order by id desc limit 500""").query(Event.class).list();
    }
}
