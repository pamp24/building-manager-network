package com.buildingmanager.notificationPreference;

import com.buildingmanager.user.User;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "user_notification_preferences")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NotificationPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Builder.Default
    private Boolean emailForStatementIssued = true;
    @Builder.Default
    private Boolean emailForNewPoll = false;
    @Builder.Default
    private Boolean emailForNewAnnouncement = false;
    @Builder.Default
    private Boolean emailForAddedToBuilding = true;

    @Builder.Default
    private Boolean appForStatementIssued = true;
    @Builder.Default
    private Boolean appForNewPoll = true;
    @Builder.Default
    private Boolean appForNewAnnouncement = true;
    @Builder.Default
    private Boolean appForAddedToBuilding = true;
    @Builder.Default
    private Boolean appForJoinRequest = true;
    @Builder.Default
    private Boolean appForMemberLeave = true;
    @Builder.Default
    private Boolean appForPaymentCompleted = false;

    @Builder.Default
    private Boolean smsForStatementIssued = false;
    @Builder.Default
    private Boolean smsForNewPoll = false;
    @Builder.Default
    private Boolean smsForNewAnnouncement = false;
    @Builder.Default
    private Boolean smsForAddedToBuilding = false;
}
