package com.buildingmanager.subscription;

import jakarta.validation.constraints.*;
import java.time.*;
import java.util.UUID;

public final class MemberSubscriptionDtos {
    private MemberSubscriptionDtos() {}
    public record Order(@NotBlank String planId,@NotNull @Pattern(regexp="MONTHLY|ANNUAL") String cycle,
        @Min(1) @Max(100000) int buildings,@Min(1) @Max(100000) int apartments,@NotNull UUID requestKey) {}
    public record Period(Long id,String planId,String cycle,int buildings,int apartments,LocalDate startDate,LocalDate endDate,
        long grossCents,long paidCents,long balanceCents,String status,String currency,boolean cancellable) {}
    public record Summary(LocalDate asOf,String audience,boolean onlineAvailable,Period current,Period upcoming,boolean automaticRenewal) {}
    public record Receipt(Long id,Long subscriptionId,String planId,long amountCents,LocalDate paidOn,String method,String reference) {}
}
