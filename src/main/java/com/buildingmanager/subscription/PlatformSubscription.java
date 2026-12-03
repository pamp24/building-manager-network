package com.buildingmanager.subscription;

import com.buildingmanager.user.User;
import jakarta.persistence.*;
import lombok.*;
import java.time.*;

@Entity @Table(name="platform_subscription", indexes={@Index(name="idx_subscription_period",columnList="start_date,end_date")})
@Getter @Setter @NoArgsConstructor
public class PlatformSubscription {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="customer_id",nullable=false) private User customer;
    @Column(nullable=false,length=40) private String planId;
    @Column(nullable=false,length=10) private String cycle;
    @Column(nullable=false,columnDefinition="boolean not null default false") private boolean customized;
    private int buildings;
    private int apartments;
    @Column(name="start_date",nullable=false) private LocalDate startDate;
    @Column(name="end_date",nullable=false) private LocalDate endDate;
    private long grossCents;
    private long paidCents;
    private Long netCents;
    private Long vatCents;
    @Column(nullable=false,length=10) private String currency="EUR";
    private boolean cancelled;
    private Instant cancelledAt;
    private Integer cancelledBy;
    @Column(length=500) private String notes;
    @Column(nullable=false) private Instant createdAt;
    @Column(nullable=false) private Integer createdBy;
    @Column(nullable=false,unique=true) private String requestKey;
}
