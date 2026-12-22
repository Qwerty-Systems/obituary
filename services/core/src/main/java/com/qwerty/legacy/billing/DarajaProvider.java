package com.qwerty.legacy.billing;

import com.qwerty.legacy.common.Secrets;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** M-Pesa Daraja STK push (Lipa na M-Pesa Online). */
@Component
@ConditionalOnProperty(name = "app.payments.provider", havingValue = "daraja", matchIfMissing = true)
class DarajaProvider implements PaymentProvider {
    private static final Logger log = LoggerFactory.getLogger(DarajaProvider.class);
    private final RestClient http;
    private final Environment env;
    private final String callbackUrl;

    DarajaProvider(Environment env, Secrets secrets, @Value("${app.public-url}") String publicUrl) {
        this.env = env;
        this.http = RestClient.create(env.getRequiredProperty("app.payments.daraja.base-url"));
        this.callbackUrl = publicUrl + "/callbacks/mpesa/" + secrets.sign("mpesa-callback");
    }

    private String cfg(String name) {
        return env.getProperty("app.payments.daraja." + name, "");
    }

    private String token() {
        Map<?, ?> body = http.get().uri("/oauth/v1/generate?grant_type=client_credentials")
                .headers(h -> h.setBasicAuth(cfg("consumer-key"), cfg("consumer-secret")))
                .retrieve().body(Map.class);
        return (String) body.get("access_token");
    }

    private Map<String, Object> signedRequest() {
        String timestamp = ZonedDateTime.now(ZoneId.of("Africa/Nairobi"))
                .format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String password = Base64.getEncoder().encodeToString(
                (cfg("shortcode") + cfg("passkey") + timestamp).getBytes(StandardCharsets.UTF_8));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("BusinessShortCode", cfg("shortcode"));
        m.put("Password", password);
        m.put("Timestamp", timestamp);
        return m;
    }

    private Map<?, ?> post(String path, Map<String, Object> body) {
        String token = token();
        return http.post().uri(path).headers(h -> h.setBearerAuth(token)).contentType(MediaType.APPLICATION_JSON)
                .body(body).retrieve().body(Map.class);
    }

    public String initiate(UUID paymentId, String phone, int amountKes) {
        Map<String, Object> body = signedRequest();
        body.put("TransactionType", "CustomerPayBillOnline");
        body.put("Amount", amountKes);
        body.put("PartyA", phone);
        body.put("PartyB", cfg("shortcode"));
        body.put("PhoneNumber", phone);
        body.put("CallBackURL", callbackUrl);
        body.put("AccountReference", paymentId.toString().substring(0, 12));
        body.put("TransactionDesc", "Memorial");
        Object ref = post("/mpesa/stkpush/v1/processrequest", body).get("CheckoutRequestID");
        if (ref == null) {
            throw new IllegalStateException("M-Pesa did not accept the request");
        }
        return ref.toString();
    }

    public Status query(String reference) {
        Map<String, Object> body = signedRequest();
        body.put("CheckoutRequestID", reference);
        try {
            Object code = post("/mpesa/stkpushquery/v1/query", body).get("ResultCode");
            if (code == null || "4999".equals(code.toString())) {
                return Status.PENDING;
            }
            return "0".equals(code.toString()) ? Status.SUCCEEDED : Status.FAILED;
        } catch (RestClientException e) {
            // Daraja answers with an error while the customer has not yet responded.
            log.debug("STK query for {} not final: {}", reference, e.getMessage());
            return Status.PENDING;
        }
    }
}
