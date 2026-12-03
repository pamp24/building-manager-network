package com.buildingmanager.expenseReceipt;

import com.buildingmanager.building.Building;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity @Getter @Setter @NoArgsConstructor
@Table(name="expense_receipt")
public class ExpenseReceipt {
    @Id private UUID id;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="building_id") private Building building;
    @Column(nullable=false,length=255) private String originalName;
    @Column(nullable=false,length=60) private String contentType;
    @com.fasterxml.jackson.annotation.JsonIgnore @Column(nullable=false,length=60) private String diskName;
    @Column(nullable=false) private long size;
    @Column(nullable=false) private Integer uploadedBy;
    @Column(nullable=false) private LocalDateTime uploadedAt;
}
