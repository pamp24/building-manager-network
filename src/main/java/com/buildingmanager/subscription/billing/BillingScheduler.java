package com.buildingmanager.subscription.billing;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;
@Configuration @EnableScheduling @RequiredArgsConstructor
public class BillingScheduler {
 private final RecurringBillingService service;
 @Scheduled(fixedDelayString="${subscription-billing.scheduler-delay-ms:60000}") public void renew(){service.runDue();}
}
