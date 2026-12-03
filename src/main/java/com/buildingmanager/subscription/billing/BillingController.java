package com.buildingmanager.subscription.billing;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.http.*;
import java.util.UUID;
@RestController @RequestMapping("/billing/me") @RequiredArgsConstructor
@PreAuthorize("hasAnyRole('BuildingManager','PropertyManager')")
public class BillingController {
 private final RecurringBillingService service;
 @GetMapping public ResponseEntity<BillingDtos.Wallet> wallet(Authentication auth){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.wallet(auth));}
 @PostMapping("/checkout") public BillingDtos.CheckoutResult checkout(@Valid @RequestBody BillingDtos.Checkout request,Authentication auth){return service.checkout(request,auth);}
 @PostMapping("/agreements/{id}/cancel") public BillingDtos.Method cancel(@PathVariable UUID id,Authentication auth){return service.cancel(id,auth);}
 @DeleteMapping("/methods/{id}") public BillingDtos.Method remove(@PathVariable UUID id,Authentication auth){return service.removeSaved(id,auth);}
}
