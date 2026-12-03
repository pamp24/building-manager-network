package com.buildingmanager.subscription;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import java.time.*;
@RestController @RequestMapping("/admin/finance/analytics") @RequiredArgsConstructor @PreAuthorize("hasRole('Admin')")
public class SubscriptionAnalyticsController {
 private final SubscriptionAnalyticsService service;
 @GetMapping public SubscriptionAnalyticsService.Report report(@RequestParam(required=false) Integer year,Authentication auth){return service.report(year==null?LocalDate.now(ZoneId.of("Europe/Athens")).getYear():year,auth);}
}
