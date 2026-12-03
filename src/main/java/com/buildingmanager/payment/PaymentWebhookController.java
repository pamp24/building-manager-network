package com.buildingmanager.payment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/payments/webhook")
@RequiredArgsConstructor
@Slf4j
public class PaymentWebhookController {

    private final StripePaymentService stripePaymentService;
    private final com.buildingmanager.subscription.billing.BillingWebhookController billingWebhooks;

    @PostMapping("/stripe")
    public ResponseEntity<String> handleStripeWebhook(
            @RequestBody String payload,
            @RequestHeader("Stripe-Signature") String sigHeader
    ) {
        log.debug("Received Stripe webhook");
        stripePaymentService.handleWebhook(payload, sigHeader);
        return ResponseEntity.ok("OK");
    }

    /** Compatibility URL: identical validation and dispatch to the canonical billing webhook. */
    @GetMapping("/viva")
    public java.util.Map<String,String> verifyVivaWebhook() { return billingWebhooks.verify(); }

    @PostMapping("/viva")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void handleVivaWebhook(@RequestBody com.fasterxml.jackson.databind.JsonNode event) {
        billingWebhooks.viva(event);
    }
    @PostMapping("/paypal")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void handlePaypalWebhook(@RequestBody com.fasterxml.jackson.databind.JsonNode event, @RequestHeader java.util.Map<String,String> headers) {
        billingWebhooks.paypal(event, headers);
    }
}
