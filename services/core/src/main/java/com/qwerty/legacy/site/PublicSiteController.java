package com.qwerty.legacy.site;

import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.common.Secrets;
import com.qwerty.legacy.media.application.MediaService;
import com.qwerty.legacy.media.api.MediaResponses;
import com.qwerty.legacy.media.domain.MediaItem;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import com.qwerty.legacy.memorial.domain.Memorial;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Server-rendered memorial pages: fast on phones, with link previews. No account needed. */
@Controller
@RequestMapping("/m/{slug}")
public class PublicSiteController {
    private final JdbcClient db;
    private final MediaService media;
    private final Secrets secrets;
    private final String publicUrl;
    private final MemorialAccess access;

    public PublicSiteController(JdbcClient db, MediaService media, Secrets secrets, MemorialAccess access,
            @Value("${app.public-url}") String publicUrl) {
        this.db = db;
        this.media = media;
        this.secrets = secrets;
        this.access = access;
        this.publicUrl = publicUrl;
    }

    public record Section(String title, String content) {}

    public record Tribute(UUID id, String name, String message) {}

    record Theme(String accent, String font, String layout, String accessCodeHash) {}

    @GetMapping
    String view(@PathVariable String slug, @RequestParam(required = false) String sent,
            HttpServletRequest request, HttpServletResponse response, HttpSession session, Model model) {
        headers(response);
        Memorial m = live(slug);
        if (m == null) {
            response.setStatus(404);
            return "unavailable";
        }
        Theme theme = theme(m.id());
        model.addAttribute("slug", slug);
        if (!allowed(m, theme, request)) {
            return "code";
        }
        int challengeA = ThreadLocalRandom.current().nextInt(1, 10);
        int challengeB = ThreadLocalRandom.current().nextInt(1, 10);
        session.setAttribute(PublicTributeController.challengeKey(slug), challengeA + challengeB);
        model.addAttribute("challengeA", challengeA);
        model.addAttribute("challengeB", challengeB);
        String agent = String.valueOf(request.getHeader("User-Agent")).toLowerCase();
        if (!agent.contains("bot") && !agent.startsWith("whatsapp") && !agent.contains("facebookexternalhit")) {
            db.sql("update memorials set visits=visits+1 where id=?").param(m.id()).update();
        }
        var items = media.list(m.id());
        model.addAttribute("m", m);
        model.addAttribute("theme", theme);
        model.addAttribute("url", publicUrl + "/m/" + slug);
        model.addAttribute("cover", items.stream().filter(MediaItem::cover).findFirst().orElse(null));
        model.addAttribute("albums", items.stream().collect(java.util.stream.Collectors.groupingBy(
                MediaItem::album, java.util.LinkedHashMap::new, java.util.stream.Collectors.toList())));
        model.addAttribute("media", items);
        model.addAttribute("sections", sections(m.id()));
        model.addAttribute("tributes", db.sql("""
                select id, name, message from tributes where memorial_id=? and status='APPROVED'
                order by created_at desc limit 200""").param(m.id()).query(Tribute.class).list());
        model.addAttribute("sent", sent);
        return "memorial";
    }

    @PostMapping("/unlock")
    String unlock(@PathVariable String slug, @RequestParam String code, HttpServletResponse response, Model model) {
        headers(response);
        Memorial m = live(slug);
        if (m == null) {
            response.setStatus(404);
            return "unavailable";
        }
        String hash = theme(m.id()).accessCodeHash();
        if (!Secrets.same(hash, secrets.sign("code:" + m.id() + ":" + code))) {
            response.setStatus(403);
            model.addAttribute("slug", slug);
            model.addAttribute("wrong", true);
            return "code";
        }
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("view", pass(m.id(), hash))
                .httpOnly(true).secure(publicUrl.startsWith("https")).sameSite("Lax")
                .path("/m/" + slug).maxAge(Duration.ofDays(1)).build().toString());
        return "redirect:/m/" + slug;
    }

    @GetMapping("/media/{id}")
    ResponseEntity<Resource> file(@PathVariable String slug, @PathVariable UUID id, HttpServletRequest request) {
        Memorial m = live(slug);
        if (m == null || !allowed(m, theme(m.id()), request)) {
            throw ApiException.notFound("File not found");
        }
        return MediaResponses.of(media.open(m.id(), id));
    }

    Memorial live(String slug) {
        return access.findBySlug(slug).filter(Memorial::isLive).orElse(null);
    }

    boolean allowed(Memorial m, HttpServletRequest request) {
        return allowed(m, theme(m.id()), request);
    }

    private boolean allowed(Memorial m, Theme theme, HttpServletRequest request) {
        if (!"RESTRICTED".equals(m.visibility())) {
            return true;
        }
        if (request.getCookies() != null) {
            for (var c : request.getCookies()) {
                if ("view".equals(c.getName()) && Secrets.same(pass(m.id(), theme.accessCodeHash()), c.getValue())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Changing the access code invalidates earlier cookies. */
    private String pass(UUID id, String codeHash) {
        return secrets.sign("view:" + id + ":" + codeHash);
    }

    private Theme theme(UUID id) {
        return db.sql("""
                select coalesce(m.accent, t.accent) as accent, coalesce(m.font, t.font) as font,
                coalesce(m.layout, t.layout) as layout, m.access_code_hash
                from memorials m join templates t on t.id=m.template_id where m.id=?""")
                .param(id).query(Theme.class).single();
    }

    private List<Section> sections(UUID id) {
        return db.sql("""
                select case kind when 'BIOGRAPHY' then 'Biography' when 'FAMILY' then 'Family'
                  when 'EDUCATION' then 'Education' when 'CAREER' then 'Career' when 'MILESTONES' then 'Milestones'
                  when 'FUNERAL' then 'Funeral arrangements' else 'Remembrance' end as title, content
                from sections where memorial_id=?
                order by array_position(array['BIOGRAPHY','FAMILY','EDUCATION','CAREER','MILESTONES','FUNERAL','REMEMBRANCE'], kind)""")
                .param(id).query(Section.class).list();
    }

    static void headers(HttpServletResponse response) {
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; style-src 'self' 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'");
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
