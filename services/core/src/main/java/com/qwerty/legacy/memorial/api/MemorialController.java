package com.qwerty.legacy.memorial.api;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.memorial.application.MemorialService;
import com.qwerty.legacy.memorial.domain.DraftDetails;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.memorial.domain.Template;
import com.qwerty.legacy.notify.Notifier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class MemorialController {
    private final MemorialService service;
    private final Notifier notifier;
    private final JdbcClient db;

    MemorialController(MemorialService service, Notifier notifier, JdbcClient db) {
        this.service = service;
        this.notifier = notifier;
        this.db = db;
    }

    record Draft(@NotNull UUID templateId, @NotBlank @Size(max = 160) String fullName,
            @PastOrPresent LocalDate bornOn, @PastOrPresent LocalDate diedOn,
            @Pattern(regexp = "^#[0-9a-fA-F]{6}$") String accent,
            @Pattern(regexp = "serif|sans") String font,
            @Pattern(regexp = "classic|gallery|minimal|editorial|botanical|modern|heritage|celestial") String layout) {
        DraftDetails toDetails() {
            return new DraftDetails(templateId, fullName, bornOn, diedOn, accent, font, layout);
        }
    }

    record SectionBody(@NotNull @Size(max = 20000) String content) {}

    record Settings(@NotNull @Pattern(regexp = "PUBLIC|LINK_ONLY|RESTRICTED") String visibility,
            @Size(min = 6, max = 64) String accessCode, @NotNull Boolean tributesEnabled,
            @NotNull Boolean tributesModerated) {}

    record Invite(@NotBlank @Email String email) {}

    @GetMapping("/templates")
    List<Template> templates() {
        return service.templates();
    }

    @GetMapping("/memorials")
    List<Memorial> mine(User user) {
        return service.mine(user);
    }

    @PostMapping("/memorials")
    Memorial create(User user, @Valid @RequestBody Draft d) {
        Memorial created = service.create(user, d.toDetails());
        notifier.send(user.id(), user.email(), "DLP-NOT007", "draft-created:" + created.id(),
                java.util.Map.of("name", created.fullName()));
        notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT058", "memorial-created:" + created.id(),
                java.util.Map.of("name", created.fullName()));
        return created;
    }

    @GetMapping("/memorials/{id}")
    MemorialService.Detail detail(User user, @PathVariable UUID id) {
        return service.detail(user, id);
    }

    @PutMapping("/memorials/{id}")
    Memorial update(User user, @PathVariable UUID id, @Valid @RequestBody Draft d) {
        Memorial before = service.detail(user, id).memorial();
        Memorial updated = service.update(user, id, d.toDetails());
        notifier.send(user.id(), user.email(), "DLP-NOT010",
                "memorial-updated:" + id + ":" + updated.updatedAt(),
                java.util.Map.of("name", updated.fullName()));
        if (!before.templateId().equals(updated.templateId())) {
            String templateName = db.sql("select name from templates where id=?")
                    .param(updated.templateId()).query(String.class).single();
            notifier.send(user.id(), user.email(), "DLP-NOT009",
                    "template-selected:" + id + ":" + updated.templateId() + ":" + updated.updatedAt(),
                    java.util.Map.of("template", templateName, "name", updated.fullName()));
        }
        if ("PUBLISHED".equals(updated.state())) {
            notifier.send(user.id(), user.email(), "DLP-NOT023",
                    "published-memorial-updated:" + id + ":" + updated.updatedAt(),
                    java.util.Map.of("name", updated.fullName()));
        }
        return updated;
    }

    @PutMapping("/memorials/{id}/sections/{kind}")
    void section(User user, @PathVariable UUID id, @PathVariable String kind, @Valid @RequestBody SectionBody body) {
        service.section(user, id, kind, body.content());
    }

    @PutMapping("/memorials/{id}/settings")
    void settings(User user, @PathVariable UUID id, @Valid @RequestBody Settings s) {
        service.settings(user, id, s.visibility(), s.accessCode(), s.tributesEnabled(), s.tributesModerated());
    }

    @PostMapping("/memorials/{id}/ready")
    Memorial ready(User user, @PathVariable UUID id) {
        Memorial ready = service.ready(user, id);
        notifier.send(user.id(), user.email(), "DLP-NOT008", "memorial-ready:" + id,
                java.util.Map.of("name", ready.fullName()));
        return ready;
    }

    @DeleteMapping("/memorials/{id}")
    void delete(User user, @PathVariable UUID id) {
        service.delete(user, id);
    }

    @PostMapping("/memorials/{id}/collaborators")
    void invite(User user, @PathVariable UUID id, @Valid @RequestBody Invite invite) {
        service.invite(user, id, invite.email());
    }

    @DeleteMapping("/memorials/{id}/collaborators")
    void uninvite(User user, @PathVariable UUID id, @RequestParam String email) {
        service.uninvite(user, id, email);
    }
}
