package com.buildingmanager.subscription.billing;
import com.buildingmanager.subscription.PlatformSubscription;
import jakarta.persistence.*;
import lombok.*;
import java.time.*;
import java.util.UUID;
@Entity @Table(name="subscription_billing_attempt",uniqueConstraints=@UniqueConstraint(name="uk_billing_agreement_period",columnNames={"agreement_id","period_id"}))
@Getter @Setter @NoArgsConstructor
public class BillingAttempt {
 @Id private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="agreement_id",nullable=false) private BillingAgreement agreement;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="period_id",nullable=false) private PlatformSubscription period;
 @Column(nullable=false) private String state="SENDING";
 @Column(unique=true) private String transactionId;
 private Instant createdAt;
 private Instant settledAt;
}
