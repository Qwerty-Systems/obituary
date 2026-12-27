package com.qwerty.legacy.billing;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Bank (Pesalink) and card payments on Paystack's hosted checkout. */
@Component
class Paystack {
    static final String PREFIX = "PS-";
    private final JdbcClient db;
    private final String key;
    private final RestClient http;

    Paystack(JdbcClient db, @Value("${PAYSTACK_SECRET_KEY:}") String key) {
        this.db = db;
        this.key = key;
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(5));
        timeouts.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().baseUrl("https://api.paystack.co").requestFactory(timeouts).build();
    }

    boolean enabled() {
        return !key.isBlank() && db.sql("select value from settings where key='paystack_enabled'")
                .query(String.class).optional().map(Boolean::parseBoolean).orElse(false);
    }

    /** Returns the page where the customer pays. */
    String initialize(String reference, String email, int amountKes, String returnUrl) {
        Map<?, ?> reply = http.post().uri("/transaction/initialize")
                .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                .body(Map.of("reference", reference, "email", email, "amount", amountKes * 100L, "currency", "KES",
                        "callback_url", returnUrl, "channels", List.of("bank_transfer", "card")))
                .retrieve().body(Map.class);
        if (reply != null && reply.get("data") instanceof Map<?, ?> data && data.get("authorization_url") != null) {
            return data.get("authorization_url").toString();
        }
        throw new IllegalStateException("Paystack did not return a checkout page");
    }

    /** Asks Paystack itself. Success counts only when amount and currency match what we charged. */
    PaymentProvider.Status status(String reference, int amountKes) {
        Map<?, ?> reply = http.get().uri("/transaction/verify/{reference}", reference)
                .header("Authorization", "Bearer " + key).retrieve().body(Map.class);
        if (reply == null || !(reply.get("data") instanceof Map<?, ?> data)) {
            return PaymentProvider.Status.PENDING;
        }
        String status = String.valueOf(data.get("status"));
        if ("success".equals(status) && "KES".equals(data.get("currency"))
                && data.get("amount") instanceof Number paid && paid.longValue() == amountKes * 100L) {
            return PaymentProvider.Status.SUCCEEDED;
        }
        return "failed".equals(status) || "reversed".equals(status)
                ? PaymentProvider.Status.FAILED : PaymentProvider.Status.PENDING;
    }

    boolean signedByPaystack(byte[] body, String signature) {
        if (key.isBlank() || signature == null) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return MessageDigest.isEqual(HexFormat.of().formatHex(mac.doFinal(body)).getBytes(StandardCharsets.US_ASCII),
                    signature.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
