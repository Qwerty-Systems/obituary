package com.qwerty.legacy.admin;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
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
            @NotNull @Min(1) @Max(180) Integer archiveReminderDays, @NotNull Boolean smsEnabled, @NotNull Boolean paystackEnabled) {}

    @GetMapping
    Settings get(User user) {
        user.require();
        Map<String, String> v = db.sql("select key, value from settings").query().listOfRows().stream()
                .collect(Collectors.toMap(r -> (String) r.get("key"), r -> (String) r.get("value")));
        return new Settings(Integer.valueOf(v.get("expiry_reminder_days")),
                Integer.valueOf(v.get("archive_reminder_days")), Boolean.valueOf(v.get("sms_enabled")),
                Boolean.valueOf(v.get("paystack_enabled")));
    }

    @PutMapping
    @Transactional
    void save(User user, @Valid @RequestBody Settings s) {
        user.require();
        set("expiry_reminder_days", s.expiryReminderDays().toString());
        set("archive_reminder_days", s.archiveReminderDays().toString());
        set("sms_enabled", s.smsEnabled().toString());
        set("paystack_enabled", s.paystackEnabled().toString());
        audit.log(user.id(), "SETTINGS_CHANGE", "PLATFORM", null, s.toString());
    }

    private void set(String key, String value) {
        db.sql("update settings set value=? where key=?").params(value, key).update();
    }
}
