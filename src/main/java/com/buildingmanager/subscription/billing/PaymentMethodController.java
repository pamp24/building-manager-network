package com.buildingmanager.subscription.billing;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import org.springframework.http.*;
import java.util.UUID;
@RestController @RequestMapping("/payment-methods/me") @RequiredArgsConstructor
public class PaymentMethodController {
 private final PaymentMethodService service;
 @GetMapping public ResponseEntity<PaymentMethodDtos.Wallet> wallet(Authentication auth){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.wallet(auth));}
 @PostMapping("/setup") public PaymentMethodDtos.SetupResult setup(@Valid @RequestBody PaymentMethodDtos.Setup request,Authentication auth){return service.setup(request,auth);}
 @PostMapping("/{id}/confirm-paypal") public PaymentMethodDtos.Method confirm(@PathVariable UUID id,Authentication auth){return service.confirmPaypal(id,auth);}
 @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void remove(@PathVariable UUID id,Authentication auth){service.remove(id,auth);}
}
