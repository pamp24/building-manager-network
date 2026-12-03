package com.buildingmanager.subscription;

import jakarta.persistence.*;
import lombok.*;
import java.time.*;

@Entity @Table(name="platform_subscription_receipt",indexes={@Index(name="idx_subscription_receipt_paid",columnList="paid_on")})
@Getter @Setter @NoArgsConstructor
public class SubscriptionReceipt {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(nullable=false) private PlatformSubscription subscription;
    private long amountCents;
    @Column(name="paid_on",nullable=false) private LocalDate paidOn;
    @Column(nullable=false,length=30) private String method;
    @Column(nullable=false,unique=true,length=120) private String reference;
    @Column(nullable=false,unique=true) private String requestKey;
    @Column(nullable=false) private Instant recordedAt;
    @Column(nullable=false) private Integer recordedBy;
}
