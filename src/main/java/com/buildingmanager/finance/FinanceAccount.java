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
@Table(name = "finance_account")
@Getter @Setter @NoArgsConstructor
public class FinanceAccount {
    @Id private Integer buildingId;
    @MapsId @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "building_id") private Building building;
    @Version private Long version;
    private LocalDate openingDate;
    private LocalDateTime initializedAt;
    private UUID initializationKey;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal reserveTarget = BigDecimal.ZERO;
    @Column(length = 120) private String bankName;
    @Column(length = 160) private String beneficiary;
    @Column(length = 34) private String iban;
    private LocalDateTime updatedAt;
    private Integer updatedBy;
}
