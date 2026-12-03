package com.buildingmanager.subscription.billing;
import com.buildingmanager.user.User;
import com.buildingmanager.subscription.PlatformSubscription;
import jakarta.persistence.*;
import lombok.*;
import java.time.*;
import java.util.UUID;
@Entity @Table(name="subscription_billing_agreement",indexes={@Index(name="idx_billing_due",columnList="provider,state,next_charge_on")})
@Getter @Setter @NoArgsConstructor
public class BillingAgreement {
 @Id private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) private User customer;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) private PlatformSubscription firstPeriod;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) private PlatformSubscription latestPeriod;
 @Column(nullable=false) private String provider;
 @Column(nullable=false) private String state="CREATING";
 @Column(unique=true) private String externalId;
 @Column(unique=true) private String orderCode;
 @Column(length=2048) private String approvalUrl;
 @Column(nullable=false) private Instant recurringConsentAt;
 @Column(nullable=false) private String consentVersion="2026-11-28-v1";
 private boolean saveForFuture;
 private String cardLast4,cardBrand,paypalEmail;
 private Integer expiryMonth,expiryYear;
 @Column(name="next_charge_on") private LocalDate nextChargeOn;
 private LocalDate anchorDate;
 private int cyclesPaid;
 private Instant cancelledAt;
 private Instant creationAttemptedAt;
 private Instant verifiedAt;
}
