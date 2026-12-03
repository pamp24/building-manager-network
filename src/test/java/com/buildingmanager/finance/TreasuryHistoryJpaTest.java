package com.buildingmanager.finance;

import com.buildingmanager.apartment.Apartment;
import com.buildingmanager.building.Building;
import com.buildingmanager.common.BaseEntity;
import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation;
import com.buildingmanager.commonExpenseStatement.*;
import com.buildingmanager.payment.*;
import com.buildingmanager.user.User;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ContextConfiguration;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static com.buildingmanager.finance.TreasuryModels.*;

@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.show-sql=false","spring.datasource.url=jdbc:h2:mem:treasury;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=MONTH","spring.datasource.driver-class-name=org.h2.Driver","spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"},showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes=TreasuryHistoryJpaTest.Config.class)
class TreasuryHistoryJpaTest {
 @Configuration @EnableAutoConfiguration @EntityScan("com.buildingmanager") @EnableJpaRepositories(basePackages="com.buildingmanager.finance")
 static class Config {}
 @Autowired EntityManager em;
 @Autowired TreasuryBuildingRepository buildings;
 @Autowired FinanceAccountRepository accounts;
 @Autowired TreasuryEntryRepository entries;
 @Autowired TreasuryDebtRepository debts;
 User manager;Building building;Payment payment;TreasuryEntry first;TreasuryService service;
 UsernamePasswordAuthenticationToken auth;
 final LocalDate date=LocalDate.of(2026,11,28);
 <T extends BaseEntity> T persist(T entity){entity.setCreatedDate(date.atStartOfDay());em.persist(entity);return entity;}
 @BeforeEach void prepare(){
  manager=persist(new User());manager.setFirstName("Manager");
  building=new Building();building.setBuildingCode(UUID.randomUUID().toString());building.setName("Athena");building.setManager(manager);building.setActive(true);persist(building);
  var apartment=new Apartment();apartment.setBuilding(building);apartment.setNumber("A1");persist(apartment);
  var statement=new CommonExpenseStatement();statement.setBuilding(building);statement.setCode("NOV-26");statement.setStatus(StatementStatus.PAID);persist(statement);
  payment=new Payment();payment.setStatement(statement);payment.setApartment(apartment);payment.setAmount(new BigDecimal("17.00"));payment.setOriginalAmount(payment.getAmount());payment.setPaymentMethod(PaymentMethod.CASH);persist(payment);
  for(String amount:List.of("9.50","7.50")){
   var allocation=new CommonExpenseAllocation();allocation.setStatement(statement);allocation.setApartment(apartment);allocation.setAmount(new BigDecimal(amount));allocation.setPaidAmount(allocation.getAmount());allocation.setIsPaid(true);persist(allocation);
   var e=new TreasuryEntry();e.setBuilding(building);e.setPayment(payment);e.setAllocation(allocation);e.setRequestKey(UUID.randomUUID());e.setKind(Kind.INCOME);e.setAccount(Account.CASH);
   e.setAmount(allocation.getAmount());e.setCashDelta(allocation.getAmount());e.setBankDelta(new BigDecimal("0.00"));e.setIncomeDelta(allocation.getAmount());e.setExpenseDelta(new BigDecimal("0.00"));
   e.setCategory("COMMON_CHARGES");e.setDescription("NOV-26 / A1");e.setOccurredOn(date);e.setCreatedAt(date.atTime(10,0));e.setCreatedBy(manager.getId());e.setCreatedByName("Manager");em.persist(e);if(first==null)first=e;
  }
  var profile=new FinanceAccount();profile.setBuilding(building);profile.setOpeningDate(date);profile.setInitializedAt(date.atStartOfDay());accounts.save(profile);
  service=new TreasuryService(buildings,accounts,entries,Clock.fixed(date.atTime(12,0).toInstant(ZoneOffset.UTC),ZoneId.of("Europe/Athens")),debts,mock(PaymentRepository.class),mock(CommonExpenseStatementRepository.class),mock(CashPaymentNotificationService.class));
  auth=new UsernamePasswordAuthenticationToken(manager,null,List.of());em.flush();
 }
 @Test void legacyAllocationRowsAreOneFullPaymentWithCorrectPagination(){
  var snapshot=service.snapshot(building.getId(),auth,0,1,null,null,null,null,null);
  assertEquals(1,snapshot.totalElements());assertEquals(1,snapshot.totalPages());assertEquals(1,snapshot.transactions().size());
  var transaction=snapshot.transactions().getFirst();assertEquals(new BigDecimal("17.00"),transaction.amount());
  assertEquals(new BigDecimal("17.00"),transaction.cashDelta());assertEquals(new BigDecimal("17.00"),snapshot.cashBalance());assertEquals(2,transaction.allocations().size());
  assertEquals(0,service.snapshot(building.getId(),auth,1,1,null,null,null,null,null).transactions().size());
 }
 @Test void reversingTheVisiblePaymentRestoresEveryAllocationAndCreditsOnlyOnce(){
  int buildingId=building.getId(),paymentId=payment.getId();long entryId=first.getId();
  service.reverse(buildingId,entryId,new ReversalRequest("Correction"),auth);em.flush();em.clear();
  assertEquals(new BigDecimal("0.00"),em.find(Payment.class,paymentId).getAmount());
  var snapshot=service.snapshot(buildingId,auth,0,15,null,null,null,null,null);
  assertEquals(new BigDecimal("0.00"),snapshot.cashBalance());assertEquals(2,snapshot.totalElements());
  var reversal=snapshot.transactions().stream().filter(e->e.kind()==Kind.REVERSAL).findFirst().orElseThrow();
  assertEquals(new BigDecimal("17.00"),reversal.amount());assertEquals(new BigDecimal("-17.00"),reversal.cashDelta());
  assertTrue(debts.findByStatement_Id(payment.getStatement().getId()).stream().allMatch(a->a.getPaidAmount().signum()==0));
  service.reverse(buildingId,entryId,new ReversalRequest("Retry"),auth);em.flush();assertEquals(new BigDecimal("0.00"),entries.cashBalance(buildingId));
 }
 @Test void issuingAStatementImmediatelyShowsItsWithdrawalsInHistory(){
  service.add(building.getId(),new EntryRequest(UUID.randomUUID(),Kind.INCOME,Account.BANK,new BigDecimal("100.00"),date,"OTHER","Bank funds",null),auth);
  var statementRepo=mock(CommonExpenseStatementRepository.class);var apartmentRepo=mock(com.buildingmanager.apartment.ApartmentRepository.class);
  var allocationRepo=mock(com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocationRepository.class);var buildingRepo=mock(com.buildingmanager.building.BuildingRepository.class);
  var prefs=mock(com.buildingmanager.notificationPreference.NotificationPreferenceService.class,org.mockito.Answers.RETURNS_DEEP_STUBS);
  var issuer=new CommonExpenseStatementService(statementRepo,apartmentRepo,allocationRepo,mock(com.buildingmanager.notification.NotificationService.class),buildingRepo,new com.fasterxml.jackson.databind.ObjectMapper(),prefs,
   mock(com.buildingmanager.email.EmailService.class),mock(StatementPdfService.class),service,mock(com.buildingmanager.expenseReceipt.ExpenseReceiptService.class));
  var apartment=payment.getApartment();apartment.setCommonPercent(1000.0);
  org.mockito.Mockito.when(apartmentRepo.findAllByBuilding_Id(building.getId())).thenReturn(List.of(apartment));
  org.mockito.Mockito.when(buildingRepo.findById(building.getId())).thenReturn(Optional.of(building));
  org.mockito.Mockito.when(statementRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation->{CommonExpenseStatement issued=invocation.getArgument(0);issued.setCreatedDate(date.atStartOfDay());issued.getItems().forEach(i->i.setCreatedDate(date.atStartOfDay()));em.persist(issued);return issued;});
  org.mockito.Mockito.when(allocationRepo.save(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation->{CommonExpenseAllocation a=invocation.getArgument(0);persist(a);return a;});
  var statement=new CommonExpenseStatement();statement.setBuilding(building);statement.setCode("PAID-EXPENSES");statement.setMonth("2026-11");statement.setIssueRequestKey(UUID.randomUUID());
  var cash=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();cash.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.COMMON);cash.setDescriptionItem("Cleaning");cash.setPrice(new BigDecimal("9.50"));cash.setExpenseAccount(Account.CASH);
  var bank=new com.buildingmanager.commonExpenseItem.CommonExpenseItem();bank.setCategory(com.buildingmanager.commonExpenseItem.ExpenseCategory.OTHER);bank.setDescriptionItem("Maintenance");bank.setPrice(new BigDecimal("7.50"));bank.setExpenseAccount(Account.BANK);
  statement.setItems(new ArrayList<>(List.of(cash,bank)));
  org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);
  try{issuer.createAndSend(statement);}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
  em.flush();em.clear();
  var snapshot=service.snapshot(building.getId(),auth,0,15,null,Kind.EXPENSE,null,null,null);
  assertEquals(2,snapshot.totalElements());assertEquals(new BigDecimal("17.00"),snapshot.monthExpenses());
  assertEquals(new BigDecimal("7.50"),snapshot.cashBalance());assertEquals(new BigDecimal("92.50"),snapshot.bankBalance());
  assertEquals(new BigDecimal("-17.00"),snapshot.transactions().stream().map(e->e.bankDelta().add(e.cashDelta())).reduce(BigDecimal.ZERO,BigDecimal::add));
  assertTrue(snapshot.transactions().stream().allMatch(e->e.expenseStatementId().equals(statement.getId()) && e.description().contains("PAID-EXPENSES")));
 }

}
