package com.qwerty.legacy.site;

import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.notify.Notifier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Visitor tributes (UC06). Kong rate-limits these; the honeypot catches simple bots. */
@Controller
@RequestMapping("/m/{slug}/tributes")
public class PublicTributeController {
    static String challengeKey(String slug) {
        return "tribute_challenge:" + slug;
    }

    private static final int DAILY_LIMIT = 300;
    private final PublicSiteController site;
    private final JdbcClient db;
    private final Notifier notifier;

    public PublicTributeController(PublicSiteController site, JdbcClient db, Notifier notifier) {
        this.site = site;
        this.db = db;
        this.notifier = notifier;
    }

    @PostMapping
    String submit(@PathVariable String slug, @RequestParam String name, @RequestParam String message,
            @RequestParam(defaultValue = "") String website, @RequestParam(defaultValue = "") String challenge,
            HttpServletRequest request, HttpSession session) {
        Memorial m = visible(slug, request);
        if (!m.tributesEnabled()) {
            throw ApiException.forbidden("The family is not accepting tributes");
        }
        name = name.strip();
        message = message.strip();
        if (name.isEmpty() || name.length() > 100 || message.isEmpty() || message.length() > 2000) {
            throw ApiException.badRequest("Add your name and a message of up to 2000 characters");
        }
        String back = "redirect:/m/" + slug + "?sent=" + (m.tributesModerated() ? "pending" : "published");
        if (!website.isEmpty()) {
            return back;
        }
        Object expected = session.getAttribute(challengeKey(slug));
        session.removeAttribute(challengeKey(slug));
        if (!(expected instanceof Integer) || !challenge.strip().equals(expected.toString())) {
            throw ApiException.badRequest("Answer the security question correctly");
        }
        long today = db.sql("select count(*) from tributes where memorial_id=? and created_at > now() - interval '1 day'")
                .param(m.id()).query(Long.class).single();
        if (today >= DAILY_LIMIT) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many tributes today. Try again tomorrow.");
        }
        UUID id = db.sql("insert into tributes(memorial_id, name, message, status) values (?,?,?,?) returning id")
                .params(m.id(), name, message, m.tributesModerated() ? "PENDING" : "APPROVED")
                .query(UUID.class).single();
        String email = db.sql("select email from users where id=?").param(m.ownerId()).query(String.class).single();
        notifier.send(m.ownerId(), email, "DLP-NOT032", "tribute:" + id,
                java.util.Map.of("name", name, "memorial", m.fullName()));
        return back;
    }

    @PostMapping("/{id}/report")
    String report(@PathVariable String slug, @PathVariable UUID id, HttpServletRequest request) {
        Memorial m = visible(slug, request);
        int changed = db.sql("update tributes set reported=true where id=? and memorial_id=?")
                .params(id, m.id()).update();
        if (changed == 0) {
            throw ApiException.notFound("Tribute not found");
        }
        notifier.sendToRole("CONTENT_MODERATOR", "DLP-NOT059", "tribute-reported:" + id,
                java.util.Map.of("name", m.fullName(), "reason", "A visitor reported this tribute for review."));
        return "redirect:/m/" + slug + "?sent=reported";
    }

    private Memorial visible(String slug, HttpServletRequest request) {
        Memorial m = site.live(slug);
        if (m == null || !site.allowed(m, request)) {
            throw ApiException.notFound("Memorial not available");
        }
        return m;
    }
}
