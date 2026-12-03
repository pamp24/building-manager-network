package com.buildingmanager.finance;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class TreasuryModels {
    private TreasuryModels() {}
    public enum Kind { OPENING, INCOME, EXPENSE, TRANSFER, REVERSAL }
    public enum Account { BANK, CASH }

    public record BuildingOption(Integer id, String name, String buildingCode) {}

    public record SetupRequest(
        @NotNull UUID requestKey,
        @NotNull LocalDate openingDate,
        @NotNull @DecimalMin("0.00") @Digits(integer=10, fraction=2) BigDecimal bankBalance,
        @NotNull @DecimalMin("0.00") @Digits(integer=10, fraction=2) BigDecimal cashBalance,
        @Size(max=120) String bankName, @Size(max=160) String beneficiary, @Size(max=34) String iban
    ) {}

    public record SettingsRequest(
        @NotNull @Min(0) Long version,
        @Size(max=120) String bankName, @Size(max=160) String beneficiary, @Size(max=34) String iban
    ) {}

    public record EntryRequest(
        @NotNull UUID requestKey, @NotNull Kind kind, @NotNull Account account,
        @NotNull @DecimalMin("0.01") @Digits(integer=10, fraction=2) BigDecimal amount,
        @NotNull LocalDate occurredOn,
        @NotBlank @Size(max=40) String category,
        @NotBlank @Size(max=500) String description, @Size(max=120) String reference
    ) {}

    public record DebtView(Integer id, String apartment, String bill, BigDecimal amountDue,
        BigDecimal amountPaid, BigDecimal remaining) {}

    public record ReceiptRequest(@NotNull UUID requestKey, @NotNull Integer debtId,
        @NotNull Account account, @NotNull @DecimalMin("0.01") @Digits(integer=10, fraction=2) BigDecimal amount,
        @NotNull LocalDate occurredOn, @Size(max=120) String reference) {}

    public record UnrecordedCash(Integer id, String apartment, String bill, BigDecimal amount, LocalDateTime paymentDate) {}

    public record ReversalRequest(@NotBlank @Size(max=500) String reason) {}

    public record AllocationPart(Integer debtId, String category, String description, BigDecimal amount) {}

    public record EntryView(
        Long id, Kind kind, Account account, BigDecimal amount,
        BigDecimal bankDelta, BigDecimal cashDelta, String category,
        String description, String reference, LocalDate occurredOn,
        LocalDateTime createdAt, String createdByName, Long reversalOfId, boolean reversed, Integer debtId, Integer paymentId, List<AllocationPart> allocations, UUID receiptId, String receiptName, Integer expenseStatementId
    ) {}

    public record Snapshot(
        Integer buildingId, String buildingName, String buildingCode,
        boolean canManage, boolean initialized, Long version,
        LocalDate openingDate,
        String bankName, String beneficiary, String iban,
        BigDecimal bankBalance, BigDecimal cashBalance, BigDecimal totalBalance,
        BigDecimal monthIncome, BigDecimal monthExpenses,
        LocalDateTime lastRecordedAt,
        List<EntryView> transactions, int page, int totalPages, long totalElements
    ) {}
}
