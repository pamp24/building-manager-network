package com.buildingmanager.subscription;

import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

public final class SubscriptionDtos {
    private SubscriptionDtos() {}
    public record Create(@NotNull Integer customerId,@NotBlank String planId,@Pattern(regexp="MONTHLY|ANNUAL") @NotNull String cycle,
        @Min(1) @Max(100000) int buildings,@Min(1) @Max(100000) int apartments,@NotNull LocalDate startDate,
        @PositiveOrZero @Max(10000000000L) Long customGrossCents,@Size(max=500) String notes,@NotNull UUID requestKey) {}
    public record Receipt(@Positive long amountCents,@NotNull LocalDate paidOn,
        @NotNull @Pattern(regexp="BANK") String method,@NotBlank @Size(max=120) String reference,@NotNull UUID requestKey) {}
    public record SubscriptionRow(Long id,Integer customerId,String customer,String email,String planId,String cycle,
        int buildings,int apartments,LocalDate startDate,LocalDate endDate,long grossCents,long paidCents,long balanceCents,
        String status,String currency,String notes) {}
    public record ReceiptRow(Long id,Long subscriptionId,String customer,String email,String planId,long amountCents,
        LocalDate paidOn,String method,String reference,Instant recordedAt) {}
    public record Month(String month,long collectedCents,long newSubscriptions) {}
    public record Plan(String planId,long active,long paying,long monthlyEquivalentCents) {}
    public record Overview(LocalDate asOf,int year,String currency,long totalSubscriptions,long activeSubscriptions,long paidSubscriptions,
        long freeSubscriptions,long pendingSubscriptions,long scheduledSubscriptions,long expiredSubscriptions,long cancelledSubscriptions,
        long expiringSoon,long monthlyEquivalentCents,long collectedThisMonthCents,long collectedYearCents,List<Month> months,List<Plan> plans) {}
}
