package com.qwerty.legacy.billing;

import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Development only: every payment succeeds unless the phone number ends in 000. */
@Component
@ConditionalOnProperty(name = "app.payments.provider", havingValue = "mock")
class MockProvider implements PaymentProvider {
    MockProvider() {
        LoggerFactory.getLogger(MockProvider.class).warn("MOCK PAYMENTS ENABLED: no money is collected");
    }

    public String initiate(UUID paymentId, String phone, int amountKes) {
        return (phone.endsWith("000") ? "mock-fail-" : "mock-ok-") + paymentId;
    }

    public Status query(String reference) {
        return reference.startsWith("mock-fail-") ? Status.FAILED : Status.SUCCEEDED;
    }
}
