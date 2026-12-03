package com.buildingmanager.notificationPreference;
import com.buildingmanager.user.User;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class NotificationPreferenceDefaultsTest {
 @Test void builderKeepsDefaults(){var p=NotificationPreference.builder().build();assertTrue(p.getAppForStatementIssued());assertTrue(p.getEmailForStatementIssued());assertFalse(p.getEmailForNewPoll());assertFalse(p.getSmsForStatementIssued());}
 @Test void oldNullRowsGetDefaultsWithoutOverwritingOptOut(){var repo=mock(NotificationPreferenceRepository.class);var service=new NotificationPreferenceService(repo);var user=new User();user.setId(10);var p=NotificationPreference.builder().user(user).appForStatementIssued(null).appForNewPoll(false).build();when(repo.findByUser_Id(10)).thenReturn(Optional.of(p));var dto=service.getPreferencesForUser(10);assertTrue(dto.getAppForStatementIssued());assertFalse(dto.getAppForNewPoll());}
 @Test void absentPreferencesHaveWorkingStatementDefaults(){var repo=mock(NotificationPreferenceRepository.class);var service=new NotificationPreferenceService(repo);assertTrue(service.getPreferencesForUser(10).getAppForStatementIssued());}
}
