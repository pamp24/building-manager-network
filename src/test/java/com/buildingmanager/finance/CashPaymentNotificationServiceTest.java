package com.buildingmanager.finance;
import com.buildingmanager.apartment.Apartment;
import com.buildingmanager.building.Building;
import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation;
import com.buildingmanager.commonExpenseStatement.CommonExpenseStatement;
import com.buildingmanager.notification.NotificationService;
import com.buildingmanager.payment.Payment;
import com.buildingmanager.user.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class CashPaymentNotificationServiceTest {
 User user(int id){var u=new User();u.setId(id);u.setFirstName("User");u.setLastName("Test");return u;}
 CommonExpenseAllocation debt(Apartment apartment, User user, String due, String paid){var a=new CommonExpenseAllocation();a.setApartment(apartment);a.setUser(user);a.setAmount(new BigDecimal(due));a.setPaidAmount(new BigDecimal(paid));return a;}
 Payment payment(Apartment apartment){var b=new Building();b.setId(7);var statement=new CommonExpenseStatement();statement.setId(9);statement.setBuilding(b);statement.setCode("NOV-26");var p=new Payment();p.setId(100);p.setApartment(apartment);p.setStatement(statement);p.setPaymentDate(LocalDateTime.of(2026,11,28,12,0));p.setReferenceNumber("RECEIPT-1");return p;}
 @Test void splitAllocationsProduceOneReceiptWithDetails() throws Exception {
  var notifications=mock(NotificationService.class);var mapper=new ObjectMapper();var service=new CashPaymentNotificationService(notifications,mapper);
  var receiver=user(10);var actor=user(20);var apartment=new Apartment();apartment.setId(11);apartment.setNumber("A1");
  var a=debt(apartment,receiver,"9.50","9.50");var b=debt(apartment,receiver,"7.50","7.50");
  service.confirm(payment(apartment),actor,Map.of(a,new BigDecimal("9.50"),b,new BigDecimal("7.50")),List.of(a,b));
  var payload=org.mockito.ArgumentCaptor.forClass(String.class);verify(notifications).create(eq(receiver),eq("CASH_PAYMENT_RECORDED"),anyString(),payload.capture());verifyNoMoreInteractions(notifications);
  var json=mapper.readTree(payload.getValue());assertEquals(0,new BigDecimal("17.00").compareTo(json.get("amount").decimalValue()));assertEquals(0,json.get("remaining").decimalValue().signum());assertEquals(100,json.get("paymentId").asInt());assertEquals("2026-11-28",json.get("paymentDate").asText());assertEquals("CASH",json.get("paymentMethod").asText());assertEquals("RECEIPT-1",json.get("reference").asText());assertEquals(actor.getFullName(),json.get("recordedBy").asText());
 }
 @Test void receiptGoesToAssignedDebtorAndIncludesPartialBalance() throws Exception {
  var notifications=mock(NotificationService.class);var mapper=new ObjectMapper();var service=new CashPaymentNotificationService(notifications,mapper);
  var owner=user(10);var resident=user(11);var apartment=new Apartment();apartment.setId(11);apartment.setOwner(owner);apartment.setResident(resident);
  var a=debt(apartment,owner,"50.00","17.00");service.confirm(payment(apartment),user(20),Map.of(a,new BigDecimal("17.00")),List.of(a));
  var payload=org.mockito.ArgumentCaptor.forClass(String.class);verify(notifications).create(eq(owner),anyString(),anyString(),payload.capture());verifyNoMoreInteractions(notifications);assertEquals(0,new BigDecimal("33.00").compareTo(mapper.readTree(payload.getValue()).get("remaining").decimalValue()));
 }
 @Test void fallbackUsesResidentOnlyWhenNoAssignedDebtor(){
  var notifications=mock(NotificationService.class);var service=new CashPaymentNotificationService(notifications,new ObjectMapper());var resident=user(11);var apartment=new Apartment();apartment.setId(11);apartment.setOwner(user(10));apartment.setResident(resident);
  var a=debt(apartment,null,"17.00","17.00");service.confirm(payment(apartment),user(20),Map.of(a,new BigDecimal("17.00")),List.of(a));verify(notifications).create(eq(resident),anyString(),anyString(),anyString());verifyNoMoreInteractions(notifications);
 }
}
