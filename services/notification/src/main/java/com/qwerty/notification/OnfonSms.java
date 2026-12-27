package com.qwerty.notification;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Sends one message through the Onfon Media SMS API. */
@Component
public class OnfonSms {
    private final RestClient http;
    private final String url;
    private final String clientId;
    private final String apiKey;
    private final String accessKey;
    private final String senderId;

    public OnfonSms(@Value("${app.sms.url}") String url, @Value("${app.sms.client-id:}") String clientId,
            @Value("${app.sms.api-key:}") String apiKey, @Value("${app.sms.access-key:}") String accessKey,
            @Value("${app.sms.sender-id:}") String senderId) {
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(5));
        timeouts.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(timeouts).build();
        this.url = url.endsWith("/SendBulkSMS") ? url : url.replaceAll("/+$", "") + "/SendBulkSMS";
        this.clientId = clientId;
        this.apiKey = apiKey;
        this.accessKey = accessKey;
        this.senderId = senderId;
    }

    public boolean configured() {
        return !apiKey.isBlank() && !clientId.isBlank() && !accessKey.isBlank();
    }

    public void send(String mobile, String text) {
        String digits = mobile.replaceAll("\\D", "");
        if (digits.startsWith("0")) {
            digits = "254" + digits.substring(1);
        }
        Map<?, ?> reply = http.post().uri(url).header("AccessKey", accessKey)
                .header("Content-Type", "application/json")
                .body(Map.of("SenderId", senderId, "ClientId", clientId, "ApiKey", apiKey,
                        "MessageParameters", List.of(Map.of("Number", digits, "Text", text))))
                .retrieve().body(Map.class);
        if (reply == null || !"0".equals(String.valueOf(reply.get("ErrorCode")))) {
            throw new IllegalStateException("SMS rejected: " + (reply == null ? "no reply" : reply.get("ErrorDescription")));
        }
    }
}
