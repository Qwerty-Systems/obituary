package com.qwerty.legacy.billing;

import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.notify.Notifier;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Settles payments exactly once and applies what was bought. */
@Service
public class Payments {
    private static final Logger log = LoggerFactory.getLogger(Payments.class);
    private final JdbcClient db;
    private final PaymentProvider provider;
    private final Paystack paystack;
    private final TransactionTemplate tx;
    private final Notifier notifier;
    private final Audit audit;

    public Payments(JdbcClient db, PaymentProvider provider, TransactionTemplate tx, Notifier notifier, Audit audit,
            Paystack paystack) {
        this.paystack = paystack;
        this.db = db;
        this.provider = provider;
        this.tx = tx;
        this.notifier = notifier;
        this.audit = audit;
    }

    record Open(UUID id, String providerRef, int amountKes) {}

    record Settled(UUID memorialId, UUID userId, UUID packageId, int amountKes, String email) {}

    /** Ask the provider, then record the outcome. Safe to call repeatedly. */
    void verify(UUID paymentId, String mpesaReceipt) {
        var open = db.sql("select id, provider_ref, amount_kes from payments where id=? and status='PENDING' and provider_ref is not null")
                .param(paymentId).query(Open.class).optional();
        if (open.isEmpty()) {
            return;
        }
        String ref = open.get().providerRef();
        boolean online = ref.startsWith(Paystack.PREFIX);
        var status = online ? paystack.status(ref, open.get().amountKes()) : provider.query(ref);
        if (status != PaymentProvider.Status.PENDING) {
            settle(paymentId, status == PaymentProvider.Status.SUCCEEDED, online ? ref : mpesaReceipt);
        }
    }

    void settle(UUID paymentId, boolean success, String mpesaReceipt) {
        tx.executeWithoutResult(t -> {
            String receipt = success ? (mpesaReceipt != null ? mpesaReceipt : "DL-" + paymentId) : null;
            // The status guard makes settlement idempotent.
            int changed = db.sql("update payments set status=?, receipt=?, updated_at=now() where id=? and status='PENDING'")
                    .params(success ? "SUCCEEDED" : "FAILED", receipt, paymentId).update();
            if (changed == 0) {
                return;
            }
            Settled p = db.sql("""
                    select p.memorial_id, p.user_id, p.package_id, p.amount_kes, u.email
                    from payments p join users u on u.id=p.user_id where p.id=?""")
                    .param(paymentId).query(Settled.class).single();
            if (success) {
                grant(p.memorialId(), p.packageId());
            }
            audit.log(p.userId(), success ? "PAYMENT_SUCCEEDED" : "PAYMENT_FAILED", "PAYMENT", paymentId, null);
            notifier.send(p.userId(), p.email(), success ? "DLP-NOT049" : "DLP-NOT050", "payment:" + paymentId,
                    success ? "Payment received" : "Payment unsuccessful",
                    success ? "We received KES " + p.amountKes() + ". Receipt: " + receipt
                            : "Your payment of KES " + p.amountKes() + " was not completed. You can try again.");
        });
    }

    private void grant(UUID memorialId, UUID packageId) {
        int archive = db.sql("""
                update memorials m set
                  preservation='ARCHIVED', archive_reminded=false,
                  archive_ends_at = greatest(now(), coalesce(m.archive_ends_at, now())) + make_interval(days => p.archive_days)
                from packages p where p.id=? and m.id=? and p.kind='ARCHIVE'""")
                .params(packageId, memorialId).update();
        if (archive == 1) {
            return;
        }
        // A publication package. If already published, this also extends public access.
        db.sql("""
                update memorials m set package_id=p.id, expiry_reminded=false, updated_at=now(),
                  access_ends_at = case when m.published_at is null then null
                    else greatest(now(), m.access_ends_at) + make_interval(days => p.access_days) end,
                  state = case when m.state='EXPIRED' then 'PUBLISHED' else m.state end
                from packages p where p.id=? and m.id=?""")
                .params(packageId, memorialId).update();
    }

    /** Callbacks get lost; this resolves anything left open. */
    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    void reconcile() {
        for (UUID id : db.sql("select id from payments where status='PENDING' and created_at < now() - interval '1 minute' limit 50")
                .query(UUID.class).list()) {
            try {
                verify(id, null);
            } catch (RuntimeException e) {
                log.warn("could not verify payment {}: {}", id, e.getMessage());
            }
        }
        db.sql("update payments set status='FAILED', updated_at=now() where status='PENDING' and created_at < now() - interval '1 day'")
                .update();
    }
}
