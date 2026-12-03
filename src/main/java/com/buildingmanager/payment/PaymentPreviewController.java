package com.buildingmanager.payment;

import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/payments") @RequiredArgsConstructor
public class PaymentPreviewController {
    private final PaymentPreviewService service;
    @GetMapping("/preview")
    public ResponseEntity<PaymentPreviewService.Preview> preview(@RequestParam Integer statementId,@RequestParam(required=false) Integer apartmentId,Authentication authentication){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(statementId,apartmentId,authentication));
    }
}
