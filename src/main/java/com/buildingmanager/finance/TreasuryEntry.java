package com.buildingmanager.finance;

import com.buildingmanager.building.Building;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "treasury_entry", uniqueConstraints = {
    @UniqueConstraint(name = "uq_treasury_request", columnNames = {"building_id", "request_key"}),
    @UniqueConstraint(name = "uq_treasury_reversal", columnNames = {"reversal_of_id"})
}, indexes = @Index(name = "idx_treasury_building_date", columnList = "building_id,occurred_on"))
@Getter @Setter @NoArgsConstructor
public class TreasuryEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "building_id", nullable = false) private Building building;
    private UUID operationKey;
    private Integer expenseItemId;
    private Integer expenseStatementId;
    private UUID receiptId;
    @Column(length=255) private String receiptName;
    @Column(name = "request_key", nullable = false) private UUID requestKey;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16)
    private TreasuryModels.Kind kind;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 8)
    private TreasuryModels.Account account;
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal amount;
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal bankDelta;
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal cashDelta;
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal incomeDelta;
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal expenseDelta;
    @Column(length = 40, nullable = false) private String category;
    @Column(length = 500, nullable = false) private String description;
    @Column(length = 120) private String reference;
    @Column(name = "occurred_on", nullable = false) private LocalDate occurredOn;
    @Column(nullable = false, updatable = false) private LocalDateTime createdAt;
    @Column(nullable = false, updatable = false) private Integer createdBy;
    @Column(length = 160, nullable = false, updatable = false) private String createdByName;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id") private com.buildingmanager.payment.Payment payment;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "allocation_id") private com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation allocation;
    @OneToOne(fetch = FetchType.LAZY) @JoinColumn(name = "reversal_of_id") private TreasuryEntry reversalOf;
    @OneToOne(mappedBy = "reversalOf", fetch = FetchType.LAZY) private TreasuryEntry reversal;
}
