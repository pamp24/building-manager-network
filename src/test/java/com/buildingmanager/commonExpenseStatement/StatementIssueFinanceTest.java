package com.buildingmanager.commonExpenseStatement;

import com.buildingmanager.apartment.*;
import com.buildingmanager.building.*;
import com.buildingmanager.commonExpenseAllocation.*;
import com.buildingmanager.commonExpenseItem.*;
import com.buildingmanager.finance.*;
import com.buildingmanager.expenseReceipt.*;
import com.buildingmanager.notification.NotificationService;
import com.buildingmanager.notificationPreference.NotificationPreferenceService;
import com.buildingmanager.email.EmailService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StatementIssueFinanceTest {
 @Mock CommonExpenseStatementRepository statements;@Mock ApartmentRepository apartments;@Mock CommonExpenseAllocationRepository allocations;
 @Mock NotificationService notifications;@Mock BuildingRepository buildings;@Mock NotificationPreferenceService preferences;@Mock EmailService emails;
 @Mock StatementPdfService pdf;@Mock TreasuryService treasury;@Mock ExpenseReceiptService receipts;
 CommonExpenseStatementService service;Building building;
 @BeforeEach void prepare(){service=new CommonExpenseStatementService(statements,apartments,allocations,notifications,buildings,new ObjectMapper(),preferences,emails,pdf,treasury,receipts);building=new Building();building.setId(7);}
 CommonExpenseStatement request(){var s=new CommonExpenseStatement();s.setBuilding(building);s.setCode("NOV-26");s.setMonth("November");s.setIssueRequestKey(UUID.randomUUID());s.setExpenseAccount(TreasuryModels.Account.CASH);s.setDiscountPercent(BigDecimal.ZERO);s.setTaxPercent(BigDecimal.ZERO);
  var item=new CommonExpenseItem();item.setCategory(ExpenseCategory.COMMON);item.setDescriptionItem("Cleaning");item.setPrice(new BigDecimal("17.00"));s.setItems(new ArrayList<>(List.of(item)));return s;}
 void ready(){var apartment=new Apartment();apartment.setId(10);apartment.setBuilding(building);apartment.setCommonPercent(1000.0);when(apartments.findAllByBuilding_Id(7)).thenReturn(List.of(apartment));
  when(statements.save(any())).thenAnswer(i->{CommonExpenseStatement s=i.getArgument(0);s.setId(23);s.getItems().getFirst().setId(100);return s;});when(buildings.findById(7)).thenReturn(Optional.of(building));}
 @Test void issuePostsExpensesAfterItemsAreSavedAndBeforePdf(){ready();var s=request();service.createAndSend(s);
  var order=inOrder(statements,treasury,pdf);order.verify(treasury).prepareStatementIssue(s,null);order.verify(statements).save(s);order.verify(treasury).recordStatementExpenses(s,null);order.verify(pdf).regenerateAllPdfs(s);
  verify(receipts).bind(s);assertEquals(StatementStatus.ISSUED,s.getStatus());assertNotNull(s.getIssueFingerprint());}
 @Test void retryDoesNotIssueOrChargeExpensesAgain(){ready();var first=request();service.createAndSend(first);var retry=request();retry.setIssueRequestKey(first.getIssueRequestKey());when(statements.findByIssueRequestKey(first.getIssueRequestKey())).thenReturn(Optional.of(first));
  assertSame(first,service.createAndSend(retry));verify(statements,times(1)).save(any());verify(treasury,times(1)).recordStatementExpenses(any(),any());verify(pdf,times(1)).regenerateAllPdfs(any());}
 @Test void changedIssueRetryCannotChargeAnAdditionalExpense(){ready();var first=request();service.createAndSend(first);var retry=request();retry.setIssueRequestKey(first.getIssueRequestKey());retry.getItems().getFirst().setPrice(new BigDecimal("20.00"));when(statements.findByIssueRequestKey(first.getIssueRequestKey())).thenReturn(Optional.of(first));
  assertThrows(ResponseStatusException.class,()->service.createAndSend(retry));verify(treasury,times(1)).recordStatementExpenses(any(),any());}
 @Test void savingDraftAttachesReceiptButDoesNotPostExpense(){var s=request();when(statements.save(any())).thenAnswer(i->i.getArgument(0));service.saveDraft(s);verify(receipts).bind(s);verify(treasury,never()).recordStatementExpenses(any(),any());verifyNoInteractions(pdf,allocations);assertEquals(StatementStatus.DRAFT,s.getStatus());}
 @Test void changingOnlyAnExpenseRowAccountOnRetryIsRejected(){ready();var first=request();first.getItems().getFirst().setExpenseAccount(TreasuryModels.Account.CASH);service.createAndSend(first);
  var retry=request();retry.setIssueRequestKey(first.getIssueRequestKey());retry.getItems().getFirst().setExpenseAccount(TreasuryModels.Account.BANK);when(statements.findByIssueRequestKey(first.getIssueRequestKey())).thenReturn(Optional.of(first));
  assertThrows(ResponseStatusException.class,()->service.createAndSend(retry));verify(treasury,times(1)).recordStatementExpenses(any(),any());}

 @Test void mapperPreservesDifferentRowAccountsInBothDirections(){
  var cash=new CommonExpenseItemDTO();cash.setCategory("COMMON");cash.setPrice(new BigDecimal("9.50"));cash.setExpenseAccount(TreasuryModels.Account.CASH);
  var bank=new CommonExpenseItemDTO();bank.setCategory("HEATING");bank.setPrice(new BigDecimal("7.50"));bank.setExpenseAccount(TreasuryModels.Account.BANK);
  var dto=new CommonExpenseStatementDTO();dto.setItems(List.of(cash,bank));
  var entity=CommonExpenseStatementMapper.toEntity(dto,7);var result=CommonExpenseStatementMapper.toDTO(entity);
  assertEquals(TreasuryModels.Account.CASH,result.getItems().get(0).getExpenseAccount());assertEquals(TreasuryModels.Account.BANK,result.getItems().get(1).getExpenseAccount());
 }
 @Test void mapperRetainsLegacyDraftBankAccountWhenRowsHaveNoAccount(){
  var item=new CommonExpenseItemDTO();item.setCategory("COMMON");item.setPrice(BigDecimal.TEN);
  var dto=new CommonExpenseStatementDTO();dto.setExpenseAccount(TreasuryModels.Account.BANK);dto.setItems(List.of(item));
  assertEquals(TreasuryModels.Account.BANK,CommonExpenseStatementMapper.toEntity(dto,7).getItems().getFirst().getExpenseAccount());
 }
 @Test void updatingDraftPreservesMixedRowAccountsWithoutPostingExpense(){
  var draft=request();draft.setId(23);draft.setStatus(StatementStatus.DRAFT);when(statements.findById(23)).thenReturn(Optional.of(draft));when(statements.save(any())).thenAnswer(i->i.getArgument(0));
  var cash=new CommonExpenseItemDTO();cash.setCategory("COMMON");cash.setPrice(new BigDecimal("9.50"));cash.setExpenseAccount(TreasuryModels.Account.CASH);
  var bank=new CommonExpenseItemDTO();bank.setCategory("HEATING");bank.setPrice(new BigDecimal("7.50"));bank.setExpenseAccount(TreasuryModels.Account.BANK);
  var dto=new CommonExpenseStatementDTO();dto.setItems(List.of(cash,bank));var result=service.updateStatement(23,dto);
  assertEquals(TreasuryModels.Account.CASH,result.getItems().get(0).getExpenseAccount());assertEquals(TreasuryModels.Account.BANK,result.getItems().get(1).getExpenseAccount());verify(treasury,never()).recordStatementExpenses(any(),any());
 }

}
