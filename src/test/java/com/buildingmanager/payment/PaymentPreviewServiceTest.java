package com.buildingmanager.payment;

import com.buildingmanager.apartment.*;
import com.buildingmanager.building.Building;
import com.buildingmanager.commonExpenseAllocation.*;
import com.buildingmanager.commonExpenseItem.*;
import com.buildingmanager.commonExpenseStatement.*;
import com.buildingmanager.user.User;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentPreviewServiceTest {
 @Mock CommonExpenseStatementRepository statements;@Mock CommonExpenseAllocationRepository allocations;@Mock ApartmentRepository apartments;
 PaymentPreviewService service;User user;Building building;Apartment apartment;CommonExpenseStatement statement;UsernamePasswordAuthenticationToken auth;
 @BeforeEach void prepare(){service=new PaymentPreviewService(statements,allocations,apartments);user=new User();user.setId(6);building=new Building();building.setId(7);building.setName("Athena");
  apartment=new Apartment();apartment.setId(10);apartment.setBuilding(building);apartment.setOwner(user);apartment.setNumber("A1");statement=new CommonExpenseStatement();statement.setId(23);statement.setBuilding(building);statement.setStatus(StatementStatus.ISSUED);statement.setCode("NOV-26");auth=new UsernamePasswordAuthenticationToken(user,null,List.of());}
 void ready(){when(statements.findById(23)).thenReturn(Optional.of(statement));when(apartments.findById(10)).thenReturn(Optional.of(apartment));}
 CommonExpenseAllocation charge(ExpenseCategory category,String amount,String paid){var item=new CommonExpenseItem();item.setCategory(category);item.setDescriptionItem("Test charge");var a=new CommonExpenseAllocation();a.setId(1);a.setItem(item);a.setStatement(statement);a.setApartment(apartment);a.setAmount(new BigDecimal(amount));if(paid!=null)a.setPaidAmount(new BigDecimal(paid));return a;}
 @Test void previewUsesRemainingBalanceAndDoesNotWritePayment(){ready();when(allocations.findByStatementAndApartment(statement,apartment)).thenReturn(List.of(charge(ExpenseCategory.COMMON,"100.00","83.00")));
  var p=service.get(23,10,auth);assertEquals(new BigDecimal("17.00"),p.remainingAmount());assertEquals(new BigDecimal("100.00"),p.totalAmount());assertEquals(new BigDecimal("83.00"),p.paidAmount());assertTrue(p.payable());assertFalse(p.onlineAvailable());verify(allocations,never()).save(any());verify(statements,never()).save(any());}
 @Test void zeroRemainingStaysZeroAndDisablesPayment(){ready();when(allocations.findByStatementAndApartment(statement,apartment)).thenReturn(List.of(charge(ExpenseCategory.COMMON,"100.00","100.00")));var p=service.get(23,10,auth);assertEquals(0,p.remainingAmount().signum());assertFalse(p.payable());}
 @Test void ownerPaysOnlyOwnerChargesWhenApartmentHasResident(){ready();var resident=new User();resident.setId(7);apartment.setResident(resident);when(allocations.findByStatementAndApartment(statement,apartment)).thenReturn(List.of(charge(ExpenseCategory.COMMON,"50.00","10.00"),charge(ExpenseCategory.OWNERS,"20.00","5.00")));assertEquals(new BigDecimal("15.00"),service.get(23,10,auth).remainingAmount());}
 @Test void residentDoesNotSeeOwnerCharges(){ready();var resident=new User();resident.setId(7);apartment.setResident(resident);when(allocations.findByStatementAndApartment(statement,apartment)).thenReturn(List.of(charge(ExpenseCategory.COMMON,"50.00","10.00"),charge(ExpenseCategory.OWNERS,"20.00","5.00")));var residentAuth=new UsernamePasswordAuthenticationToken(resident,null,List.of());assertEquals(new BigDecimal("40.00"),service.get(23,10,residentAuth).remainingAmount());}
 @Test void unrelatedUsersCannotReadPayment(){ready();var stranger=new User();stranger.setId(99);var error=assertThrows(ResponseStatusException.class,()->service.get(23,10,new UsernamePasswordAuthenticationToken(stranger,null,List.of())));assertEquals(403,error.getStatusCode().value());verifyNoInteractions(allocations);}
 @Test void apartmentFromAnotherBuildingIsRejected(){ready();var other=new Building();other.setId(99);apartment.setBuilding(other);assertEquals(403,assertThrows(ResponseStatusException.class,()->service.get(23,10,auth)).getStatusCode().value());}
 @Test void legacyPaidFlagWithNoAmountDoesNotOfferPaymentAgain(){ready();var a=charge(ExpenseCategory.COMMON,"17.00",null);a.setIsPaid(true);when(allocations.findByStatementAndApartment(statement,apartment)).thenReturn(List.of(a));assertEquals(0,service.get(23,10,auth).remainingAmount().signum());}
 @Test void oldDashboardTaskCanResolveSingleOwnedApartment(){when(statements.findById(23)).thenReturn(Optional.of(statement));when(apartments.findByOwnerOrResident(user,user)).thenReturn(List.of(apartment));when(allocations.findByStatementAndApartment(statement,apartment)).thenReturn(List.of(charge(ExpenseCategory.COMMON,"17.00","0.00")));assertEquals(10,service.get(23,null,auth).apartmentId());}
 @Test void ambiguousApartmentIsNotGuessed(){when(statements.findById(23)).thenReturn(Optional.of(statement));var other=new Apartment();other.setId(11);other.setBuilding(building);when(apartments.findByOwnerOrResident(user,user)).thenReturn(List.of(apartment,other));assertEquals(409,assertThrows(ResponseStatusException.class,()->service.get(23,null,auth)).getStatusCode().value());}
 @Test void draftIsNotDisclosedAsPayableStatement(){statement.setStatus(StatementStatus.DRAFT);when(statements.findById(23)).thenReturn(Optional.of(statement));assertEquals(404,assertThrows(ResponseStatusException.class,()->service.get(23,10,auth)).getStatusCode().value());verifyNoInteractions(apartments,allocations);}
 @Test void unauthenticatedPreviewIsRejected(){assertEquals(401,assertThrows(ResponseStatusException.class,()->service.get(23,10,null)).getStatusCode().value());verifyNoInteractions(statements,apartments,allocations);}
}
