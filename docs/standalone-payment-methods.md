# Standalone saved payment methods

Profile payment methods are independent from subscription billing. GET/POST/DELETE /api/v1/payment-methods/me endpoints are scoped to the authenticated user, including owners/residents. Saving a method never creates a PlatformSubscription, receipt, agreement or recurring job. Subscription enrollment/cancellation UI is now on /subscription.

Viva card setup uses a zero-value isCardVerification order and a method:<UUID> correlation. The server re-fetches the transaction from Viva and requires a successful zero amount, matching order, EUR currency and ownership before marking a method READY. allowRecurring permits later use of the verification reference; no automatic schedule is created or authorized by this module. Future actual charges still require their own explicit user authorization.

The current Smart Checkout integration displays PAN/expiry/CVV on Viva's hosted page. The profile shows the required card fields as disabled secure placeholders. They are not fake working local inputs. Inline entry remains unavailable until a supported Native Checkout integration and credentials are enabled. No PAN or CVV is posted to or stored by our backend. The profile cardholder name/nickname are optional display metadata, not proof of ownership.

PayPal uses separate v3 Vault setup tokens and payment tokens. Enable subscription-billing.paypal-vault-enabled only after Vault permissions are enabled on the merchant REST app. PayPal approval returns walletReturn=<local method UUID>; the backend verifies the stored setup token is APPROVED before exchanging it for a vault token. Browser query parameters never select arbitrary provider token IDs. This flow does not create a PayPal subscription or charge a payment. Deletion revokes the PayPal vault token before marking the local method removed.

Required configuration: existing Viva credentials/payment source/webhook plus PayPal REST client credentials and Vault permission. Providers remain disabled by default. No compilation/build/test generators were run for this change at the user's request. Source changes were applied with baseline hashes and backups. Provider sandbox approval, native inline card setup and actual credentials remain deployment requirements.

References:
https://developer.viva.com/tutorials/payments/card-verification/
https://developer.paypal.com/api/payment-tokens/v3/setup-tokens-create
https://developer.paypal.com/api/payment-tokens/v3/payment-tokens-create
