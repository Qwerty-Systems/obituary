package com.qwerty.legacy.billing;

import java.util.UUID;

public interface PaymentProvider {
    enum Status { PENDING, SUCCEEDED, FAILED }

    /** Ask the customer to pay; returns the provider's reference for the request. */
    String initiate(UUID paymentId, String phone, int amountKes);

    /** The provider's own record is the only source of truth for success. */
    Status query(String reference);
}
