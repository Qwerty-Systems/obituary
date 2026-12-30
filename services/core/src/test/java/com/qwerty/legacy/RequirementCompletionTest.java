package com.qwerty.legacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.qwerty.legacy.archive.MemorialRetention;
import com.qwerty.legacy.admin.DailyAdministrationReport;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

class RequirementCompletionTest extends Fixtures {
    @Autowired MemorialRetention retention;
    @Autowired DailyAdministrationReport dailyReport;

    @BeforeEach
    void resetSettings() {
        db.sql("update settings set value='365' where key='retention_days'").update();
        db.sql("update settings set value='ADMIN_APPROVAL' where key='archive_restore_mode'").update();
        db.sql("update settings set value='7' where key='expiry_reminder_days'").update();
        db.sql("update settings set value='30' where key='archive_reminder_days'").update();
        db.sql("update settings set value='true' where key='sms_enabled'").update();
        db.sql("update settings set value='false' where key='paystack_enabled'").update();
    }

    @Test
    void adminsConfigureRetentionAndArchiveRestoreMode() throws Exception {
        mvc.perform(get("/api/admin/settings").with(as("admin@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retentionDays").value(365))
                .andExpect(jsonPath("$.archiveRestoreMode").value("ADMIN_APPROVAL"));

        mvc.perform(put("/api/admin/settings").with(as("admin@example.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expiryReminderDays":7,"archiveReminderDays":30,"smsEnabled":true,
                                 "paystackEnabled":false,"retentionDays":120,"archiveRestoreMode":"IMMEDIATE"}
                                """))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/settings").with(as("admin@example.com")))
                .andExpect(jsonPath("$.retentionDays").value(120))
                .andExpect(jsonPath("$.archiveRestoreMode").value("IMMEDIATE"));
    }

    @Test
    void restoresRequireReviewByDefaultAndReturnMemorialToPrivateWorkspace() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        publish(owner, id);
        db.sql("""
                update memorials set state='EXPIRED',access_ends_at=now()-interval '1 day',
                  retention_expires_at=now()+interval '1 day' where id=?""").param(UUID.fromString(id)).update();

        String created = mvc.perform(post("/api/memorials/" + id + "/restore-requests").with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Please restore\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String requestId = JsonPath.read(created, "$.id");
        mvc.perform(get("/api/admin/restore-requests").with(as("admin@example.com")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].memorialId").value(id));
        mvc.perform(post("/api/admin/restore-requests/" + requestId + "/approve").with(as("admin@example.com"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Restoration approved\"}"))
                .andExpect(status().isOk());
        assertThat(db.sql("select state from memorials where id=?").param(UUID.fromString(id))
                .query(String.class).single()).isEqualTo("UNPUBLISHED");
        assertThat(db.sql("select retention_expires_at from memorials where id=?").param(UUID.fromString(id))
                .query().singleRow().get("retention_expires_at")).isNull();
    }

    @Test
    void immediateRestoreModeDoesNotRepublishWithoutAValidPackageFlow() throws Exception {
        mvc.perform(put("/api/admin/settings").with(as("admin@example.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expiryReminderDays":7,"archiveReminderDays":30,"smsEnabled":true,
                                 "paystackEnabled":false,"retentionDays":365,"archiveRestoreMode":"IMMEDIATE"}
                                """))
                .andExpect(status().isOk());
        String owner = newEmail();
        String id = readyMemorial(owner);
        publish(owner, id);
        db.sql("""
                update memorials set state='EXPIRED',access_ends_at=now()-interval '1 day',
                  retention_expires_at=now()+interval '1 day' where id=?""").param(UUID.fromString(id)).update();
        mvc.perform(post("/api/memorials/" + id + "/restore-requests").with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(db.sql("select state from memorials where id=?").param(UUID.fromString(id))
                .query(String.class).single()).isEqualTo("UNPUBLISHED");
    }

    @Test
    void automaticRetentionPurgesContentButPreservesTheAccountAndPaymentHistory() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        String mediaId = upload(owner, id, png(16));
        publish(owner, id);
        db.sql("""
                update memorials set state='EXPIRED',access_ends_at=now()-interval '400 days',
                  retention_expires_at=now()-interval '1 second' where id=?""").param(UUID.fromString(id)).update();

        retention.purgeExpired();

        assertThat(db.sql("select state from memorials where id=?").param(UUID.fromString(id))
                .query(String.class).single()).isEqualTo("PURGED");
        assertThat(db.sql("select count(*) from media where id=?").param(UUID.fromString(mediaId))
                .query(Long.class).single()).isZero();
        assertThat(db.sql("select count(*) from payments where memorial_id=?").param(UUID.fromString(id))
                .query(Long.class).single()).isEqualTo(1);
        mvc.perform(get("/api/memorials/" + id).with(as(owner))).andExpect(status().isNotFound());
    }

    @Test
    void packageUpgradeQuoteCreditsUnusedValueAndExportHonorsSelectedMediaOwnership() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        String mediaId = upload(owner, id, png(16));
        publish(owner, id);
        db.sql("update memorials set access_ends_at=now()+interval '15 days' where id=?")
                .param(UUID.fromString(id)).update();

        UUID standard = db.sql("select id from packages where code='STANDARD'").query(UUID.class).single();
        String quote = mvc.perform(get("/api/memorials/" + id + "/upgrade-quote")
                        .param("packageId", standard.toString()).with(as(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int credit = JsonPath.read(quote, "$.creditKes");
        assertThat(credit).isBetween(400, 500);
        assertThat(JsonPath.<Integer>read(quote, "$.amountDueKes")).isEqualTo(2500 - credit);

        mvc.perform(get("/api/memorials/" + id + "/export").param("mediaIds", mediaId).with(as(owner)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/memorials/" + id + "/export")
                        .param("mediaIds", UUID.randomUUID().toString()).with(as(owner)))
                .andExpect(status().isNotFound());
    }

    @Test
    void moderatorsCanRemoveAnIndividualMediaItemWithAReason() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        String mediaId = upload(owner, id, png(16));
        mvc.perform(delete("/api/admin/memorials/" + id + "/media/" + mediaId).with(as("admin@example.com"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Policy violation\"}"))
                .andExpect(status().isOk());
        assertThat(db.sql("select count(*) from media where id=?").param(UUID.fromString(mediaId))
                .query(Long.class).single()).isZero();
    }

    @Test
    void dateBoundedReportingReturnsPlatformActivity() throws Exception {
        String day = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(get("/api/admin/reporting").param("from", day).param("to", day)
                        .with(as("admin@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrations").isNumber())
                .andExpect(jsonPath("$.memorials_published").isNumber())
                .andExpect(jsonPath("$.current_storage_bytes").isNumber())
                .andExpect(jsonPath("$.payment_transactions").isNumber());
    }

    @Test
    void administratorsCanUpdateNotificationWordingAndChannels() throws Exception {
        assertThat(db.sql("select count(*) from notification_templates").query(Long.class).single()).isEqualTo(66L);
        mvc.perform(get("/api/admin/settings/notifications").with(as("admin@example.com")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].event").isNotEmpty());
        mvc.perform(put("/api/admin/settings/notifications/DLP-NOT002").with(as("admin@example.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subject":"Hello {{name}}","body":"Welcome {{name}}",
                                 "smsBody":"","emailEnabled":true,"inAppEnabled":true,"smsEnabled":false}
                                """))
                .andExpect(status().isOk());
        assertThat(db.sql("select subject from notification_templates where event='DLP-NOT002'")
                .query(String.class).single()).isEqualTo("Hello {{name}}");
    }

    @Test
    void implementedLifecycleActionsQueueTheirConfiguredNotifications() throws Exception {
        mvc.perform(get("/api/admin/settings").with(as("admin@example.com"))).andExpect(status().isOk());
        String owner = newEmail();
        String memorialId = readyMemorial(owner);
        mvc.perform(put("/api/me").with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Jane Wanjiku Updated\",\"mobile\":\"0712345678\"}"))
                .andExpect(status().isOk());
        UUID currentTemplate = db.sql("select template_id from memorials where id=?")
                .param(UUID.fromString(memorialId)).query(UUID.class).single();
        UUID otherTemplate = db.sql("select id from templates where tier=1 and active and id<>? limit 1")
                .param(currentTemplate).query(UUID.class).single();
        mvc.perform(put("/api/memorials/" + memorialId).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\":\"" + otherTemplate
                                + "\",\"fullName\":\"Jane Wanjiku\",\"diedOn\":\"2026-12-01\"}"))
                .andExpect(status().isOk());
        String mediaId = upload(owner, memorialId, png(16));
        mvc.perform(delete("/api/memorials/" + memorialId + "/media/" + mediaId).with(as(owner)))
                .andExpect(status().isOk());
        publish(owner, memorialId);
        mvc.perform(post("/api/memorials/" + memorialId + "/share").with(as(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channel\":\"EMAIL\",\"recipients\":[\"guest@example.com\"],\"message\":\"\"}"))
                .andExpect(status().isOk());
        dailyReport.sendDailyReport();

        UUID ownerId = db.sql("select id from users where email=?").param(owner).query(UUID.class).single();
        assertThat(db.sql("select event from notifications where user_id=?").param(ownerId)
                .query(String.class).list())
                .contains("DLP-NOT007", "DLP-NOT008", "DLP-NOT013", "DLP-NOT017",
                        "DLP-NOT047", "DLP-NOT048", "DLP-NOT049", "DLP-NOT051",
                        "DLP-NOT052", "DLP-NOT055", "DLP-NOT019", "DLP-NOT020",
                        "DLP-NOT005", "DLP-NOT009", "DLP-NOT027");

        UUID adminId = db.sql("select id from users where email='admin@example.com'")
                .query(UUID.class).single();
        assertThat(db.sql("select event from notifications where user_id=?").param(adminId)
                .query(String.class).list()).contains("DLP-NOT057", "DLP-NOT058", "DLP-NOT065");
    }
}
