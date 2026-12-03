# Subscription billing: Viva cards and PayPal

Both integrations are disabled by default. No credentials were provisioned and no real payments were made during implementation. Use the example additional configuration with private environment variables. Restart the actual backend after source installation. Test both provider sandbox flows before enabling a live merchant account.

## Account setup

Viva: Smart Checkout credentials, Merchant ID/API key for recurring charges, a card/recurring-enabled payment source, recurring API permission, and webhook verification key. Configure that source to return to FRONTEND/user/user-profile?payments=1 on success/failure. Source configuration controls allowed methods: this integration is for cards; PayPal uses its separate connector. Configure GET/POST BACKEND/api/v1/billing/webhooks/viva. Incoming notifications are never trusted for amounts or ownership: the backend retrieves the transaction with merchant credentials and verifies status, type, order/correlation, currency and exact agreed amount.

PayPal: Business REST application credentials and webhook ID. Configure POST BACKEND/api/v1/billing/webhooks/paypal for PAYMENT.SALE.COMPLETED, BILLING.SUBSCRIPTION.CANCELLED, EXPIRED, SUSPENDED and PAYMENT.FAILED. The server verifies webhook signatures through the PayPal API and matches the stored agreement/custom ID. Subscription approval alone never marks a period paid. PayPal handles recurring charging; our scheduler never charges PayPal a second time.

## Data and behavior

The profile retains the Card/PayPal/add-method tab layout. Full PAN, CVV and PayPal passwords are entered only on provider pages. Application storage contains provider agreement/transaction references and masked display metadata. Optional save-for-future preference is distinct from mandatory recurring-payment consent; the required subscription authorization reference remains for that contract even when optional general reuse is not selected. Saved methods in this module concern subscription authorizations; this does not introduce general-purpose PayPal Vault payments for common charges or other purchases.

Checkout binds an authenticated manager to an existing owned paid-plan period and its server-calculated price. Active paid periods can be enrolled without charging again: Viva uses zero-value card verification; PayPal starts its schedule at the paid period end. Initial unpaid periods charge their exact outstanding full amount. Legacy partial payments require reconciliation by support before enrollment. Free plans require no payment provider.

Each successful verified payment records one immutable VIVA/PAYPAL receipt and activates the period. Annual selections continue annually; monthly selections continue monthly. Renewal snapshots retain the authorized amount and do not silently adopt pricing changes. Month-end renewals use the original anchor date.

The Viva scheduler commits a durable SENDING attempt before making a financial call. One attempt per agreement/period prevents double charging. Ambiguous failures enter REQUIRES_REVIEW and are not automatically recharged. Provider notifications can settle a known attempt afterwards. Support must reconcile any outcome lacking a usable provider transaction ID; automatic blind retries are intentionally absent. PayPal controls its own failed-payment retry policy (three failures before suspension).

Cancellation stops automatic renewal; it does not cancel the already-paid period or refund prior receipts. PayPal remains CANCELLING until remote cancellation succeeds; the scheduler retries that cancellation. Removing display metadata requires cancellation first. Manual subscription receipt POSTs are retired; bank/cash settlement of building common charges is unchanged. A manager with an open automatic agreement must cancel/manage it before creating another manual billing period.

## Validation and operational limits

50 existing/new backend tests passed against temporary H2 and fake provider adapters before the user requested stopping compiler-generated checks. The new JPA cases cover ownership, consent, duplicate events/requests, exact amount/currency/order verification, initial/zero-value payments, renewal, original month-end anchors, cancellation, ambiguous outcomes and PayPal signature/cancellation behavior. Angular compilation passed before output cleanup; out-tsc was removed and ignored at the user's request. No provider sandbox account or live end-to-end tests were available.

Live rollout still requires provider sandbox confirmation of actual payloads and return URLs, webhook delivery monitoring, reconciliation of missed/out-of-order events, provider-side refund/chargeback operations, and production failure-notification policy. This module does not initiate refunds or implement chargeback/reversal accounting. Never enable real recurring charges solely on the basis of mocked tests.

## References

- https://developer.viva.com/tutorials/payments/create-a-recurring-payment/
- https://developer.viva.com/tutorials/payments/card-verification/
- https://developer.viva.com/tutorials/payments/verify-a-payment/
- https://developer.paypal.com/docs/subscriptions/reference/webhooks/
- https://developer.paypal.com/api/webhooks/v1/verify-webhook-signature-post
