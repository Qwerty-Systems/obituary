package com.qwerty.legacy.account;

import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.notify.Notifier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
public class AccountController {
    private final JdbcClient db;
    private final Audit audit;
    private final Notifier notifier;

    public AccountController(JdbcClient db, Audit audit, Notifier notifier) {
        this.db = db;
        this.audit = audit;
        this.notifier = notifier;
    }

    record Profile(@NotBlank @Size(max = 120) String fullName,
            @Pattern(regexp = "^$|^\\+?[0-9]{9,15}$") String mobile) {}

    record Notice(UUID id, String subject, String body, String status, OffsetDateTime createdAt) {}

    @GetMapping
    User me(User user) {
        return user;
    }

    @PutMapping
    void update(User user, @Valid @RequestBody Profile p) {
        db.sql("update users set full_name=?, mobile=? where id=?").params(p.fullName(), p.mobile(), user.id()).update();
        audit.log(user.id(), "PROFILE_UPDATE", "USER", user.id(), null);
        notifier.send(user.id(), user.email(), "DLP-NOT005",
                "profile-updated:" + user.id() + ":" + UUID.randomUUID(), java.util.Map.of());
    }

    @PostMapping("/accept-terms")
    void acceptTerms(User user) {
        db.sql("update users set terms_accepted_at = coalesce(terms_accepted_at, now()) where id=?").param(user.id()).update();
        audit.log(user.id(), "TERMS_ACCEPTED", "USER", user.id(), null);
    }

    @GetMapping("/notifications")
    List<Notice> notifications(User user) {
        return db.sql("""
                select id, subject, body, status, created_at from notifications
                where user_id=? and channel='IN_APP' order by created_at desc limit 50""")
                .param(user.id()).query(Notice.class).list();
    }

    @PostMapping("/notifications/{id}/read")
    void read(User user, @PathVariable UUID id) {
        db.sql("update notifications set status='READ' where id=? and user_id=? and channel='IN_APP'")
                .params(id, user.id()).update();
    }
}
