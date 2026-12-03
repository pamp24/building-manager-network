package com.buildingmanager.finance;

import com.buildingmanager.apartment.*;
import com.buildingmanager.building.Building;
import com.buildingmanager.commonExpenseAllocation.*;
import com.buildingmanager.commonExpenseStatement.*;
import com.buildingmanager.payment.*;
import com.buildingmanager.user.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StatementCashSettlementTest {
 @Mock TreasuryBuildingRepository buildings;
 @Mock FinanceAccountRepository accounts;
 @Mock TreasuryEntryRepository entries;
 @Mock TreasuryDebtRepository debts;
 @Mock PaymentRepository payments;
 @Mock CommonExpenseStatementRepository statements;
 @Mock UserRepository users;
 @Mock CommonExpenseAllocationRepository allocations;
 @Mock ApartmentRepository apartments;
 TreasuryService treasury;
 PaymentService service;
 User manager;
 Building building;
 CommonExpenseStatement statement;
 Apartment apartment;
 FinanceAccount profile;
 final UUID key=UUID.randomUUID();

 @BeforeEach void init(){
  treasury=new TreasuryService(buildings,accounts,entries,Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"),ZoneId.of("Europe/Athens")),debts,payments,statements,mock(CashPaymentNotificationService.class));
  service=new PaymentService(payments,statements,users,allocations,apartments,treasury);
  manager=new User();manager.setId(5);manager.setFirstName("Manager");
  building=new Building();building.setId(7);building.setManager(manager);
  statement=new CommonExpenseStatement();statement.setId(9);statement.setCode("NOV-26");statement.setBuilding(building);statement.setStatus(StatementStatus.ISSUED);
  apartment=new Apartment();apartment.setId(11);apartment.setNumber("A1");apartment.setBuilding(building);
  profile=new FinanceAccount();profile.setInitializedAt(LocalDateTime.of(2026,11,1,0,0));profile.setOpeningDate(LocalDate.of(2026,11,1));
  SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(manager,null,List.of()));
 }
 @AfterEach void cleanup(){SecurityContextHolder.clearContext();}
 void ready(){when(statements.findById(9)).thenReturn(Optional.of(statement));when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));}
 CommonExpenseAllocation debt(int id,String amount,String paid){var a=new CommonExpenseAllocation();a.setId(id);a.setApartment(apartment);a.setStatement(statement);a.setAmount(new BigDecimal(amount));a.setPaidAmount(new BigDecimal(paid));return a;}
 PaymentRequest request(double amount){var r=new PaymentRequest();r.setStatementId(9);r.setApartmentId(11);r.setPaymentMethod("CASH");r.setAmount(amount);r.setRequestKey(key);return r;}
 void savePayments(){when(payments.save(any())).thenAnswer(i->{Payment p=i.getArgument(0);p.setId(100);return p;});}

 @Test void legacyPaymentsEndpointAlsoCreditsTreasuryWithoutPayingTwice(){
  ready();var a=debt(1,"100.00","20.00");when(debts.findByStatement_Id(9)).thenReturn(List.of(a));savePayments();
  PaymentDTO dto=service.createPayment(request(30));
  assertEquals(new BigDecimal("50.00"),a.getPaidAmount());assertEquals("PARTIALLY_PAID",a.getStatus());assertEquals(new BigDecimal("30.00"),dto.getAmount());
  var capture=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries).save(capture.capture());var e=capture.getValue();
  assertEquals(new BigDecimal("30.00"),e.getCashDelta());assertEquals(new BigDecimal("30.00"),e.getIncomeDelta());assertEquals(0,e.getBankDelta().signum());assertSame(a,e.getAllocation());assertEquals(100,e.getPayment().getId());
  verifyNoInteractions(allocations);assertFalse(statement.getIsPaid());
 }
 @Test void paymentAcrossMultipleAllocationsIsCountedOnceInTotal(){
  ready();var a=debt(1,"30.00","10.00");var b=debt(2,"70.00","0.00");when(debts.findByStatement_Id(9)).thenReturn(List.of(a,b));savePayments();
  service.createPayment(request(30));
  var capture=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries,times(2)).save(capture.capture());
  assertEquals(new BigDecimal("30.00"),capture.getAllValues().stream().map(TreasuryEntry::getCashDelta).reduce(BigDecimal.ZERO,BigDecimal::add));
  assertEquals(new BigDecimal("30.00"),a.getPaidAmount());assertEquals(new BigDecimal("10.00"),b.getPaidAmount());
  assertNotEquals(capture.getAllValues().get(0).getRequestKey(),capture.getAllValues().get(1).getRequestKey());
 }
 @Test void retryReturnsExistingReceiptWithoutChangingCashOrDebt(){
  ready();var p=new Payment();p.setId(100);p.setStatement(statement);p.setApartment(apartment);p.setAmount(new BigDecimal("30.00"));p.setOriginalAmount(p.getAmount());p.setPaymentMethod(PaymentMethod.CASH);p.setPaymentDate(LocalDateTime.of(2026,11,27,12,0));
  when(payments.findByRequestKey(key)).thenReturn(Optional.of(p));
  assertEquals(100,service.createPayment(request(30)).getId());verifyNoInteractions(entries,debts);verify(payments,never()).save(any());
 }
 @Test void changedRetryIsRejected(){
  ready();var p=new Payment();p.setStatement(statement);p.setAmount(new BigDecimal("30.00"));p.setOriginalAmount(p.getAmount());
  when(payments.findByRequestKey(key)).thenReturn(Optional.of(p));assertThrows(ResponseStatusException.class,()->service.createPayment(request(40)));verifyNoInteractions(entries,debts);
 }
 @Test void uninitializedTreasuryDoesNotPartiallySavePayment(){
  ready();profile.setInitializedAt(null);assertThrows(ResponseStatusException.class,()->service.createPayment(request(30)));verifyNoInteractions(entries,payments,debts);
 }
 @Test void unauthorizedResidentCannotRecordCash(){
  when(statements.findById(9)).thenReturn(Optional.of(statement));when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));
  var resident=new User();resident.setId(6);apartment.setResident(resident);building.setApartments(List.of(apartment));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(resident,null,List.of()));
  var error=assertThrows(ResponseStatusException.class,()->service.createPayment(request(30)));assertEquals(403,error.getStatusCode().value());verifyNoInteractions(accounts,payments,entries);
 }
 @Test void overpaymentIncludingOneCentIsRejected(){
  ready();var a=debt(1,"100.00","80.00");when(debts.findByStatement_Id(9)).thenReturn(List.of(a));
  assertThrows(ResponseStatusException.class,()->service.createPayment(request(20.01)));assertEquals(new BigDecimal("80.00"),a.getPaidAmount());verify(payments,never()).save(any());verifyNoInteractions(entries);
 }
 @Test void foreignApartmentAllocationsCannotCreditBuilding(){
  ready();var a=debt(1,"100.00","0.00");var foreign=new Building();foreign.setId(99);apartment.setBuilding(foreign);when(debts.findByStatement_Id(9)).thenReturn(List.of(a));
  assertThrows(ResponseStatusException.class,()->service.createPayment(request(30)));verifyNoInteractions(entries);verify(payments,never()).save(any());
 }
 @Test void fullyPaidReceiptMarksStatementPaid(){
  ready();var a=debt(1,"100.00","80.00");when(debts.findByStatement_Id(9)).thenReturn(List.of(a));savePayments();service.createPayment(request(20));assertTrue(statement.getIsPaid());assertEquals(StatementStatus.PAID,statement.getStatus());
 }
 @Test void invalidPrecisionCannotAlterDebt(){
  ready();assertThrows(ResponseStatusException.class,()->service.createPayment(request(1.001)));verifyNoInteractions(entries,debts,payments);
 }
 Payment oldCash(String amount){
  var p=new Payment();p.setId(42);p.setStatement(statement);p.setApartment(apartment);p.setPaymentMethod(PaymentMethod.CASH);
  p.setAmount(new BigDecimal(amount));p.setCreatedDate(LocalDateTime.of(2026,11,27,9,0));p.setPaymentDate(LocalDateTime.of(2026,11,27,9,0));return p;
 }
 @Test void safeHistoricalImportCreditsCashWithoutChangingPaidDebt(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  var p=oldCash("30.00");var a=debt(1,"100.00","30.00");
  when(payments.findById(42)).thenReturn(Optional.of(p));when(payments.countByStatement_IdAndApartment_Id(9,11)).thenReturn(1L);
  when(debts.findByStatement_Id(9)).thenReturn(List.of(a));
  treasury.importCash(7,42,SecurityContextHolder.getContext().getAuthentication());
  var capture=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries).save(capture.capture());
  assertEquals(new BigDecimal("30.00"),capture.getValue().getCashDelta());assertSame(p,capture.getValue().getPayment());
  assertEquals(new BigDecimal("30.00"),a.getPaidAmount());assertNotNull(p.getOriginalAmount());
  verify(payments,never()).save(any());
 }
 @Test void historicalImportCannotAddMoneyAlreadyIncludedInOpeningBalance(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  var p=oldCash("30.00");p.setCreatedDate(LocalDateTime.of(2026,10,1,9,0));when(payments.findById(42)).thenReturn(Optional.of(p));
  assertThrows(ResponseStatusException.class,()->treasury.importCash(7,42,SecurityContextHolder.getContext().getAuthentication()));verify(entries,never()).save(any());
 }
 @Test void editedOrMergedHistoricalPaymentsRequireManualReview(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  var p=oldCash("30.00");p.setLastModifiedDate(LocalDateTime.of(2026,11,27,10,0));when(payments.findById(42)).thenReturn(Optional.of(p));
  assertThrows(ResponseStatusException.class,()->treasury.importCash(7,42,SecurityContextHolder.getContext().getAuthentication()));verify(entries,never()).save(any());
 }
 @Test void mismatchedHistoricalAllocationTotalsAreNotImported(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  var p=oldCash("30.00");when(payments.findById(42)).thenReturn(Optional.of(p));when(payments.countByStatement_IdAndApartment_Id(9,11)).thenReturn(1L);
  when(debts.findByStatement_Id(9)).thenReturn(List.of(debt(1,"100.00","40.00")));
  assertThrows(ResponseStatusException.class,()->treasury.importCash(7,42,SecurityContextHolder.getContext().getAuthentication()));verify(entries,never()).save(any());
 }
 @Test void importingAnAlreadyRecordedPaymentIsIdempotent(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  when(payments.findById(42)).thenReturn(Optional.of(oldCash("30.00")));when(entries.existsByPayment_Id(42)).thenReturn(true);
  treasury.importCash(7,42,SecurityContextHolder.getContext().getAuthentication());verify(entries,never()).save(any());verifyNoInteractions(debts);
 }

 @Test void legacyBuilderAllocationWithFalseActiveAndNullUserRemainsPayable(){
  statement.setId(23);apartment.setId(10);
  var legacy=CommonExpenseAllocation.builder().statement(statement).apartment(apartment).amount(new BigDecimal("36.30"))
   .paidAmount(BigDecimal.ZERO).isPaid(false).active(false).status("UNPAID").build();legacy.setId(1);
  when(statements.findById(23)).thenReturn(Optional.of(statement));when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));
  when(accounts.findById(7)).thenReturn(Optional.of(profile));when(debts.findByStatement_Id(23)).thenReturn(List.of(legacy));savePayments();
  var r=new PaymentRequest();r.setStatementId(23);r.setApartmentId(10);r.setUserId(null);r.setAmount(36.3);r.setPaymentMethod("CASH");r.setRequestKey(key);
  var result=service.createPayment(r);
  assertEquals(new BigDecimal("36.30"),result.getAmount());assertNull(result.getUserId());assertTrue(legacy.getIsPaid());
  var capture=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries).save(capture.capture());assertEquals(new BigDecimal("36.30"),capture.getValue().getCashDelta());
 }
 @Test void newAllocationBuilderDefaultsToActive(){
  assertTrue(CommonExpenseAllocation.builder().build().isActive());
 }
 @Test void inactiveStatementCannotBePaidEvenWhenLegacyAllocationFlagIsIgnored(){
  ready();statement.setActive(false);
  assertThrows(ResponseStatusException.class,()->service.createPayment(request(30)));verify(payments,never()).save(any());verifyNoInteractions(entries,debts);
 }

 @Test void issueExpensesDebitTheSelectedCashAccountWithOriginalCategoriesAndReceipt(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  statement.setExpenseAccount(TreasuryModels.Account.CASH);
  var receipt=new com.buildingmanager.expenseReceipt.ExpenseReceipt();receipt.setId(UUID.randomUUID());receipt.setOriginalName("invoice.pdf");
  var first=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();first.setId(100);first.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.COMMON);first.setPrice(new BigDecimal("9.50"));first.setDescriptionItem("Cleaning");first.setReceipt(receipt);
  var second=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();second.setId(101);second.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.HEATING);second.setPrice(new BigDecimal("7.50"));second.setDescriptionItem("Heating");
  statement.setItems(List.of(first,second));
  treasury.recordStatementExpenses(statement,SecurityContextHolder.getContext().getAuthentication());
  var capture=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries,times(2)).save(capture.capture());
  var rows=capture.getAllValues();assertEquals(new BigDecimal("-17.00"),rows.stream().map(TreasuryEntry::getCashDelta).reduce(BigDecimal.ZERO,BigDecimal::add));
  assertEquals("COMMON",rows.getFirst().getCategory());assertEquals(receipt.getId(),rows.getFirst().getReceiptId());assertEquals(100,rows.getFirst().getExpenseItemId());
 }
 @Test void issuedBankExpenseDoesNotChangeCash(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  statement.setExpenseAccount(TreasuryModels.Account.BANK);
  var item=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();item.setId(100);item.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.BOILER);item.setPrice(new BigDecimal("17.00"));statement.setItems(List.of(item));
  treasury.recordStatementExpenses(statement,SecurityContextHolder.getContext().getAuthentication());
  var capture=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries).save(capture.capture());assertEquals(new BigDecimal("-17.00"),capture.getValue().getBankDelta());assertEquals(0,capture.getValue().getCashDelta().signum());assertEquals(new BigDecimal("17.00"),capture.getValue().getExpenseDelta());
 }
 @Test void expensePostingIsIdempotentPerSourceItem(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  var item=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();item.setId(100);item.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.COMMON);item.setPrice(BigDecimal.TEN);statement.setItems(List.of(item));
  when(entries.existsByExpenseItemIdAndKind(100,TreasuryModels.Kind.EXPENSE)).thenReturn(true);
  treasury.recordStatementExpenses(statement,SecurityContextHolder.getContext().getAuthentication());verify(entries,never()).save(any());
 }
 @Test void draftsDoNotDebitTheTreasury(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));statement.setStatus(StatementStatus.DRAFT);
  treasury.recordStatementExpenses(statement,SecurityContextHolder.getContext().getAuthentication());verify(entries,never()).save(any());
 }

 @Test void mixedExpenseAccountsDebitEachRowIndependently(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));
  statement.setExpenseAccount(null);
  var cash=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();cash.setId(100);cash.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.COMMON);cash.setPrice(new BigDecimal("9.50"));cash.setExpenseAccount(TreasuryModels.Account.CASH);
  var bank=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();bank.setId(101);bank.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.HEATING);bank.setPrice(new BigDecimal("7.50"));bank.setExpenseAccount(TreasuryModels.Account.BANK);
  statement.setItems(List.of(cash,bank));treasury.prepareStatementIssue(statement,SecurityContextHolder.getContext().getAuthentication());assertNull(statement.getExpenseAccount());treasury.recordStatementExpenses(statement,SecurityContextHolder.getContext().getAuthentication());
  var capture=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries,times(2)).save(capture.capture());var rows=capture.getAllValues();
  assertEquals(new BigDecimal("-9.50"),rows.get(0).getCashDelta());assertEquals(0,rows.get(0).getBankDelta().signum());assertEquals(TreasuryModels.Account.CASH,rows.get(0).getAccount());
  assertEquals(new BigDecimal("-7.50"),rows.get(1).getBankDelta());assertEquals(0,rows.get(1).getCashDelta().signum());assertEquals(TreasuryModels.Account.BANK,rows.get(1).getAccount());
 }
 @Test void legacyStatementAccountIsAppliedOnlyToRowsWithoutAnAccount(){
  when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));when(accounts.findById(7)).thenReturn(Optional.of(profile));statement.setExpenseAccount(TreasuryModels.Account.BANK);
  var legacy=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();legacy.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.COMMON);legacy.setPrice(BigDecimal.TEN);
  var explicit=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();explicit.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.HEATING);explicit.setPrice(BigDecimal.ONE);explicit.setExpenseAccount(TreasuryModels.Account.CASH);statement.setItems(List.of(legacy,explicit));
  treasury.prepareStatementIssue(statement,SecurityContextHolder.getContext().getAuthentication());assertEquals(TreasuryModels.Account.BANK,legacy.getExpenseAccount());assertEquals(TreasuryModels.Account.CASH,explicit.getExpenseAccount());
 }

}
