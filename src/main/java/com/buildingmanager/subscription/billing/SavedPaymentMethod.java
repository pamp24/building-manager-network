package com.buildingmanager.subscription.billing;
import com.buildingmanager.user.User;
import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="user_saved_payment_method") @Getter @Setter @NoArgsConstructor
public class SavedPaymentMethod {
 @Id private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) private User customer;
 @Column(nullable=false) private String provider;
 @Column(nullable=false) private String state="PREPARING";
 @Column(unique=true) private String setupId;
 @Column(unique=true) private String tokenId;
 private String label;
 private String holderName;
 private String last4;
 private String brand;
 private Integer expiryMonth;
 private Integer expiryYear;
 private String paypalEmail;
 @Column(length=2048) private String approvalUrl;
 @Column(nullable=false) private Instant consentAt;
 private Instant verifiedAt;
 private Instant removedAt;
}
