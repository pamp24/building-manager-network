package com.buildingmanager.subscription;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.dao.DataIntegrityViolationException;
import java.time.*;
import java.util.Map;
import static com.buildingmanager.subscription.SubscriptionDtos.*;

@RestController @RequestMapping("/admin/finance") @RequiredArgsConstructor
@PreAuthorize("hasRole('Admin')")
public class AdminFinanceController {
    private final AdminFinanceService service;
    @GetMapping("/overview")
    public Overview overview(@RequestParam(required=false) Integer year,Authentication auth) {
        return service.overview(year==null?LocalDate.now(ZoneId.of("Europe/Athens")).getYear():year,auth);
    }
    @GetMapping("/subscriptions")
    public Page<SubscriptionRow> list(@RequestParam(required=false) String search,@RequestParam(required=false) String status,
        @RequestParam(required=false) String plan,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size,Authentication auth) {
        return service.list(search,status,plan,page,size,auth);
    }
    @PostMapping("/subscriptions") @ResponseStatus(HttpStatus.CREATED)
    public SubscriptionRow create(@Valid @RequestBody Create request,Authentication auth) {return service.create(request,auth);}
    @PostMapping("/subscriptions/{id}/receipts") @ResponseStatus(HttpStatus.CREATED)
    public ReceiptRow receive(@PathVariable Long id,@Valid @RequestBody Receipt request,Authentication auth) {throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT,"Subscription payments are confirmed automatically by the payment provider.");}
    @PostMapping("/subscriptions/{id}/cancel")
    public SubscriptionRow cancel(@PathVariable Long id,Authentication auth) {return service.cancel(id,auth);}
    @GetMapping("/receipts")
    public Page<ReceiptRow> receipts(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size,Authentication auth) {return service.receipts(page,size,auth);}
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String,String>> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error","This payment reference or request has already been recorded."));
    }
}
