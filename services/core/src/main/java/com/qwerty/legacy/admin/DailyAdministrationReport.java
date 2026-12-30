package com.qwerty.legacy.admin;

import com.qwerty.legacy.notify.Notifier;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DailyAdministrationReport {
    private final Notifier notifier;

    public DailyAdministrationReport(Notifier notifier) {
        this.notifier = notifier;
    }

    @Scheduled(cron = "0 0 7 * * *", zone = "UTC")
    public void sendDailyReport() {
        String date = LocalDate.now(ZoneOffset.UTC).minusDays(1).toString();
        notifier.sendToRole("SYSTEM_ADMIN", "DLP-NOT065", "daily-report:" + date, Map.of("date", date));
    }
}
