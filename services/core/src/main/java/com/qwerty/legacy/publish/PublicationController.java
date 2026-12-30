package com.qwerty.legacy.publish;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.common.Secrets;
import com.qwerty.legacy.media.application.MediaService;
import com.qwerty.legacy.media.domain.Limits;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import com.qwerty.legacy.notify.Notifier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/memorials/{id}")
public class PublicationController {
    private static final int DAILY_EMAIL_LIMIT = 100;
    private final JdbcClient db;
    private final MemorialAccess access;
    private final MediaService media;
    private final Notifier notifier;
    private final Audit audit;
    private final String publicUrl;

    public PublicationController(JdbcClient db, MemorialAccess access, MediaService media, Notifier notifier,
            Audit audit, @Value("${app.public-url}") String publicUrl) {
        this.db = db;
        this.access = access;
        this.media = media;
        this.notifier = notifier;
        this.audit = audit;
        this.publicUrl = publicUrl;
    }

    record Share(@NotNull @Pattern(regexp = "EMAIL|SMS|WHATSAPP|COPY") String channel,
            @Size(max = 20) List<@Email String> recipients, @Size(max = 500) String message) {}

    @PostMapping("/publish")
    @Transactional
    Memorial publish(User user, @PathVariable UUID id) {
        access.owned(user, id);
        db.sql("select id from memorials where id=? for update").param(id).query(UUID.class).single();
        Memorial m = access.find(id);
        if ("PUBLISHED".equals(m.state())) {
            return m; // repeating the request changes nothing
        }
        if (!"READY".equals(m.state()) && !"UNPUBLISHED".equals(m.state())) {
            throw ApiException.conflict("Mark the memorial as ready before publishing");
        }
        if (m.packageId() == null) {
            throw ApiException.conflict("Choose and pay for a package first");
        }
        record Plan(int accessDays, int archiveDays, int templateTier, int maxPhotos, int maxVideos, int storageMb) {}
        Plan plan = db.sql("""
                select access_days, archive_days, template_tier, max_photos, max_videos, storage_mb
                from packages where id=?""").param(m.packageId()).query(Plan.class).single();
        int tier = db.sql("select tier from templates where id=?").param(m.templateId()).query(Integer.class).single();
        if (tier > plan.templateTier()
                || !new Limits(plan.maxPhotos(), plan.maxVideos(), plan.storageMb()).covers(media.usage(id))) {
            throw ApiException.conflict("The memorial no longer fits your package");
        }
        if (m.publishedAt() == null) {
            db.sql("""
                    update memorials set state='PUBLISHED', slug=?, published_at=now(),
                    access_ends_at=now() + make_interval(days => ?),
                    preservation = case when ? > 0 then 'ARCHIVED' else preservation end,
                    archive_ends_at = case when ? > 0 then now() + make_interval(days => ?) else archive_ends_at end,
                    updated_at=now() where id=?""")
                    .params(Secrets.token(12), plan.accessDays(), plan.archiveDays(), plan.archiveDays(),
                            plan.archiveDays(), id)
                    .update();
        } else {
            if (m.accessEndsAt().isBefore(java.time.OffsetDateTime.now())) {
                throw ApiException.conflict("Public access has ended. Buy an extension first.");
            }
            db.sql("update memorials set state='PUBLISHED', updated_at=now() where id=?").param(id).update();
        }
        Memorial published = access.find(id);
        audit.log(user.id(), "PUBLISH", "MEMORIAL", id, null);
        notifier.send(user.id(), user.email(), "DLP-NOT019", "published:" + id + ":" + published.updatedAt(),
                Map.of("name", published.fullName(), "url", url(published)));
        notifier.send(user.id(), user.email(), "DLP-NOT020", "published-url:" + id + ":" + published.updatedAt(),
                Map.of("name", published.fullName(), "url", url(published)));
        return published;
    }

    @PostMapping("/suspend")
    Memorial suspend(User user, @PathVariable UUID id) {
        return move(user, id, "PUBLISHED", "SUSPENDED", "SUSPEND");
    }

    @PostMapping("/reactivate")
    Memorial reactivate(User user, @PathVariable UUID id) {
        Memorial m = access.owned(user, id);
        if (m.suspendedByAdmin()) {
            throw ApiException.forbidden("An administrator suspended this memorial. Contact support.");
        }
        if (m.accessEndsAt() != null && m.accessEndsAt().isBefore(java.time.OffsetDateTime.now())) {
            throw ApiException.conflict("Public access has ended. Buy an extension first.");
        }
        return move(user, id, "SUSPENDED", "PUBLISHED", "REACTIVATE");
    }

    @PostMapping("/unpublish")
    Memorial unpublish(User user, @PathVariable UUID id) {
        return move(user, id, "PUBLISHED", "UNPUBLISHED", "UNPUBLISH");
    }

    private Memorial move(User user, UUID id, String from, String to, String action) {
        access.owned(user, id);
        int n = db.sql("update memorials set state=?, updated_at=now() where id=? and state=?").params(to, id, from).update();
        if (n == 0) {
            throw ApiException.conflict("Not possible from the memorial's current state");
        }
        audit.log(user.id(), action, "MEMORIAL", id, null);
        return access.find(id);
    }

    @GetMapping(value = "/qr", produces = MediaType.IMAGE_PNG_VALUE)
    ResponseEntity<byte[]> qr(User user, @PathVariable UUID id) throws WriterException, IOException {
        Memorial m = published(access.editable(user, id));
        var out = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(new QRCodeWriter().encode(url(m), BarcodeFormat.QR_CODE, 800, 800), "PNG", out);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(out.toByteArray());
    }

    @PostMapping("/share")
    @Transactional
    Map<String, String> share(User user, @PathVariable UUID id, @Valid @RequestBody Share share) {
        Memorial m = published(access.editable(user, id));
        if (!m.isLive()) {
            throw ApiException.conflict("Only live memorials can be shared");
        }
        String message = share.message() == null || share.message().isBlank()
                ? "In loving memory of " + m.fullName() + "." : share.message();
        String link = url(m);
        if ("EMAIL".equals(share.channel())) {
            if (share.recipients() == null || share.recipients().isEmpty()) {
                throw ApiException.badRequest("Add at least one email address");
            }
            long today = db.sql("""
                    select count(*) from shares where memorial_id=? and channel='EMAIL'
                    and created_at > now() - interval '1 day'""").param(id).query(Long.class).single();
            if (today + share.recipients().size() > DAILY_EMAIL_LIMIT) {
                throw ApiException.conflict("Daily email sharing limit reached");
            }
            for (String to : share.recipients()) {
                notifier.send(null, to, "DLP-NOT026", "share:" + UUID.randomUUID(),
                        Map.of("name", m.fullName(), "message", message, "url", link));
                record(id, "EMAIL", to, "SUBMITTED");
            }
            notifier.send(user.id(), user.email(), "DLP-NOT027",
                    "share-complete:" + id + ":" + UUID.randomUUID(), Map.of());
        } else {
            // Other channels open in the user's own app; delivery is not observable.
            record(id, share.channel(), null, "INITIATED");
        }
        return Map.of("url", link, "message", message + " " + link);
    }

    @GetMapping("/stats")
    Map<String, Object> stats(User user, @PathVariable UUID id) {
        Memorial m = access.editable(user, id);
        var shares = db.sql("select channel, count(*) as total from shares where memorial_id=? group by channel")
                .param(id).query().listOfRows();
        return Map.of("visits", m.visits(), "shares", shares);
    }

    private void record(UUID memorialId, String channel, String recipient, String status) {
        db.sql("insert into shares(memorial_id, channel, recipient, status) values (?,?,?,?)")
                .params(memorialId, channel, recipient, status).update();
    }

    private static Memorial published(Memorial m) {
        if (m.slug() == null) {
            throw ApiException.conflict("Publish the memorial first");
        }
        return m;
    }

    private String url(Memorial m) {
        return publicUrl + "/m/" + m.slug();
    }
}
