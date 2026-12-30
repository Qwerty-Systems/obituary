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
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import java.util.Map;

/** Maps an Auth0 identity to a local account, creating it on first use. */
@Service
public class Accounts {
    private static final String SELECT =
            "select id, email, full_name, mobile, role, status, terms_accepted_at from users where subject = ?";
    private final JdbcClient db;
    private final Audit audit;
    private final Notifier notifier;
    private final String ns;
    private final String issuer;
    private final Set<String> admins;

    public Accounts(JdbcClient db, Audit audit, Notifier notifier,
            @Value("${app.claim-namespace}") String ns, @Value("${app.admin-emails}") String admins,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer) {
        this.db = db;
        this.audit = audit;
        this.notifier = notifier;
        this.ns = ns;
        this.issuer = issuer;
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
        String email = first(jwt.getClaimAsString(ns + "email"), jwt.getClaimAsString("email"));
        boolean verified = Boolean.TRUE.equals(jwt.getClaimAsBoolean(ns + "email_verified"))
                || Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"));
        String name = first(jwt.getClaimAsString(ns + "name"), jwt.getClaimAsString("name"));
        if (email == null || !verified) {
            Map<String, Object> profile = userInfo(jwt);
            if (email == null) {
                email = string(profile.get("email"));
            }
            if (name == null) {
                name = string(profile.get("name"));
            }
            verified = verified || Boolean.TRUE.equals(profile.get("email_verified"))
                    || "true".equalsIgnoreCase(string(profile.get("email_verified")));
        }
        if (email == null || !verified) {
            throw ApiException.forbidden("Verify your email address, then sign in again");
        }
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
            notifier.send(user.id(), email, "DLP-NOT002", "welcome:" + user.id(),
                    java.util.Map.of("name", user.fullName()));
            notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT057", "registered:" + user.id(),
                    java.util.Map.of("customerName", user.fullName()));
        }
        return user;
    }

    private static String first(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private Map<String, Object> userInfo(Jwt jwt) {
        String endpoint = issuer.endsWith("/") ? issuer + "userinfo" : issuer + "/userinfo";
        try {
            Map<String, Object> profile = RestClient.create().get().uri(endpoint)
                    .headers(headers -> headers.setBearerAuth(jwt.getTokenValue()))
                    .retrieve().body(Map.class);
            return profile == null ? Map.of() : profile;
        } catch (RestClientException e) {
            return Map.of();
        }
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }
}
