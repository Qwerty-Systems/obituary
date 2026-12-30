package com.qwerty.legacy.admin;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.auth0.Auth0ManagementClient;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.account.UserDataPurger;
import com.qwerty.legacy.media.application.MediaService;
import com.qwerty.legacy.media.api.MediaResponses;
import com.qwerty.legacy.media.domain.MediaItem;
import com.qwerty.legacy.notify.Notifier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;

/** Separation of duties: each operation names the roles allowed. SYSTEM_ADMIN may do all. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final JdbcClient db;
    private final Audit audit;
    private final MediaService media;
    private final Auth0ManagementClient auth0;
    private final UserDataPurger userDataPurger;
    private final Notifier notifier;

    public AdminController(JdbcClient db, Audit audit, MediaService media, Auth0ManagementClient auth0,
            UserDataPurger userDataPurger, Notifier notifier) {
        this.db = db;
        this.audit = audit;
        this.media = media;
        this.auth0 = auth0;
        this.userDataPurger = userDataPurger;
        this.notifier = notifier;
    }

    record Account(UUID id, String subject, String email, String fullName, String role, String status,
            OffsetDateTime createdAt) {}

    record AccountChange(@Pattern(regexp = "FAMILY|SYSTEM_ADMIN|CONTENT_MODERATOR|SUPPORT_ADMIN|FINANCE_ADMIN") String role,
            @NotNull @Pattern(regexp = "ACTIVE|SUSPENDED") String status) {}

    record UserInvite(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 300) String fullName,
            @NotNull @Pattern(regexp = "FAMILY|SYSTEM_ADMIN|CONTENT_MODERATOR|SUPPORT_ADMIN|FINANCE_ADMIN") String role) {}

    record InviteResult(UUID id, String email, String role, boolean passwordResetEmailSent, String message) {}

    record Listing(UUID id, String fullName, String state, boolean suspendedByAdmin, String slug, String ownerEmail) {}

    record Reported(UUID id, UUID memorialId, String fullName, String name, String message, String status) {}

    record Transaction(UUID id, String email, int amountKes, int listPriceKes, int creditKes,
            String status, String receipt, OffsetDateTime createdAt) {}

    record Event(long id, UUID actorId, String actorEmail, String actorRole, String action, String objectType,
            String objectId, String detail, String outcome, String sourceIp, String userAgent,
            String requestMethod, String requestPath, String requestId, String changes, OffsetDateTime createdAt) {}

    record PackageChange(@NotBlank @Size(max = 60) String name, @Size(max = 500) String description,
            @NotNull @Min(0) Integer priceKes,
            @NotNull @Min(0) Integer maxPhotos, @NotNull @Min(0) Integer maxVideos, @NotNull @Min(0) Integer storageMb,
            @NotNull @Min(0) Integer accessDays, @NotNull @Min(0) Integer archiveDays, @NotNull Boolean active) {}

    record PackageCreate(@NotBlank @Size(max = 60) String name, @Size(max = 500) String description,
            @NotNull @Min(0) Integer priceKes, @NotNull @Min(1) Integer templateTier,
            @NotNull @Min(0) Integer maxPhotos, @NotNull @Min(0) Integer maxVideos, @NotNull @Min(0) Integer storageMb,
            @NotNull @Min(0) Integer accessDays, @NotNull @Min(0) Integer archiveDays,
            @NotNull @Pattern(regexp = "PUBLICATION|ARCHIVE") String kind, @NotNull Boolean active) {}

    record TemplateChange(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 60) String category,
            @NotNull @Pattern(regexp = "classic|gallery|minimal|editorial|botanical|modern|heritage|celestial") String layout,
            @NotNull @Pattern(regexp = "^#[0-9a-fA-F]{6}$") String accent,
            @NotNull @Pattern(regexp = "serif|sans") String font, @NotNull @Min(1) Integer tier, @NotNull Boolean active) {}

    record AdminTemplate(UUID id, String name, String category, String layout, String accent, String font, int tier, boolean active) {}

    record BulkIds(@NotNull @Size(min = 1) List<UUID> ids) {}

    @GetMapping("/templates")
    List<AdminTemplate> templates(User user) {
        user.require();
        return db.sql("""
                select id, name, category, layout, accent, font, tier, active
                from templates order by tier, name""").query(AdminTemplate.class).list();
    }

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

    @GetMapping("/reporting")
    Map<String, Object> reporting(User user, @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        user.require("CONTENT_MODERATOR", "SUPPORT_ADMIN", "FINANCE_ADMIN");
        LocalDate end = to == null ? LocalDate.now(ZoneOffset.UTC) : to;
        LocalDate start = from == null ? end.minusDays(30) : from;
        if (start.isAfter(end) || java.time.temporal.ChronoUnit.DAYS.between(start, end) > 3650) {
            throw ApiException.badRequest("Choose a report period no longer than ten years");
        }
        OffsetDateTime startAt = start.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime endAt = end.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        Map<String, Object> out = db.sql("""
                select
                  (select count(*) from users where created_at >= ? and created_at < ?) as registrations,
                  (select count(*) from memorials where created_at >= ? and created_at < ?) as memorials_created,
                  (select count(*) from memorials where published_at >= ? and published_at < ?) as memorials_published,
                  (select count(*) from audit_events where created_at >= ? and created_at < ?) as platform_activity,
                  (select coalesce(sum(size_bytes),0)::bigint from media) as current_storage_bytes""")
                .params(startAt, endAt, startAt, endAt, startAt, endAt, startAt, endAt).query().singleRow();
        if ("SYSTEM_ADMIN".equals(user.role()) || "FINANCE_ADMIN".equals(user.role())) {
            out.putAll(db.sql("""
                    select count(*) as payment_transactions,
                      count(*) filter (where status='SUCCEEDED') as successful_payments,
                      count(*) filter (where status='FAILED') as failed_payments,
                      coalesce(sum(amount_kes) filter (where status='SUCCEEDED'),0) as revenue_kes
                    from payments where created_at >= ? and created_at < ?""")
                    .params(startAt, endAt).query().singleRow());
        }
        out.put("from", start.toString());
        out.put("to", end.toString());
        return out;
    }

    @GetMapping("/users")
    List<Account> users(User user, @RequestParam(defaultValue = "") String q) {
        user.require("SUPPORT_ADMIN");
        return db.sql("""
                select id, subject, email, full_name, role, status, created_at from users
                where strpos(lower(email), lower(?)) > 0 or ? = '' order by created_at desc limit 100""")
                .params(q, q).query(Account.class).list();
    }

    @PostMapping("/users")
    InviteResult inviteUser(User user, @Valid @RequestBody UserInvite invite) {
        user.require("SUPPORT_ADMIN");
        if (!"FAMILY".equals(invite.role())) {
            user.require();
        }
        int existing = db.sql("select count(*) from users where lower(email)=lower(?)")
                .param(invite.email()).query(Integer.class).single();
        if (existing > 0) {
            throw ApiException.conflict("A Digital Legacy account with this email already exists");
        }

        String subject;
        try {
            subject = auth0.createUser(invite.email(), invite.fullName());
        } catch (ApiException e) {
            audit.logFailure(user.id(), "USER_INVITE_FAILED", "USER", invite.email(), e.getMessage());
            throw e;
        }
        UUID id = db.sql("""
                insert into users(subject, email, full_name, role) values (?,?,?,?) returning id""")
                .params(subject, invite.email(), invite.fullName(), invite.role()).query(UUID.class).single();

        boolean resetSent = true;
        String message = "Auth0 verification and password setup emails were requested.";
        try {
            auth0.sendPasswordReset(invite.email());
        } catch (ApiException e) {
            resetSent = false;
            message = "The Auth0 user was created and verification was requested, but the password-reset email failed: "
                    + e.getMessage();
            audit.logFailure(user.id(), "AUTH0_PASSWORD_RESET_FAILED", "USER", id, e.getMessage());
        }
        audit.log(user.id(), "USER_INVITED", "USER", id, message,
                Map.of("after", Map.of("email", invite.email(), "fullName", invite.fullName(), "role", invite.role())));
        notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT057", "registered:" + id,
                Map.of("customerName", invite.fullName()));
        return new InviteResult(id, invite.email(), invite.role(), resetSent, message);
    }

    @PutMapping("/users/{id}")
    void changeUser(User user, @PathVariable UUID id, @Valid @RequestBody AccountChange change) {
        user.require("SUPPORT_ADMIN");
        if (user.id().equals(id)) {
            throw ApiException.conflict("You cannot change your own account here");
        }
        Account current = findAccount(id);
        String role = change.role() == null ? current.role() : change.role();
        boolean roleChanged = !role.equals(current.role());
        boolean statusChanged = !change.status().equals(current.status());
        if (roleChanged || (!"FAMILY".equals(current.role()) && statusChanged)) {
            user.require();
        }
        if (!roleChanged && !statusChanged) {
            return;
        }
        if (statusChanged) {
            try {
                auth0.setBlocked(current.subject(), "SUSPENDED".equals(change.status()));
            } catch (ApiException e) {
                audit.logFailure(user.id(), "USER_STATUS_CHANGE_FAILED", "USER", id, e.getMessage());
                throw e;
            }
        }
        db.sql("update users set role=?, status=? where id=?").params(role, change.status(), id).update();
        if (roleChanged) {
            audit.log(user.id(), "USER_ROLE_CHANGED", "USER", id, "Application role updated",
                    Map.of("before", Map.of("role", current.role()), "after", Map.of("role", role)));
        }
        if (statusChanged) {
            audit.log(user.id(), "USER_STATUS_CHANGED", "USER", id, "Auth0 sign-in status updated",
                    Map.of("before", Map.of("status", current.status()),
                            "after", Map.of("status", change.status())));
            if ("SUSPENDED".equals(change.status())) {
                notifier.send(id, current.email(), "DLP-NOT060", "account-suspended:" + id + ":" + UUID.randomUUID(),
                        Map.of("reason", "Please contact support for details."));
            } else {
                notifier.send(id, current.email(), "DLP-NOT061", "account-reactivated:" + id + ":" + UUID.randomUUID(),
                        Map.of());
            }
        }
    }

    @PostMapping("/users/{id}/password-reset")
    void resetPassword(User user, @PathVariable UUID id) {
        user.require("SUPPORT_ADMIN");
        Account target = findAccount(id);
        if (!"FAMILY".equals(target.role())) {
            user.require();
        }
        try {
            auth0.sendPasswordReset(target.email());
        } catch (ApiException e) {
            audit.logFailure(user.id(), "AUTH0_PASSWORD_RESET_FAILED", "USER", id, e.getMessage());
            throw e;
        }
        audit.log(user.id(), "AUTH0_PASSWORD_RESET_REQUESTED", "USER", id,
                "Auth0 password-reset email requested", Map.of("email", target.email()));
    }

    @DeleteMapping("/users/{id}")
    void deleteUser(User user, @PathVariable UUID id) {
        user.require();
        if (user.id().equals(id)) throw ApiException.conflict("You cannot delete your own account");
        Account target = findAccount(id);
        try {
            auth0.deleteUser(target.subject());
        } catch (ApiException e) {
            audit.logFailure(user.id(), "AUTH0_USER_DELETE_FAILED", "USER", id, e.getMessage());
            throw e;
        }
        userDataPurger.purge(user.id(), target.id(), target.email(), target.role());
    }

    private Account findAccount(UUID id) {
        return db.sql("""
                select id, subject, email, full_name, role, status, created_at from users where id=?""")
                .param(id).query(Account.class).optional().orElseThrow(() -> ApiException.notFound("User not found"));
    }

    @GetMapping("/memorials")
    List<Listing> memorials(User user) {
        user.require("CONTENT_MODERATOR");
        return db.sql("""
                select m.id, m.full_name, m.state, m.suspended_by_admin, m.slug, u.email as owner_email
                from memorials m join users u on u.id=m.owner_id order by m.created_at desc limit 200""")
                .query(Listing.class).list();
    }

    record Preview(UUID id, String fullName, java.time.LocalDate bornOn, java.time.LocalDate diedOn,
            String accent, String font, String layout, String state, String preservation, String visibility,
            String slug, java.util.Map<String, String> sections, List<MediaItem> media) {}

    @GetMapping("/memorials/{id}/preview")
    Preview preview(User user, @PathVariable UUID id) {
        user.require("CONTENT_MODERATOR");
        var memorial = db.sql("""
                select m.id, m.full_name, m.born_on, m.died_on, coalesce(m.accent,t.accent) accent,
                  coalesce(m.font,t.font) font, coalesce(m.layout,t.layout) layout, m.state, m.preservation,
                  m.visibility, m.slug
                from memorials m join templates t on t.id=m.template_id where m.id=?""")
                .param(id).query().singleRow();
        var sections = db.sql("""
                select kind, content from sections where memorial_id=? order by kind""")
                .param(id).query().listOfRows();
        java.util.Map<String, String> story = new java.util.LinkedHashMap<>();
        sections.forEach(row -> story.put(String.valueOf(row.get("kind")), String.valueOf(row.get("content"))));
        UUID memorialId = UUID.fromString(String.valueOf(memorial.get("id")));
        return new Preview(memorialId, String.valueOf(memorial.get("full_name")),
                memorial.get("born_on") == null ? null : ((java.sql.Date) memorial.get("born_on")).toLocalDate(),
                memorial.get("died_on") == null ? null : ((java.sql.Date) memorial.get("died_on")).toLocalDate(),
                String.valueOf(memorial.get("accent")), String.valueOf(memorial.get("font")),
                String.valueOf(memorial.get("layout")), String.valueOf(memorial.get("state")),
                String.valueOf(memorial.get("preservation")), String.valueOf(memorial.get("visibility")),
                memorial.get("slug") == null ? null : String.valueOf(memorial.get("slug")),
                story, media.list(memorialId));
    }

    @GetMapping("/memorials/{id}/preview/media/{mediaId}")
    ResponseEntity<Resource> previewMedia(User user, @PathVariable UUID id, @PathVariable UUID mediaId) {
        user.require("CONTENT_MODERATOR");
        return MediaResponses.of(media.open(id, mediaId));
    }

    @DeleteMapping("/memorials/{id}/media/{mediaId}")
    void removeMedia(User user, @PathVariable UUID id, @PathVariable UUID mediaId,
            @Valid @RequestBody Reason reason) {
        media.deleteForModeration(user, id, mediaId, reason.reason());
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
                select p.id, u.email, p.amount_kes, p.list_price_kes, p.credit_kes,
                  p.status, p.receipt, p.created_at from payments p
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
                update packages set name=?, description=?, price_kes=?, max_photos=?, max_videos=?, storage_mb=?, access_days=?,
                archive_days=?, active=? where id=?""")
                .params(p.name(), p.description(), p.priceKes(), p.maxPhotos(), p.maxVideos(), p.storageMb(), p.accessDays(),
                        p.archiveDays(), p.active(), id).update();
        audit.log(user.id(), "PACKAGE_UPDATE", "PACKAGE", id, "KES " + p.priceKes());
        notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT062", "package-updated:" + id + ":" + UUID.randomUUID(),
                Map.of("package", p.name(), "administratorName", user.fullName()));
    }

    @PostMapping("/packages")
    Map<String, UUID> createPackage(User user, @Valid @RequestBody PackageCreate p) {
        user.require();
        UUID id = db.sql("""
                insert into packages(code,name,description,price_kes,template_tier,max_photos,max_videos,storage_mb,
                  access_days,archive_days,kind,active)
                values (?,?,?,?,?,?,?,?,?,?,?,?) returning id""")
                .params("PKG-" + java.util.UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                        p.name(), p.description(), p.priceKes(), p.templateTier(), p.maxPhotos(), p.maxVideos(),
                        p.storageMb(), p.accessDays(), p.archiveDays(), p.kind(), p.active())
                .query(UUID.class).single();
        audit.log(user.id(), "PACKAGE_CREATE", "PACKAGE", id, p.name());
        notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT062", "package-created:" + id,
                Map.of("package", p.name(), "administratorName", user.fullName()));
        return Map.of("id", id);
    }

    @DeleteMapping("/packages/{id}")
    void deletePackage(User user, @PathVariable UUID id) {
        user.require();
        int used = db.sql("select count(*) from payments where package_id=?").param(id).query(Integer.class).single();
        if (used > 0) {
            throw ApiException.conflict("Packages with payment history cannot be deleted; deactivate it instead");
        }
        int deleted = db.sql("delete from packages where id=?").param(id).update();
        if (deleted == 0) throw ApiException.notFound("Package not found");
        audit.log(user.id(), "PACKAGE_DELETE", "PACKAGE", id, null);
    }

    @DeleteMapping("/packages/bulk")
    @Transactional
    void deletePackages(User user, @Valid @RequestBody BulkIds bulk) {
        user.require();
        int protectedCount = db.sql("select count(*) from payments where package_id in (:ids)")
                .param("ids", bulk.ids()).query(Integer.class).single();
        if (protectedCount > 0) {
            throw ApiException.conflict("Packages with payment history cannot be deleted; deactivate them instead");
        }
        db.sql("delete from packages where id in (:ids)").param("ids", bulk.ids()).update();
        bulk.ids().forEach(id -> audit.log(user.id(), "PACKAGE_DELETE", "PACKAGE", id, null));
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
        if (t.active()) {
            notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT063", "template-published:" + id,
                    Map.of("template", t.name()));
        }
        return Map.of("id", id);
    }

    @PutMapping("/templates/{id}")
    void updateTemplate(User user, @PathVariable UUID id, @Valid @RequestBody TemplateChange t) {
        user.require();
        db.sql("update templates set name=?, category=?, layout=?, accent=?, font=?, tier=?, active=? where id=?")
                .params(t.name(), t.category(), t.layout(), t.accent(), t.font(), t.tier(), t.active(), id).update();
        audit.log(user.id(), "TEMPLATE_UPDATE", "TEMPLATE", id, t.name());
        if (t.active()) {
            notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT063",
                    "template-published:" + id + ":" + UUID.randomUUID(), Map.of("template", t.name()));
        }
    }

    @DeleteMapping("/templates/{id}")
    void deleteTemplate(User user, @PathVariable UUID id) {
        user.require();
        int used = db.sql("select count(*) from memorials where template_id=?").param(id).query(Integer.class).single();
        if (used > 0) {
            throw ApiException.conflict("Templates used by memorials cannot be deleted; deactivate it instead");
        }
        int deleted = db.sql("delete from templates where id=?").param(id).update();
        if (deleted == 0) throw ApiException.notFound("Template not found");
        audit.log(user.id(), "TEMPLATE_DELETE", "TEMPLATE", id, null);
    }

    @DeleteMapping("/templates/bulk")
    @Transactional
    void deleteTemplates(User user, @Valid @RequestBody BulkIds bulk) {
        user.require();
        int protectedCount = db.sql("select count(*) from memorials where template_id in (:ids)")
                .param("ids", bulk.ids()).query(Integer.class).single();
        if (protectedCount > 0) {
            throw ApiException.conflict("Templates used by memorials cannot be deleted; deactivate them instead");
        }
        db.sql("delete from templates where id in (:ids)").param("ids", bulk.ids()).update();
        bulk.ids().forEach(id -> audit.log(user.id(), "TEMPLATE_DELETE", "TEMPLATE", id, null));
    }

    @DeleteMapping("/memorials/{id}")
    void deleteMemorial(User user, @PathVariable UUID id) {
        user.require("CONTENT_MODERATOR");
        int payments = db.sql("select count(*) from payments where memorial_id=?").param(id).query(Integer.class).single();
        if (payments > 0) {
            throw ApiException.conflict("Memorials with payment history cannot be deleted");
        }
        int deleted = db.sql("delete from memorials where id=?").param(id).update();
        if (deleted == 0) throw ApiException.notFound("Memorial not found");
        audit.log(user.id(), "ADMIN_MEMORIAL_DELETE", "MEMORIAL", id, null);
    }

    @DeleteMapping("/memorials/bulk")
    @Transactional
    void deleteMemorials(User user, @Valid @RequestBody BulkIds bulk) {
        user.require("CONTENT_MODERATOR");
        int protectedCount = db.sql("""
                select count(*) from payments where memorial_id in (:ids)""")
                .param("ids", bulk.ids()).query(Integer.class).single();
        if (protectedCount > 0) {
            throw ApiException.conflict("Memorials with payment history cannot be deleted");
        }
        db.sql("delete from memorials where id in (:ids)").param("ids", bulk.ids()).update();
        bulk.ids().forEach(id -> audit.log(user.id(), "ADMIN_MEMORIAL_DELETE", "MEMORIAL", id, null));
    }

    @GetMapping("/audit")
    List<Event> audit(User user) {
        user.require();
        return db.sql("""
                select id, actor_id, actor_email, actor_role, action, object_type, object_id, detail, outcome,
                       source_ip, user_agent, request_method, request_path, request_id, changes::text as changes,
                       created_at
                from audit_events
                order by created_at desc, id desc limit 500""").query(Event.class).list();
    }
}
