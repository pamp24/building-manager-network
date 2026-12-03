package com.buildingmanager.subscription;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.Map;

@RestController @RequestMapping("/subscriptions/me") @RequiredArgsConstructor
@PreAuthorize("hasAnyRole('BuildingManager','PropertyManager')")
public class MemberSubscriptionController {
    private final AdminFinanceService service;
    @GetMapping
    public ResponseEntity<MemberSubscriptionDtos.Summary> summary(Authentication auth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.mySubscription(auth));
    }
    @GetMapping("/periods")
    public Page<MemberSubscriptionDtos.Period> periods(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size,Authentication auth) {return service.myPeriods(page,size,auth);}
    @GetMapping("/receipts")
    public Page<MemberSubscriptionDtos.Receipt> receipts(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="15") int size,Authentication auth) {return service.myReceipts(page,size,auth);}
    @PostMapping("/orders") @ResponseStatus(HttpStatus.CREATED)
    public MemberSubscriptionDtos.Period order(@Valid @RequestBody MemberSubscriptionDtos.Order request,Authentication auth) {return service.order(request,auth);}
    @PostMapping("/orders/{id}/cancel")
    public MemberSubscriptionDtos.Period cancel(@PathVariable Long id,Authentication auth) {return service.cancelMyRequest(id,auth);}
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String,String>> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error","This request was already used with different details."));
    }
}
