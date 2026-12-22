package com.qwerty.legacy.account;

import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.notify.Notifier;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/** Maps an Auth0 identity to a local account, creating it on first use. */
@Service
public class Accounts {
    private static final String SELECT =
            "select id, email, full_name, mobile, role, status, terms_accepted_at from users where subject = ?";
    private final JdbcClient db;
    private final Audit audit;
    private final Notifier notifier;
    private final String ns;
    private final Set<String> admins;

    public Accounts(JdbcClient db, Audit audit, Notifier notifier,
            @Value("${app.claim-namespace}") String ns, @Value("${app.admin-emails}") String admins) {
        this.db = db;
        this.audit = audit;
        this.notifier = notifier;
        this.ns = ns;
        this.admins = Arrays.stream(admins.split(",")).map(s -> s.trim().toLowerCase())
                .filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    public User resolve(Jwt jwt) {
        User user = db.sql(SELECT).param(jwt.getSubject()).query(User.class).optional().orElse(null);
        if (user == null) {
            user = create(jwt);
        }
        if ("SUSPENDED".equals(user.status())) {
            throw ApiException.forbidden("This account is suspended");
        }
        return user;
    }

    private User create(Jwt jwt) {
        String email = jwt.getClaimAsString(ns + "email");
        if (email == null || !Boolean.TRUE.equals(jwt.getClaimAsBoolean(ns + "email_verified"))) {
            throw ApiException.forbidden("Verify your email address, then sign in again");
        }
        String name = jwt.getClaimAsString(ns + "name");
        String role = admins.contains(email.toLowerCase()) ? "SYSTEM_ADMIN" : "FAMILY";
        int inserted;
        try {
            inserted = db.sql("insert into users(subject, email, full_name, role) values (?,?,?,?) on conflict (subject) do nothing")
                    .params(jwt.getSubject(), email, name == null ? "" : name, role).update();
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("An account with this email already exists. Sign in the way you did before.");
        }
        User user = db.sql(SELECT).param(jwt.getSubject()).query(User.class).single();
        if (inserted == 1) {
            audit.log(user.id(), "REGISTER", "USER", user.id(), null);
            notifier.send(user.id(), email, "DLP-NOT002", "welcome:" + user.id(), "Welcome to Digital Legacy",
                    "Your account has been created.");
        }
        return user;
    }
}
