package com.qwerty.legacy.admin;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Settings that system administrators change without a redeploy. */
@RestController
@RequestMapping("/api/admin/settings")
public class SettingsController {
    private final JdbcClient db;
    private final Audit audit;

    SettingsController(JdbcClient db, Audit audit) {
        this.db = db;
        this.audit = audit;
    }

    record Settings(@NotNull @Min(1) @Max(90) Integer expiryReminderDays,
            @NotNull @Min(1) @Max(180) Integer archiveReminderDays, @NotNull Boolean smsEnabled,
            @NotNull Boolean paystackEnabled, @NotNull @Min(0) @Max(3650) Integer retentionDays,
            @NotNull @Pattern(regexp = "ADMIN_APPROVAL|IMMEDIATE") String archiveRestoreMode) {}

    record NotificationTemplate(String event, String name, String subject, String body, String smsBody,
            boolean emailEnabled, boolean inAppEnabled, boolean smsEnabled) {}

    record NotificationChange(@NotBlank @Size(max = 160) String subject,
            @NotBlank @Size(max = 4000) String body, @Size(max = 1000) String smsBody,
            @NotNull Boolean emailEnabled, @NotNull Boolean inAppEnabled, @NotNull Boolean smsEnabled) {}

    @GetMapping
    Settings get(User user) {
        user.require();
        Map<String, String> v = db.sql("select key, value from settings").query().listOfRows().stream()
                .collect(Collectors.toMap(r -> (String) r.get("key"), r -> (String) r.get("value")));
        return new Settings(Integer.valueOf(v.get("expiry_reminder_days")),
                Integer.valueOf(v.get("archive_reminder_days")), Boolean.valueOf(v.get("sms_enabled")),
                Boolean.valueOf(v.get("paystack_enabled")), Integer.valueOf(v.get("retention_days")),
                v.get("archive_restore_mode"));
    }

    @PutMapping
    @Transactional
    void save(User user, @Valid @RequestBody Settings s) {
        user.require();
        set("expiry_reminder_days", s.expiryReminderDays().toString());
        set("archive_reminder_days", s.archiveReminderDays().toString());
        set("sms_enabled", s.smsEnabled().toString());
        set("paystack_enabled", s.paystackEnabled().toString());
        set("retention_days", s.retentionDays().toString());
        set("archive_restore_mode", s.archiveRestoreMode());
        db.sql("""
                update memorials m set retention_expires_at =
                  case when ? = 0 then null else greatest(
                    coalesce(m.access_ends_at, '-infinity'::timestamptz),
                    coalesce(m.archive_ends_at, '-infinity'::timestamptz)
                  ) + make_interval(days => ?) end
                where m.state='EXPIRED' and m.purged_at is null
                  and (m.access_ends_at is not null or m.archive_ends_at is not null)""")
                .params(s.retentionDays(), s.retentionDays()).update();
        audit.log(user.id(), "SETTINGS_CHANGE", "PLATFORM", null, s.toString());
    }

    @GetMapping("/notifications")
    java.util.List<NotificationTemplate> notifications(User user) {
        user.require();
        return db.sql("""
                select event,name,subject,body,sms_body,email_enabled,in_app_enabled,sms_enabled
                from notification_templates order by event""").query(NotificationTemplate.class).list();
    }

    @PutMapping("/notifications/{event}")
    @Transactional
    void updateNotification(User user, @PathVariable String event,
            @Valid @RequestBody NotificationChange change) {
        user.require();
        if (!change.emailEnabled() && !change.inAppEnabled() && !change.smsEnabled()) {
            throw com.qwerty.legacy.common.ApiException.badRequest("Enable at least one delivery channel");
        }
        int updated = db.sql("""
                update notification_templates set subject=?,body=?,sms_body=?,email_enabled=?,
                  in_app_enabled=?,sms_enabled=?,updated_at=now() where event=?""")
                .params(change.subject(), change.body(), change.smsBody() == null ? "" : change.smsBody(),
                        change.emailEnabled(), change.inAppEnabled(), change.smsEnabled(), event).update();
        if (updated == 0) {
            throw com.qwerty.legacy.common.ApiException.notFound("Notification template not found");
        }
        audit.log(user.id(), "NOTIFICATION_TEMPLATE_UPDATE", "NOTIFICATION", event, change.subject());
    }

    private void set(String key, String value) {
        db.sql("update settings set value=? where key=?").params(value, key).update();
    }
}
