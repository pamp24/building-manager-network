package com.buildingmanager.finance;

import com.buildingmanager.apartment.Apartment;
import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation;
import com.buildingmanager.commonExpenseStatement.CommonExpenseStatement;
import com.buildingmanager.building.*;
import com.buildingmanager.user.User;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.buildingmanager.finance.TreasuryModels.*;

@ExtendWith(MockitoExtension.class)
class TreasuryServiceTest {
    @Mock CashPaymentNotificationService cashNotifications;
    @Mock TreasuryBuildingRepository buildings;
    @Mock FinanceAccountRepository accounts;
    @Mock TreasuryEntryRepository entries;
    @Mock TreasuryDebtRepository debts;
    @Mock com.buildingmanager.payment.PaymentRepository payments;
    @Mock com.buildingmanager.commonExpenseStatement.CommonExpenseStatementRepository statements;
    TreasuryService service;
    User manager;
    Building building;
    Authentication auth;
    FinanceAccount profile;
    final LocalDate today = LocalDate.of(2026, 11, 27);
    final UUID key = UUID.randomUUID();

    @BeforeEach void setup() {
        service = new TreasuryService(buildings, accounts, entries,
            Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneId.of("Europe/Athens")), debts, payments, statements, cashNotifications);
        lenient().when(payments.save(any())).thenAnswer(i -> i.getArgument(0));
        manager = new User(); manager.setId(5); manager.setFirstName("Test"); manager.setLastName("Manager");
        building = new Building(); building.setId(7); building.setManager(manager);
        auth = new UsernamePasswordAuthenticationToken(manager, null, List.of());
        profile = new FinanceAccount(); profile.setBuilding(building); profile.setOpeningDate(today.minusDays(10)); profile.setInitializedAt(today.atStartOfDay());
    }
    void writable() {
        when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));
        when(accounts.findById(7)).thenReturn(Optional.of(profile));
    }
    CommonExpenseAllocation debt(String alreadyPaid) {
        var apartment = new Apartment(); apartment.setBuilding(building); apartment.setNumber("A1"); apartment.setFloor("1");
        var bill = new CommonExpenseStatement(); bill.setBuilding(building); bill.setCode("November"); bill.setId(1); bill.setStatus(com.buildingmanager.commonExpenseStatement.StatementStatus.ISSUED);
        var debt = new CommonExpenseAllocation(); debt.setId(11); debt.setStatement(bill); debt.setApartment(apartment);
        debt.setAmount(new BigDecimal("100.00"));
        if (alreadyPaid != null) debt.setPaidAmount(new BigDecimal(alreadyPaid));
        return debt;
    }
    ReceiptRequest receipt(String amount) { return new ReceiptRequest(key,11,Account.CASH,new BigDecimal(amount),today,"receipt-1"); }
    TreasuryEntry saved() { var captor = ArgumentCaptor.forClass(TreasuryEntry.class); verify(entries).save(captor.capture()); return captor.getValue(); }

    @Test void partialCashReceiptSettlesDebtAndCreditsCashOnly() {
        writable(); var debt = debt("20.00"); when(debts.findById(11)).thenReturn(Optional.of(debt));
        service.receipt(7, receipt("30.00"), auth);
        assertEquals(new BigDecimal("50.00"), debt.getPaidAmount()); assertFalse(Boolean.TRUE.equals(debt.getIsPaid()));
        var e = saved(); assertEquals(new BigDecimal("30.00"),e.getCashDelta()); assertEquals(new BigDecimal("0.00"),e.getBankDelta());
        assertEquals(new BigDecimal("30.00"),e.getIncomeDelta()); assertSame(debt,e.getAllocation()); assertNotNull(e.getPayment()); assertEquals(new BigDecimal("30.00"), e.getPayment().getAmount());
    }
    @Test void finalReceiptMarksDebtPaid() {
        writable(); var debt = debt("60.00"); when(debts.findById(11)).thenReturn(Optional.of(debt));
        service.receipt(7,receipt("40.00"),auth); assertTrue(Boolean.TRUE.equals(debt.getIsPaid()));
    }
    @Test void refusesOverpaymentWithoutChangingDebt() {
        writable(); var debt = debt("80.00"); when(debts.findById(11)).thenReturn(Optional.of(debt));
        assertThrows(ResponseStatusException.class,()->service.receipt(7,receipt("30.00"),auth));
        assertEquals(new BigDecimal("80.00"),debt.getPaidAmount()); verify(entries,never()).save(any());
    }
    @Test void paidHistoricalDebtCannotBeCollectedAgain() {
        writable(); var debt = debt(null); debt.setIsPaid(true); when(debts.findById(11)).thenReturn(Optional.of(debt));
        assertThrows(ResponseStatusException.class,()->service.receipt(7,receipt("1.00"),auth)); verify(entries,never()).save(any());
    }
    @Test void retriesDoNotCollectTwice() {
        writable(); var debt=debt("30.00"); var e=new TreasuryEntry(); e.setAllocation(debt); e.setAccount(Account.CASH);
        e.setAmount(new BigDecimal("30.00")); e.setOccurredOn(today); e.setReference("receipt-1");
        when(entries.findByBuilding_IdAndRequestKey(7,key)).thenReturn(Optional.of(e));
        service.receipt(7,receipt("30.00"),auth); verify(entries,never()).save(any()); verifyNoInteractions(debts);
    }
    @Test void changedRetryIsRejected() {
        writable(); var e=new TreasuryEntry(); e.setAllocation(debt("30.00")); e.setAccount(Account.CASH); e.setAmount(new BigDecimal("30.00"));
        when(entries.findByBuilding_IdAndRequestKey(7,key)).thenReturn(Optional.of(e));
        assertThrows(ResponseStatusException.class,()->service.receipt(7,receipt("40.00"),auth)); verify(entries,never()).save(any());
    }
    @Test void cannotApplyPaymentToAnotherBuilding() {
        writable(); var debt=debt(null); var foreign=new Building(); foreign.setId(99); debt.getStatement().setBuilding(foreign);
        when(debts.findById(11)).thenReturn(Optional.of(debt));
        assertThrows(ResponseStatusException.class,()->service.receipt(7,receipt("30.00"),auth)); verify(entries,never()).save(any());
    }
    @Test void residentCannotRegisterCashReceipt() {
        var resident=new User(); resident.setId(6); building.setMembers(List.of(com.buildingmanager.buildingMember.BuildingMember.builder().user(resident).status(com.buildingmanager.buildingMember.BuildingMemberStatus.JOINED).build()));
        when(buildings.findForTreasuryUpdate(7)).thenReturn(Optional.of(building));
        var residentAuth=new UsernamePasswordAuthenticationToken(resident,null,List.of());
        var error=assertThrows(ResponseStatusException.class,()->service.receipt(7,receipt("30.00"),residentAuth));
        assertEquals(403,error.getStatusCode().value()); verifyNoInteractions(accounts,entries,debts);
    }
    @Test void bankReceiptNeedsProviderConfirmation() {
        writable(); var r=new ReceiptRequest(key,11,Account.BANK,new BigDecimal("30.00"),today,null);
        assertThrows(ResponseStatusException.class,()->service.receipt(7,r,auth)); verify(entries,never()).save(any());
    }
    @Test void cashToBankTransferDoesNotCreateIncome() {
        writable(); service.add(7,new EntryRequest(key,Kind.TRANSFER,Account.CASH,new BigDecimal("70.00"),today,"OTHER","Deposit",null),auth);
        var e=saved(); assertEquals(new BigDecimal("70.00"),e.getBankDelta()); assertEquals(new BigDecimal("-70.00"),e.getCashDelta());
        assertEquals(0,e.getIncomeDelta().signum()); assertEquals(0,e.getExpenseDelta().signum());
    }
    @Test void reversalRestoresLinkedDebtAndKeepsOriginal() {
        writable(); var debt=debt("100.00"); debt.setIsPaid(true);
        var original=new TreasuryEntry(); original.setAllocation(debt); original.setAccount(Account.CASH); original.setAmount(new BigDecimal("40.00"));
        original.setKind(Kind.INCOME); original.setCashDelta(new BigDecimal("40.00")); original.setBankDelta(BigDecimal.ZERO);
        original.setIncomeDelta(new BigDecimal("40.00")); original.setExpenseDelta(BigDecimal.ZERO); original.setCategory("COMMON_CHARGES");
        when(entries.findByIdAndBuilding_Id(21L,7)).thenReturn(Optional.of(original));
        service.reverse(7,21L,new ReversalRequest("Correction"),auth);
        assertEquals(new BigDecimal("60.00"),debt.getPaidAmount()); assertFalse(Boolean.TRUE.equals(debt.getIsPaid()));
        var reverse=saved(); assertSame(original,reverse.getReversalOf()); assertEquals(new BigDecimal("-40.00"),reverse.getCashDelta());
    }
    @Test void futureOrPreOpeningReceiptsAreRejected() {
        writable();
        assertThrows(ResponseStatusException.class,()->service.receipt(7,new ReceiptRequest(key,11,Account.CASH,BigDecimal.ONE,today.plusDays(1),null),auth));
        assertThrows(ResponseStatusException.class,()->service.receipt(7,new ReceiptRequest(key,11,Account.CASH,BigDecimal.ONE,today.minusDays(11),null),auth));
        verify(entries,never()).save(any());
    }
    @Test void ibanChecksumRejectsTypo() {
        assertTrue(TreasuryService.validIban("GR1601101250000000012300695"));
        assertFalse(TreasuryService.validIban("GR1601101250000000012300696"));
    }

    @Test void groupedReceiptDistributesFullPaymentAndPreservesDate() {
        writable(); var first = debt("0.00"); first.getApartment().setId(21); first.setAmount(new BigDecimal("9.50"));
        var second = debt("0.00"); second.setId(12); second.setApartment(first.getApartment()); second.setStatement(first.getStatement()); second.setAmount(new BigDecimal("7.50"));
        when(debts.findById(11)).thenReturn(Optional.of(first));
        when(statements.findById(1)).thenReturn(Optional.of(first.getStatement()));
        when(debts.findByStatement_Id(1)).thenReturn(List.of(first, second));
        var date=today.minusDays(1);
        service.groupedReceipt(7,new ReceiptRequest(key,11,Account.CASH,new BigDecimal("17.00"),date,"receipt-1"),auth);
        assertEquals(new BigDecimal("9.50"),first.getPaidAmount()); assertEquals(new BigDecimal("7.50"),second.getPaidAmount());
        var captured=ArgumentCaptor.forClass(TreasuryEntry.class);verify(entries,times(2)).save(captured.capture());
        assertEquals(new BigDecimal("17.00"),captured.getAllValues().stream().map(TreasuryEntry::getCashDelta).reduce(BigDecimal.ZERO,BigDecimal::add));
        assertSame(captured.getAllValues().get(0).getPayment(),captured.getAllValues().get(1).getPayment());
        assertEquals(date,captured.getAllValues().get(0).getOccurredOn());
        verify(cashNotifications).confirm(any(),eq(manager),anyMap(),anyList());
    }
    @Test void groupedBalancesUseApartmentAndStatementIds() {
        when(buildings.findById(7)).thenReturn(Optional.of(building));
        var first=debt("2.00");first.getApartment().setId(21);first.setAmount(new BigDecimal("9.50"));
        var second=debt("0.00");second.setId(12);second.setApartment(first.getApartment());second.setStatement(first.getStatement());second.setAmount(new BigDecimal("7.50"));
        when(debts.findBuildingDebts(7)).thenReturn(List.of(first,second));
        var result=service.groupedDebts(7,auth);assertEquals(1,result.size());assertEquals(new BigDecimal("17.00"),result.getFirst().amountDue());assertEquals(new BigDecimal("15.00"),result.getFirst().remaining());
    }
}
