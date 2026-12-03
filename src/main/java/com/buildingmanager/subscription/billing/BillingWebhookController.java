package com.buildingmanager.subscription.billing;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
@RestController @RequestMapping("/billing/webhooks") @RequiredArgsConstructor
public class BillingWebhookController {
 private final RecurringBillingService service;
 private final BillingProperties config;
 private final PaymentMethodService methods;
 @GetMapping("/viva") public Map<String,String> verify(){if(!config.vivaReady()||config.getVivaWebhookKey().isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);return Map.of("Key",config.getVivaWebhookKey());}
 @PostMapping("/viva") @ResponseStatus(HttpStatus.NO_CONTENT)
 public void viva(@RequestBody JsonNode event){String id=event.path("EventData").path("TransactionId").asText();if(id.isBlank())id=event.path("transactionId").asText();try{UUID.fromString(id);}catch(Exception invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid payment notification.");}if(!methods.vivaNotification(id))service.vivaNotification(id);}
 @PostMapping("/paypal") @ResponseStatus(HttpStatus.NO_CONTENT)
 public void paypal(@RequestBody JsonNode event,@RequestHeader Map<String,String> headers){service.paypalNotification(event,headers);}
}
