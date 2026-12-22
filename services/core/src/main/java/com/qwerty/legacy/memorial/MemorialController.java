package com.qwerty.legacy.memorial;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.common.Secrets;
import com.qwerty.legacy.storage.Storage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class MemorialController {
    private static final int MAX_MEMORIALS = 20;
    private final JdbcClient db;
    private final MemorialAccess access;
    private final Audit audit;
    private final Secrets secrets;
    private final Storage storage;

    public MemorialController(JdbcClient db, MemorialAccess access, Audit audit, Secrets secrets, Storage storage) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.secrets = secrets;
        this.storage = storage;
    }

    record Template(UUID id, String name, String category, String layout, String accent, String font, int tier) {}

    record Draft(@NotNull UUID templateId, @NotBlank @Size(max = 160) String fullName,
            @PastOrPresent LocalDate bornOn, @PastOrPresent LocalDate diedOn,
            @Pattern(regexp = "^#[0-9a-fA-F]{6}$") String accent,
            @Pattern(regexp = "serif|sans") String font,
            @Pattern(regexp = "classic|gallery|minimal") String layout) {}

    record SectionBody(@NotNull @Size(max = 20000) String content) {}

    record Settings(@NotNull @Pattern(regexp = "PUBLIC|LINK_ONLY|RESTRICTED") String visibility,
            @Size(min = 6, max = 64) String accessCode, @NotNull Boolean tributesEnabled,
            @NotNull Boolean tributesModerated) {}

    record Invite(@NotBlank @Email String email) {}

    @GetMapping("/templates")
    List<Template> templates() {
        return db.sql("select id, name, category, layout, accent, font, tier from templates where active order by tier, name")
                .query(Template.class).list();
    }

    @GetMapping("/memorials")
    List<Memorial> mine(User user) {
        return db.sql("select " + Memorial.COLUMNS + """
                 from memorials where owner_id=? or id in (select memorial_id from collaborators where email=lower(?))
                order by created_at desc""")
                .params(user.id(), user.email()).query(Memorial.class).list();
    }

    @PostMapping("/memorials")
    Memorial create(User user, @Valid @RequestBody Draft d) {
        user.requireTerms();
        checkDates(d);
        checkTemplate(d.templateId(), 3);
        long count = db.sql("select count(*) from memorials where owner_id=?").param(user.id()).query(Long.class).single();
        if (count >= MAX_MEMORIALS) {
            throw ApiException.conflict("You have reached the memorial limit for one account");
        }
        UUID id = db.sql("""
                insert into memorials(owner_id, template_id, full_name, born_on, died_on, accent, font, layout)
                values (?,?,?,?,?,?,?,?) returning id""")
                .params(user.id(), d.templateId(), d.fullName(), d.bornOn(), d.diedOn(), d.accent(), d.font(), d.layout())
                .query(UUID.class).single();
        audit.log(user.id(), "MEMORIAL_CREATE", "MEMORIAL", id, null);
        return access.find(id);
    }

    @GetMapping("/memorials/{id}")
    Map<String, Object> detail(User user, @PathVariable UUID id) {
        Memorial m = access.editable(user, id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("memorial", m);
        out.put("owner", m.ownerId().equals(user.id()));
        out.put("sections", sections(id));
        out.put("collaborators", db.sql("select email from collaborators where memorial_id=? order by email")
                .param(id).query(String.class).list());
        return out;
    }

    @PutMapping("/memorials/{id}")
    @Transactional
    Memorial update(User user, @PathVariable UUID id, @Valid @RequestBody Draft d) {
        Memorial m = access.editable(user, id);
        checkDates(d);
        if (!d.templateId().equals(m.templateId())) {
            int tier = m.publishedAt() == null ? 3
                    : db.sql("select template_tier from packages where id=?").param(m.packageId()).query(Integer.class).single();
            checkTemplate(d.templateId(), tier);
        }
        if (m.publishedAt() != null && d.diedOn() == null) {
            throw ApiException.badRequest("A published memorial needs a date of death");
        }
        db.sql("""
                update memorials set template_id=?, full_name=?, born_on=?, died_on=?, accent=?, font=?, layout=?,
                updated_at=now() where id=?""")
                .params(d.templateId(), d.fullName(), d.bornOn(), d.diedOn(), d.accent(), d.font(), d.layout(), id).update();
        demoteIfIncomplete(id);
        audit.log(user.id(), "MEMORIAL_UPDATE", "MEMORIAL", id, null);
        return access.find(id);
    }

    @PutMapping("/memorials/{id}/sections/{kind}")
    @Transactional
    void section(User user, @PathVariable UUID id, @PathVariable String kind, @Valid @RequestBody SectionBody body) {
        Memorial m = access.editable(user, id);
        if (!kind.matches("BIOGRAPHY|FAMILY|EDUCATION|CAREER|MILESTONES|FUNERAL|REMEMBRANCE")) {
            throw ApiException.badRequest("Unknown section");
        }
        if (body.content().isBlank()) {
            if (m.publishedAt() != null && "BIOGRAPHY".equals(kind)) {
                throw ApiException.badRequest("A published memorial needs a biography");
            }
            db.sql("delete from sections where memorial_id=? and kind=?").params(id, kind).update();
        } else {
            db.sql("""
                    insert into sections(memorial_id, kind, content) values (?,?,?)
                    on conflict (memorial_id, kind) do update set content = excluded.content""")
                    .params(id, kind, body.content()).update();
        }
        db.sql("update memorials set updated_at=now() where id=?").param(id).update();
        demoteIfIncomplete(id);
        audit.log(user.id(), "SECTION_UPDATE", "MEMORIAL", id, kind);
    }

    @PutMapping("/memorials/{id}/settings")
    void settings(User user, @PathVariable UUID id, @Valid @RequestBody Settings s) {
        access.owned(user, id);
        if (s.accessCode() != null) {
            db.sql("update memorials set access_code_hash=? where id=?")
                    .params(secrets.sign("code:" + id + ":" + s.accessCode()), id).update();
        }
        if ("RESTRICTED".equals(s.visibility())) {
            long has = db.sql("select count(*) from memorials where id=? and access_code_hash is not null")
                    .param(id).query(Long.class).single();
            if (has == 0) {
                throw ApiException.badRequest("Restricted memorials need an access code of 6 or more characters");
            }
        }
        db.sql("update memorials set visibility=?, tributes_enabled=?, tributes_moderated=?, updated_at=now() where id=?")
                .params(s.visibility(), s.tributesEnabled(), s.tributesModerated(), id).update();
        audit.log(user.id(), "SETTINGS_UPDATE", "MEMORIAL", id, s.visibility());
    }

    @PostMapping("/memorials/{id}/ready")
    @Transactional
    Memorial ready(User user, @PathVariable UUID id) {
        Memorial m = access.owned(user, id);
        if (!"DRAFT".equals(m.state()) && !"READY".equals(m.state())) {
            throw ApiException.conflict("This memorial is already past the draft stage");
        }
        if (!complete(id)) {
            throw ApiException.badRequest("Add the date of death and a biography first");
        }
        db.sql("update memorials set state='READY', updated_at=now() where id=?").param(id).update();
        return access.find(id);
    }

    @DeleteMapping("/memorials/{id}")
    @Transactional
    void delete(User user, @PathVariable UUID id) {
        Memorial m = access.owned(user, id);
        long paid = db.sql("select count(*) from payments where memorial_id=?").param(id).query(Long.class).single();
        if (m.publishedAt() != null || paid > 0) {
            throw ApiException.conflict("Only drafts with no payment history can be deleted");
        }
        List<String> keys = db.sql("select storage_key from media where memorial_id=?").param(id).query(String.class).list();
        db.sql("delete from memorials where id=?").param(id).update();
        keys.forEach(storage::delete);
        audit.log(user.id(), "MEMORIAL_DELETE", "MEMORIAL", id, null);
    }

    @PostMapping("/memorials/{id}/collaborators")
    void invite(User user, @PathVariable UUID id, @Valid @RequestBody Invite invite) {
        access.owned(user, id);
        db.sql("insert into collaborators(memorial_id, email) values (?, lower(?)) on conflict do nothing")
                .params(id, invite.email()).update();
        audit.log(user.id(), "COLLABORATOR_ADD", "MEMORIAL", id, invite.email());
    }

    @DeleteMapping("/memorials/{id}/collaborators")
    void uninvite(User user, @PathVariable UUID id, @RequestParam String email) {
        access.owned(user, id);
        db.sql("delete from collaborators where memorial_id=? and email=lower(?)").params(id, email).update();
        audit.log(user.id(), "COLLABORATOR_REMOVE", "MEMORIAL", id, email);
    }

    private Map<String, String> sections(UUID id) {
        Map<String, String> out = new LinkedHashMap<>();
        db.sql("select kind, content from sections where memorial_id=?").param(id)
                .query((rs, n) -> out.put(rs.getString("kind"), rs.getString("content"))).list();
        return out;
    }

    private boolean complete(UUID id) {
        return db.sql("""
                select count(*) from memorials m join sections s on s.memorial_id=m.id and s.kind='BIOGRAPHY'
                where m.id=? and m.died_on is not null""").param(id).query(Long.class).single() == 1;
    }

    private void demoteIfIncomplete(UUID id) {
        if (!complete(id)) {
            db.sql("update memorials set state='DRAFT' where id=? and state='READY'").param(id).update();
        }
    }

    private void checkTemplate(UUID templateId, int maxTier) {
        long ok = db.sql("select count(*) from templates where id=? and active and tier<=?")
                .params(templateId, maxTier).query(Long.class).single();
        if (ok == 0) {
            throw ApiException.badRequest("That template is not available for this memorial");
        }
    }

    private static void checkDates(Draft d) {
        if (d.bornOn() != null && d.diedOn() != null && d.diedOn().isBefore(d.bornOn())) {
            throw ApiException.badRequest("Date of death cannot be before date of birth");
        }
    }
}
