package com.qwerty.legacy.billing;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.common.Secrets;
import com.qwerty.legacy.media.application.MediaService;
import com.qwerty.legacy.media.domain.Limits;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import com.qwerty.legacy.notify.Notifier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BillingController {
    private final JdbcClient db;
    private final MemorialAccess access;
    private final MediaService media;
    private final Payments payments;
    private final PaymentProvider provider;
    private final Secrets secrets;
    private final Notifier notifier;

    public BillingController(JdbcClient db, MemorialAccess access, MediaService media, Payments payments,
            PaymentProvider provider, Secrets secrets, Paystack paystack, Notifier notifier,
            @org.springframework.beans.factory.annotation.Value("${app.public-url}") String publicUrl,
            @org.springframework.beans.factory.annotation.Value("${app.payments.paystack.callback-url:}") String paystackCallbackUrl) {
        this.paystack = paystack;
        this.publicUrl = publicUrl;
        this.paystackCallbackUrl = paystackCallbackUrl;
        this.db = db;
        this.access = access;
        this.media = media;
        this.payments = payments;
        this.provider = provider;
        this.secrets = secrets;
        this.notifier = notifier;
    }

    record Package(UUID id, String code, String name, String description, int priceKes, int templateTier, int maxPhotos, int maxVideos,
            int storageMb, int accessDays, int archiveDays, String kind, boolean active) {}

    record Order(@NotNull UUID packageId,
            @Pattern(regexp = "^(\\+?254|0)[17][0-9]{8}$", message = "Use a Kenyan mobile number") String phone) {}

    record Payment(UUID id, UUID memorialId, UUID packageId, int amountKes, String status, String receipt,
            OffsetDateTime createdAt, int listPriceKes, int creditKes) {}

    record UpgradeQuote(UUID packageId, int listPriceKes, int creditKes, int amountDueKes,
            UUID currentPackageId) {}

    record CurrentPackage(UUID id, String kind, int priceKes, int periodDays,
            OffsetDateTime expiresAt, int paidPriceKes) {}

    private final Paystack paystack;
    private final String publicUrl;
    private final String paystackCallbackUrl;

    record Choice(@jakarta.validation.constraints.NotNull UUID packageId) {}

    @GetMapping("/api/payment-options")
    java.util.Map<String, Boolean> options() {
        return java.util.Map.of("online", paystack.enabled());
    }

    /** Bank or card: returns Paystack's checkout page, reusing one that is still open. */
    @PostMapping("/api/memorials/{memorialId}/checkout")
    java.util.Map<String, String> checkout(User user, @PathVariable UUID memorialId, @Valid @RequestBody Choice choice) {
        Memorial m = access.owned(user, memorialId);
        if (!paystack.enabled()) {
            throw ApiException.badRequest("Bank and card payments are not available");
        }
        Package p = db.sql("""
                select id, code, name, coalesce(description,'') description, price_kes, template_tier, max_photos, max_videos, storage_mb, access_days,
                archive_days, kind, active from packages where id=? and active and price_kes > 0""").param(choice.packageId())
                .query(Package.class).optional().orElseThrow(() -> ApiException.badRequest("That package is not available"));
        check(m, p);
        UpgradeQuote quote = quote(m, p);
        if (quote.amountDueKes() == 0) {
            throw ApiException.badRequest("No payment is due for this package. Apply it from the memorial payment options.");
        }
        var open = db.sql("select checkout_url from payments where memorial_id=? and package_id=? and status='PENDING' and checkout_url is not null")
                .params(memorialId, p.id()).query(String.class).optional();
        if (open.isPresent()) {
            return java.util.Map.of("url", open.get());
        }
        UUID id = db.sql("""
                insert into payments(memorial_id,user_id,package_id,amount_kes,list_price_kes,credit_kes,
                  upgrade_from_package_id,phone) values (?,?,?,?,?,?,?,'') returning id""")
                .params(memorialId, user.id(), p.id(), quote.amountDueKes(), quote.listPriceKes(),
                        quote.creditKes(), quote.currentPackageId())
                .query(UUID.class).single();
        notifyPackageSelected(user, m, p, quote, id);
        String ref = Paystack.PREFIX + id;
        try {
            String callbackUrl = paystackCallbackUrl.isBlank()
                    ? publicUrl + "/memorials/" + memorialId
                    : paystackCallbackUrl.replace("{memorialId}", memorialId.toString());
            String url = paystack.initialize(ref, user.email(), quote.amountDueKes(), callbackUrl);
            db.sql("update payments set provider_ref=?, checkout_url=? where id=?").params(ref, url, id).update();
            notifier.send(user.id(), user.email(), "DLP-NOT048", "payment-start:" + id,
                    Map.of("amount", Integer.toString(quote.amountDueKes()), "package", p.name()));
            notifier.send(user.id(), user.email(), "DLP-NOT051", "payment-pending:" + id,
                    Map.of("amount", Integer.toString(quote.amountDueKes())));
            notifyArchiveRequest(user, m, p, id);
            return java.util.Map.of("url", url);
        } catch (RuntimeException e) {
            LoggerFactory.getLogger(getClass()).warn("checkout {} could not start: {}", id, e.getMessage());
            payments.settle(id, false, null);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Checkout could not be opened. Try again.");
        }
    }

    /** Signed by Paystack, and still confirmed with Paystack before anything is granted. */
    @PostMapping("/callbacks/paystack")
    void paystackEvent(@RequestBody byte[] body,
            @RequestHeader(value = "x-paystack-signature", required = false) String signature) {
        if (!paystack.signedByPaystack(body, signature)) {
            throw ApiException.notFound("Not found");
        }
        var text = new String(body, java.nio.charset.StandardCharsets.UTF_8);
        var found = java.util.regex.Pattern.compile("\"reference\"\\s*:\\s*\"(PS-[0-9a-f-]{36})\"").matcher(text);
        if (found.find()) {
            db.sql("select id from payments where provider_ref=?").param(found.group(1)).query(UUID.class)
                    .optional().ifPresent(id -> payments.verify(id, null));
        }
    }

    private static final String PAYMENT =
            "select id, memorial_id, package_id, amount_kes, status, receipt, created_at, list_price_kes, credit_kes from payments ";

    @GetMapping("/api/packages")
    List<Package> packages() {
        return db.sql("""
                select id, code, name, coalesce(description,'') description, price_kes, template_tier, max_photos, max_videos, storage_mb, access_days,
                archive_days, kind, active from packages where active order by kind desc, price_kes""").query(Package.class).list();
    }

    @GetMapping("/api/memorials/{memorialId}/upgrade-quote")
    UpgradeQuote upgradeQuote(User user, @PathVariable UUID memorialId,
            @org.springframework.web.bind.annotation.RequestParam UUID packageId) {
        Memorial m = access.owned(user, memorialId);
        Package p = db.sql("""
                select id,code,name,coalesce(description,'') description,price_kes,template_tier,max_photos,max_videos,
                  storage_mb,access_days,archive_days,kind,active from packages where id=? and active""")
                .param(packageId).query(Package.class).optional()
                .orElseThrow(() -> ApiException.badRequest("That package is not available"));
        check(m, p);
        return quote(m, p);
    }

    @PostMapping("/api/memorials/{memorialId}/payments")
    Payment start(User user, @PathVariable UUID memorialId, @Valid @RequestBody Order order) {
        Memorial m = access.owned(user, memorialId);
        Package p = db.sql("""
                select id, code, name, coalesce(description,'') description, price_kes, template_tier, max_photos, max_videos, storage_mb, access_days,
                archive_days, kind, active from packages where id=? and active""").param(order.packageId())
                .query(Package.class).optional().orElseThrow(() -> ApiException.badRequest("That package is not available"));
        check(m, p);
        UpgradeQuote quote = quote(m, p);
        if (quote.amountDueKes() > 0 && order.phone() == null) {
            throw ApiException.badRequest("Enter a mobile number to pay with M-Pesa");
        }
        String phone = order.phone() == null ? "" : "254" + order.phone().substring(order.phone().length() - 9);
        // A unique index allows only one open request per memorial and package.
        if (db.sql("select count(*) from payments where memorial_id=? and package_id=? and status='PENDING' and checkout_url is not null")
                .params(memorialId, p.id()).query(Long.class).single() > 0) {
            throw ApiException.conflict("A bank or card checkout is still open. Choose \"Pay by bank or card\" to finish it.");
        }
        UUID id = db.sql("""
                insert into payments(memorial_id,user_id,package_id,amount_kes,list_price_kes,credit_kes,
                  upgrade_from_package_id,phone) values (?,?,?,?,?,?,?,?) returning id""")
                .params(memorialId, user.id(), p.id(), quote.amountDueKes(), quote.listPriceKes(),
                        quote.creditKes(), quote.currentPackageId(), phone).query(UUID.class).single();
        notifyPackageSelected(user, m, p, quote, id);
        if (quote.amountDueKes() == 0) {
            payments.settle(id, true, null);
        } else {
            try {
                String ref = provider.initiate(id, phone, quote.amountDueKes());
                db.sql("update payments set provider_ref=? where id=?").params(ref, id).update();
                notifier.send(user.id(), user.email(), "DLP-NOT048", "payment-start:" + id,
                        Map.of("amount", Integer.toString(quote.amountDueKes()), "package", p.name()));
                notifier.send(user.id(), user.email(), "DLP-NOT051", "payment-pending:" + id,
                        Map.of("amount", Integer.toString(quote.amountDueKes())));
                notifyArchiveRequest(user, m, p, id);
            } catch (RuntimeException e) {
                LoggerFactory.getLogger(getClass()).warn("payment {} could not start: {}", id, e.getMessage());
                payments.settle(id, false, null);
                throw new ApiException(HttpStatus.BAD_GATEWAY, "The payment request could not be sent. Try again.");
            }
        }
        return one(user, id);
    }

    private void notifyPackageSelected(User user, Memorial memorial, Package selected, UpgradeQuote quote, UUID paymentId) {
        Map<String, String> values = Map.of("name", memorial.fullName(), "package", selected.name(),
                "amount", Integer.toString(quote.amountDueKes()));
        notifier.send(user.id(), user.email(), "DLP-NOT047", "package-selected:" + paymentId, values);
    }

    private void notifyArchiveRequest(User user, Memorial memorial, Package selected, UUID paymentId) {
        if ("ARCHIVE".equals(selected.kind())) {
            notifier.send(user.id(), user.email(), "DLP-NOT039", "archive-request:" + paymentId,
                    Map.of("name", memorial.fullName()));
        }
    }

    private void check(Memorial m, Package p) {
        if ("ARCHIVE".equals(p.kind())) {
            if (!"PUBLISHED".equals(m.state()) && !"EXPIRED".equals(m.state())) {
                throw ApiException.conflict("Only published or expired memorials can be archived");
            }
            return;
        }
        int tier = db.sql("select tier from templates where id=?").param(m.templateId()).query(Integer.class).single();
        if (tier > p.templateTier()) {
            throw ApiException.conflict("Your template needs a higher package");
        }
        if (!new Limits(p.maxPhotos(), p.maxVideos(), p.storageMb()).covers(media.usage(m.id()))) {
            throw ApiException.conflict("Your photos or videos exceed this package");
        }
    }

    private UpgradeQuote quote(Memorial m, Package next) {
        String currentIdColumn = "ARCHIVE".equals(next.kind()) ? "archive_package_id" : "package_id";
        String expiryColumn = "ARCHIVE".equals(next.kind()) ? "archive_ends_at" : "access_ends_at";
        CurrentPackage current = db.sql("""
                select p.id,p.kind,p.price_kes,
                  case when p.kind='ARCHIVE' then p.archive_days else p.access_days end as period_days,
                  m.%s as expires_at,
                  coalesce((select x.list_price_kes from payments x
                    where x.memorial_id=m.id and x.package_id=p.id and x.status='SUCCEEDED'
                    order by x.created_at desc limit 1),p.price_kes) as paid_price_kes
                from memorials m join packages p on p.id=m.%s where m.id=?""".formatted(expiryColumn, currentIdColumn))
                .param(m.id()).query(CurrentPackage.class).optional().orElse(null);
        int credit = 0;
        if (current != null && current.id() != null
                && !current.id().equals(next.id()) && current.kind().equals(next.kind())
                && current.expiresAt() != null && current.expiresAt().isAfter(OffsetDateTime.now())
                && current.periodDays() > 0 && current.paidPriceKes() > 0) {
            if (next.priceKes() > current.priceKes()) {
                long remaining = Duration.between(OffsetDateTime.now(), current.expiresAt()).toMillis();
                long fullTerm = Duration.ofDays(current.periodDays()).toMillis();
                credit = BigDecimal.valueOf(current.paidPriceKes()).multiply(BigDecimal.valueOf(remaining))
                        .divide(BigDecimal.valueOf(fullTerm), 0, RoundingMode.DOWN)
                        .min(BigDecimal.valueOf(current.paidPriceKes())).intValueExact();
            }
        }
        return new UpgradeQuote(next.id(), next.priceKes(), credit,
                Math.max(0, next.priceKes() - credit), credit > 0 ? current.id() : null);
    }

    @GetMapping("/api/payments")
    List<Payment> history(User user) {
        return db.sql(PAYMENT + "where user_id=? order by created_at desc").param(user.id()).query(Payment.class).list();
    }

    @PostMapping("/api/payments/{id}/verify")
    Payment refresh(User user, @PathVariable UUID id) {
        one(user, id);
        payments.verify(id, null);
        return one(user, id);
    }

    private Payment one(User user, UUID id) {
        return db.sql(PAYMENT + "where id=? and user_id=?").params(id, user.id()).query(Payment.class).optional()
                .orElseThrow(() -> ApiException.notFound("Payment not found"));
    }

    /** M-Pesa callbacks are unsigned, so this only prompts a check with M-Pesa itself. */
    @PostMapping("/callbacks/mpesa/{token}")
    Map<String, Object> callback(@PathVariable String token, @RequestBody Map<String, Object> body) {
        if (!Secrets.same(secrets.sign("mpesa-callback"), token)) {
            throw ApiException.notFound("Not found");
        }
        if (body.get("Body") instanceof Map<?, ?> b && b.get("stkCallback") instanceof Map<?, ?> cb) {
            String receipt = null;
            if (cb.get("CallbackMetadata") instanceof Map<?, ?> meta && meta.get("Item") instanceof List<?> items) {
                for (Object o : items) {
                    if (o instanceof Map<?, ?> item && "MpesaReceiptNumber".equals(item.get("Name"))
                            && item.get("Value") != null) {
                        receipt = item.get("Value").toString();
                    }
                }
            }
            var id = db.sql("select id from payments where provider_ref=?").param(String.valueOf(cb.get("CheckoutRequestID")))
                    .query(UUID.class).optional();
            if (id.isPresent()) {
                payments.verify(id.get(), receipt);
            }
        }
        return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
    }

    @PostMapping({"/callbacks/mpesa/custom/{token}", "/callbacks/mpesa/custom-stk/{token}"})
    Map<String, Object> customCallback(@PathVariable String token, @RequestBody Map<String, Object> body) {
        if (!Secrets.same(secrets.sign("mpesa-custom-callback"), token)) {
            throw ApiException.notFound("Not found");
        }
        String reference = first(body, "CheckoutRequestID", "checkoutRequestId", "requesterReferenceId",
                "requester_reference_id", "MerchantRequestID");
        if (reference == null) {
            return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
        }
        var id = db.sql("select id from payments where provider_ref=?").param(reference).query(UUID.class).optional();
        if (id.isEmpty()) {
            return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
        }
        Object code = firstValue(body, "ResultCode", "resultCode", "statusCode");
        if (code == null) {
            // No outcome stated: never treat that as money received. The payment stays pending.
            return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
        }
        boolean success = "0".equals(code.toString()) || "000000".equals(code.toString())
                || "SUCCESS".equalsIgnoreCase(code.toString());
        String receipt = first(body, "MpesaReceiptNumber", "mpesaReceiptNumber", "TransID");
        payments.settle(id.get(), success, receipt);
        return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
    }

    private static String first(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            Object value = firstValue(body, key);
            if (value != null) {
                return value.toString();
            }
        }
        return null;
    }

    private static Object firstValue(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            if (body.containsKey(key) && body.get(key) != null) {
                return body.get(key);
            }
        }
        return null;
    }
}
