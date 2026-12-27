package com.qwerty.legacy.billing;

import com.qwerty.legacy.common.Secrets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** M-Pesa STK Push through the Probit custom aggregator. */
@Component
@ConditionalOnProperty(name = "app.payments.provider", havingValue = "custom")
class CustomProvider implements PaymentProvider {
    private final Environment env;
    private final String callbackUrl;

    CustomProvider(Environment env, Secrets secrets, @Value("${app.public-url}") String publicUrl) {
        this.env = env;
        String configuredCallback = env.getProperty("app.payments.custom.callback-url", "");
        this.callbackUrl = configuredCallback.isBlank()
                ? publicUrl + "/callbacks/mpesa/custom/" + secrets.sign("mpesa-custom-callback")
                : configuredCallback;
    }

    private String cfg(String name) {
        return env.getProperty("app.payments.custom." + name, "");
    }

    public String initiate(UUID paymentId, String phone, int amountKes) {
        String reference = cfg("requester-ref-prefix") + paymentId;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paybill", cfg("paybill"));
        body.put("amount", Integer.toString(amountKes));
        body.put("msisdn", phone);
        body.put("accountReference", paymentId.toString());
        body.put("transactionDesc", "Memorial");
        body.put("requesterReferenceId", reference);

        RestClient.create().post().uri(cfg("stk-url")).contentType(MediaType.APPLICATION_JSON)
                .body(body).retrieve().toBodilessEntity();
        return reference;
    }

    public Status query(String reference) {
        // The custom aggregator is callback-based. A scheduled provider status
        // endpoint is not part of this project's configured contract.
        return Status.PENDING;
    }

    String callbackUrl() {
        return callbackUrl;
    }
}
