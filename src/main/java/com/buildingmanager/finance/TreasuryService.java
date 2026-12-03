package com.buildingmanager.finance;

import com.buildingmanager.building.Building;

import com.buildingmanager.user.User;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import static com.buildingmanager.finance.TreasuryModels.*;

@Service
@RequiredArgsConstructor
@Transactional
public class TreasuryService {
    private final TreasuryBuildingRepository buildings;
    private final FinanceAccountRepository accounts;
    private final TreasuryEntryRepository entries;
    private final Clock treasuryClock;
    private final TreasuryDebtRepository debts;
    private final com.buildingmanager.payment.PaymentRepository payments;
    private final com.buildingmanager.commonExpenseStatement.CommonExpenseStatementRepository statements;
    private final CashPaymentNotificationService cashNotifications;
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final Set<String> CATEGORIES = new HashSet<>(Set.of("COMMON_CHARGES", "RESERVE", "MAINTENANCE", "UTILITIES", "FEES", "OTHER"));
    static { for (var category : com.buildingmanager.commonExpenseItem.ExpenseCategory.values()) CATEGORIES.add(category.name()); }

    @Transactional(readOnly = true)
    public List<BuildingOption> buildings(Authentication authentication) {
        User user = user(authentication);
        List<Building> available = isAdmin(user)
            ? buildings.findAll(Sort.by("id"))
            : buildings.findAccessibleForTreasury(user.getId(), user.getCompany() == null ? -1 : user.getCompany().getId());
        return available.stream().map(b -> new BuildingOption(b.getId(), b.getName(), b.getBuildingCode())).toList();
    }

    @Transactional(readOnly = true)
    public Snapshot snapshot(Integer id, Authentication authentication, int page, int size, String search,
        Kind kind, Account account, LocalDate from, LocalDate to) {
        User user = user(authentication);
        Building building = readable(id, user, false);
        if (page < 0 || size < 1 || size > 100 || (search != null && search.length() > 120)
            || (from != null && to != null && from.isAfter(to))) {
            throw problem(HttpStatus.BAD_REQUEST, "Check the search filters.");
        }
        FinanceAccount profile = accounts.findById(id).orElse(null);
        Specification<TreasuryEntry> filter = (root, query, cb) -> cb.equal(root.get("building").get("id"), id);
        filter = filter.and((root, query, cb) -> {
            var paymentMin = query.subquery(Long.class);
            var paymentRow = paymentMin.from(TreasuryEntry.class);
            paymentMin.select(cb.min(paymentRow.<Long>get("id"))).where(
                cb.equal(paymentRow.get("building").get("id"), id), cb.equal(paymentRow.get("payment"), root.get("payment")),
                cb.equal(paymentRow.get("kind"), Kind.INCOME));
            var operationMin = query.subquery(Long.class);
            var operationRow = operationMin.from(TreasuryEntry.class);
            operationMin.select(cb.min(operationRow.<Long>get("id"))).where(
                cb.equal(operationRow.get("building").get("id"), id), cb.equal(operationRow.get("operationKey"), root.get("operationKey")));
            return cb.and(cb.or(cb.isNull(root.get("payment")), cb.notEqual(root.get("kind"), Kind.INCOME), cb.equal(root.get("id"), paymentMin)),
                cb.or(cb.isNull(root.get("operationKey")), cb.equal(root.get("id"), operationMin)));
        });
        if (kind != null) filter = filter.and((root, query, cb) -> cb.equal(root.get("kind"), kind));
        if (account != null) filter = filter.and((root, query, cb) -> cb.notEqual(root.get(account == Account.BANK ? "bankDelta" : "cashDelta"), ZERO));
        if (from != null) filter = filter.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("occurredOn"), from));
        if (to != null) filter = filter.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("occurredOn"), to));
        if (search != null && !search.isBlank()) {
            String term = "%" + search.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            filter = filter.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("description")), term, '\\'),
                cb.like(cb.lower(root.get("reference")), term, '\\')));
        }
        Page<TreasuryEntry> result = entries.findAll(filter,
            PageRequest.of(page, size, Sort.by(Sort.Order.desc("occurredOn"), Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
        BigDecimal bank = zero(entries.bankBalance(id)), cash = zero(entries.cashBalance(id));
        BigDecimal total = bank.add(cash);
        LocalDate start = LocalDate.now(treasuryClock).withDayOfMonth(1);
        return new Snapshot(id, building.getName(), building.getBuildingCode(), canManage(building, user),
            profile != null && profile.getInitializedAt() != null, profile == null ? 0L : profile.getVersion(),
            profile == null ? null : profile.getOpeningDate(),
            profile == null ? null : profile.getBankName(), profile == null ? null : profile.getBeneficiary(), profile == null ? null : profile.getIban(),
            bank, cash, total,
            zero(entries.income(id, start, start.plusMonths(1))), zero(entries.expenses(id, start, start.plusMonths(1))),
            entries.lastRecordedAt(id), result.getContent().stream().map(this::view).toList(),
            result.getNumber(), result.getTotalPages(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public List<DebtView> debts(Integer id, Authentication authentication) {
        User user = user(authentication);
        Building building = readable(id, user, false);
        boolean manager = canManage(building, user);
        return debts.findBuildingDebts(id).stream()
            .filter(s -> manager || sameUser(s.getApartment().getOwner(), user) || sameUser(s.getApartment().getResident(), user))
            .map(s -> new DebtView(s.getId(), s.getApartment().fullApartmentName(), s.getStatement().getCode(),
                s.getAmount(), paid(s), s.getAmount().subtract(paid(s)).max(ZERO))).toList();
    }

    /** One payable balance per apartment and statement, with an allocation ID as stable selector. */
    @Transactional(readOnly = true)
    public List<DebtView> groupedDebts(Integer id, Authentication authentication) {
        User actor = user(authentication);
        Building building = readable(id, actor, false);
        boolean manager = canManage(building, actor);
        var groups = new LinkedHashMap<String, DebtView>();
        for (var debt : debts.findBuildingDebts(id)) {
            if (!manager && !sameUser(debt.getApartment().getOwner(), actor) && !sameUser(debt.getApartment().getResident(), actor)) continue;
            String key = debt.getApartment().getId() + ":" + debt.getStatement().getId();
            BigDecimal due = zero(debt.getAmount()), paid = paid(debt), remaining = due.subtract(paid).max(ZERO);
            var old = groups.get(key);
            groups.put(key, old == null ? new DebtView(debt.getId(), debt.getApartment().fullApartmentName(), debt.getStatement().getCode(), due, paid, remaining)
                : new DebtView(old.id(), old.apartment(), old.bill(), old.amountDue().add(due), old.amountPaid().add(paid), old.remaining().add(remaining)));
        }
        return List.copyOf(groups.values());
    }

    public void groupedReceipt(Integer id, ReceiptRequest request, Authentication authentication) {
        editable(id, user(authentication));
        if (request.account() != Account.CASH) throw problem(HttpStatus.BAD_REQUEST, "Online payments must be confirmed by the payment provider.");
        var debt = debts.findById(request.debtId()).orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "The debt was not found."));
        if (!Objects.equals(debt.getApartment().getBuilding().getId(), id) || !Objects.equals(debt.getStatement().getBuilding().getId(), id))
            throw problem(HttpStatus.FORBIDDEN, "The debt does not belong to this building.");
        var payment = new com.buildingmanager.payment.PaymentRequest();
        payment.setStatementId(debt.getStatement().getId()); payment.setApartmentId(debt.getApartment().getId());
        payment.setAmount(money(request.amount(), false).doubleValue()); payment.setRequestKey(request.requestKey());
        payment.setReferenceNumber(request.reference()); payment.setPaymentMethod("CASH");
        statementReceipt(payment, authentication, request.occurredOn());
    }

    public void receipt(Integer id, ReceiptRequest request, Authentication authentication) {
        User user = user(authentication);
        Building building = editable(id, user);
        FinanceAccount profile = initialized(id);
        if (request.account() != Account.CASH)
            throw problem(HttpStatus.BAD_REQUEST, "Online payments must be confirmed by the payment provider.");
        checkDate(request.occurredOn(), profile.getOpeningDate());
        BigDecimal amount = money(request.amount(), false);
        var previous = entries.findByBuilding_IdAndRequestKey(id, request.requestKey());
        if (previous.isPresent()) {
            var e = previous.get();
            if (e.getAllocation() == null || !Objects.equals(e.getAllocation().getId(), request.debtId())
                || e.getAccount() != request.account() || e.getAmount().compareTo(amount) != 0
                || !e.getOccurredOn().equals(request.occurredOn()) || !Objects.equals(e.getReference(), clean(request.reference())))
                throw problem(HttpStatus.CONFLICT, "This transaction request has already been used.");
            return;
        }
        var debt = debts.findById(request.debtId()).orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "The debt was not found."));
        if (!Objects.equals(debt.getApartment().getBuilding().getId(), id) || !Objects.equals(debt.getStatement().getBuilding().getId(), id))
            throw problem(HttpStatus.FORBIDDEN, "The debt does not belong to this building.");
        if (!debt.getStatement().isActive()
            || debt.getStatement().getStatus() == com.buildingmanager.commonExpenseStatement.StatementStatus.DRAFT
            || debt.getStatement().getStatus() == com.buildingmanager.commonExpenseStatement.StatementStatus.CLOSED)
            throw problem(HttpStatus.CONFLICT, "The debt has changed. Check the payment history.");
        BigDecimal paid = paid(debt);
        if (debt.getAmount() == null || amount.compareTo(debt.getAmount().subtract(paid)) > 0)
            throw problem(HttpStatus.CONFLICT, "The payment exceeds the remaining debt. Reload the debts.");
        debt.setPaidAmount(paid.add(amount));
        debt.setIsPaid(debt.getPaidAmount().compareTo(debt.getAmount()) >= 0);
        debt.setStatus(Boolean.TRUE.equals(debt.getIsPaid()) ? "PAID" : "PARTIALLY_PAID");
        debt.setPaidDate(request.occurredOn().atStartOfDay());
        debt.setPaymentMethod(com.buildingmanager.payment.PaymentMethod.CASH);
        debt.setPaymentReference(clean(request.reference()));
        String description = debt.getStatement().getCode() + " / " + debt.getApartment().fullApartmentName();
        var entry = entry(building, user, request.requestKey(), Kind.INCOME, request.account(), amount,
            request.occurredOn(), "COMMON_CHARGES", description.substring(0, Math.min(description.length(), 500)), clean(request.reference()));
        entry.setAllocation(debt);
        entry.setPayment(cashPayment(debt, amount, request.occurredOn(), clean(request.reference()), request.requestKey()));
        entry.setIncomeDelta(amount);
        if (request.account() == Account.BANK) entry.setBankDelta(amount); else entry.setCashDelta(amount);
        entries.save(entry);
        refreshStatement(debt.getStatement());
        cashNotifications.confirm(entry.getPayment(), user, Map.of(debt, amount), List.of(debt));
    }

    @Transactional(readOnly = true)
    public List<UnrecordedCash> unrecordedCash(Integer id, Authentication authentication) {
        User actor = user(authentication);
        Building building = readable(id, actor, false);
        if (!canManage(building, actor)) throw problem(HttpStatus.FORBIDDEN, "Only the building manager can change the treasury.");
        var profile = accounts.findById(id).orElse(null);
        if (profile == null || profile.getInitializedAt() == null) return List.of();
        return payments.findUnrecordedCash(id, profile.getInitializedAt()).stream()
            .filter(p -> canImportCash(p, profile))
            .map(p -> new UnrecordedCash(p.getId(), p.getApartment().fullApartmentName(), p.getStatement().getCode(), p.getAmount(), p.getPaymentDate())).toList();
    }

    /** Reconcile only provable single receipts created after treasury initialization; never add old opening money twice. */
    public void importCash(Integer id, Integer paymentId, Authentication authentication) {
        User actor = user(authentication);
        Building building = editable(id, actor);
        var profile = initialized(id);
        var payment = payments.findById(paymentId).orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "The transaction was not found."));
        if (payment.getStatement() == null || !Objects.equals(payment.getStatement().getBuilding().getId(), id))
            throw problem(HttpStatus.FORBIDDEN, "The debt does not belong to this building.");
        if (entries.existsByPayment_Id(paymentId)) return;
        if (!canImportCash(payment, profile)) throw problem(HttpStatus.CONFLICT, "The debt has changed. Check the payment history.");
        UUID key = UUID.nameUUIDFromBytes(("legacy-cash:" + paymentId).getBytes(StandardCharsets.UTF_8));
        payment.setOriginalAmount(payment.getAmount()); payment.setRequestKey(key);
        for (var debt : debts.findByStatement_Id(payment.getStatement().getId())) {
            if (!Objects.equals(debt.getApartment().getId(), payment.getApartment().getId()) || zero(debt.getPaidAmount()).signum() <= 0) continue;
            UUID entryKey = UUID.nameUUIDFromBytes((key + ":allocation:" + debt.getId()).getBytes(StandardCharsets.UTF_8));
            String description = payment.getStatement().getCode() + " / " + debt.getApartment().fullApartmentName();
            var entry = entry(building, actor, entryKey, Kind.INCOME, Account.CASH, debt.getPaidAmount(), payment.getPaymentDate().toLocalDate(),
                "COMMON_CHARGES", description.substring(0, Math.min(500, description.length())), payment.getReferenceNumber());
            entry.setAllocation(debt); entry.setPayment(payment); entry.setCashDelta(debt.getPaidAmount()); entry.setIncomeDelta(debt.getPaidAmount());
            entries.save(entry);
        }
    }

    private boolean canImportCash(com.buildingmanager.payment.Payment p, FinanceAccount profile) {
        if (p.getPaymentMethod() != com.buildingmanager.payment.PaymentMethod.CASH || p.getOriginalAmount() != null
            || p.getAmount() == null || p.getAmount().signum() <= 0 || p.getCreatedDate() == null || p.getCreatedDate().isBefore(profile.getInitializedAt())
            || p.getLastModifiedDate() != null || p.getPaymentDate() == null || p.getPaymentDate().toLocalDate().isBefore(profile.getOpeningDate())
            || p.getPaymentDate().toLocalDate().isAfter(LocalDate.now(treasuryClock)) || p.getApartment() == null || p.getStatement() == null
            || !p.getStatement().isActive() || p.getStatement().getStatus() == com.buildingmanager.commonExpenseStatement.StatementStatus.DRAFT
            || p.getStatement().getStatus() == com.buildingmanager.commonExpenseStatement.StatementStatus.CLOSED
            || payments.countByStatement_IdAndApartment_Id(p.getStatement().getId(), p.getApartment().getId()) != 1) return false;
        var allocations = debts.findByStatement_Id(p.getStatement().getId()).stream()
            .filter(a -> Objects.equals(a.getApartment().getId(), p.getApartment().getId())).toList();
        if (allocations.isEmpty() || allocations.stream().anyMatch(a -> a.getPaidAmount() == null || a.getAmount() == null
            || a.getPaidAmount().signum() < 0 || a.getPaidAmount().compareTo(a.getAmount()) > 0
            || !Objects.equals(a.getApartment().getBuilding().getId(), p.getStatement().getBuilding().getId()) || entries.existsByAllocation_Id(a.getId()))) return false;
        return allocations.stream().map(a -> a.getPaidAmount()).reduce(ZERO, BigDecimal::add).compareTo(p.getAmount()) == 0;
    }

    /** Shared cash settlement for both statement manager screens. No second allocation update elsewhere. */
    public com.buildingmanager.payment.Payment statementReceipt(com.buildingmanager.payment.PaymentRequest request, Authentication authentication) {
        return statementReceipt(request, authentication, LocalDate.now(treasuryClock));
    }

    private com.buildingmanager.payment.Payment statementReceipt(com.buildingmanager.payment.PaymentRequest request, Authentication authentication, LocalDate date) {
        User actor = user(authentication);
        var statement = statements.findById(request.getStatementId()).orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "The debt was not found."));
        Building building = editable(statement.getBuilding().getId(), actor);
        FinanceAccount profile = initialized(building.getId());
        checkDate(date, profile.getOpeningDate());
        if (request.getAmount() == null || !Double.isFinite(request.getAmount()))
            throw problem(HttpStatus.BAD_REQUEST, "Enter a valid amount with up to two decimal places.");
        BigDecimal amount = money(BigDecimal.valueOf(request.getAmount()), false);
        UUID key = request.getRequestKey() == null ? UUID.randomUUID() : request.getRequestKey();
        var previous = payments.findByRequestKey(key);
        if (previous.isPresent()) {
            var p = previous.get();
            BigDecimal original = p.getOriginalAmount() == null ? p.getAmount() : p.getOriginalAmount();
            if (!Objects.equals(p.getStatement().getId(), request.getStatementId()) || original.compareTo(amount) != 0
                || !p.getPaymentDate().toLocalDate().equals(date)
                || p.getPaymentMethod() != com.buildingmanager.payment.PaymentMethod.CASH
                || (request.getApartmentId() != null && (p.getApartment() == null || !Objects.equals(p.getApartment().getId(), request.getApartmentId())))
                || (request.getApartmentId() == null && (p.getUser() == null || !Objects.equals(p.getUser().getId(), request.getUserId())))
                || !Objects.equals(p.getReferenceNumber(), clean(request.getReferenceNumber())))
                throw problem(HttpStatus.CONFLICT, "This transaction request has already been used.");
            return p;
        }
        if (!statement.isActive() || statement.getStatus() == com.buildingmanager.commonExpenseStatement.StatementStatus.DRAFT
            || statement.getStatus() == com.buildingmanager.commonExpenseStatement.StatementStatus.CLOSED)
            throw problem(HttpStatus.CONFLICT, "The debt has changed. Check the payment history.");
        var selected = debts.findByStatement_Id(statement.getId()).stream()
            .filter(a -> request.getApartmentId() != null ? Objects.equals(a.getApartment().getId(), request.getApartmentId())
                : request.getUserId() != null && a.getUser() != null && Objects.equals(a.getUser().getId(), request.getUserId()))
            .sorted(Comparator.comparing(com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation::getId)).toList();
        if (selected.isEmpty()) throw problem(HttpStatus.NOT_FOUND, "The debt was not found.");
        if (selected.stream().anyMatch(a -> !Objects.equals(a.getApartment().getBuilding().getId(), building.getId())))
            throw problem(HttpStatus.FORBIDDEN, "The debt does not belong to this building.");
        BigDecimal remaining = selected.stream().map(a -> zero(a.getAmount()).subtract(paid(a)).max(ZERO)).reduce(ZERO, BigDecimal::add);
        if (amount.compareTo(remaining) > 0) throw problem(HttpStatus.CONFLICT, "The payment exceeds the remaining debt. Reload the debts.");
        var payment = cashPayment(selected.getFirst(), amount, date, clean(request.getReferenceNumber()), key);
        var applied = new LinkedHashMap<com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation, BigDecimal>();
        BigDecimal unallocated = amount;
        for (var debt : selected) {
            BigDecimal part = unallocated.min(zero(debt.getAmount()).subtract(paid(debt)).max(ZERO));
            if (part.signum() <= 0) continue;
            applyCash(debt, part, date, clean(request.getReferenceNumber()));
            applied.put(debt, part);
            String description = statement.getCode() + " / " + debt.getApartment().fullApartmentName();
            UUID entryKey = UUID.nameUUIDFromBytes((key + ":allocation:" + debt.getId()).getBytes(StandardCharsets.UTF_8));
            var entry = entry(building, actor, entryKey, Kind.INCOME, Account.CASH, part, date, "COMMON_CHARGES",
                description.substring(0, Math.min(description.length(),500)), clean(request.getReferenceNumber()));
            entry.setAllocation(debt); entry.setPayment(payment); entry.setCashDelta(part); entry.setIncomeDelta(part);
            entries.save(entry);
            unallocated = unallocated.subtract(part);
        }
        refreshStatement(statement);
        cashNotifications.confirm(payment, actor, applied, selected);
        return payment;
    }

    private com.buildingmanager.payment.Payment cashPayment(com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation debt,
        BigDecimal amount, LocalDate date, String reference, UUID key) {
        var payment = new com.buildingmanager.payment.Payment();
        payment.setStatement(debt.getStatement()); payment.setApartment(debt.getApartment()); payment.setUser(debt.getUser());
        payment.setAmount(amount); payment.setOriginalAmount(amount); payment.setRequestKey(key);
        payment.setPaymentDate(date.atTime(LocalTime.now(treasuryClock)));
        payment.setPaymentMethod(com.buildingmanager.payment.PaymentMethod.CASH); payment.setReferenceNumber(reference);
        return payments.save(payment);
    }

    private void applyCash(com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation debt, BigDecimal amount, LocalDate date, String reference) {
        debt.setPaidAmount(paid(debt).add(amount)); debt.setIsPaid(debt.getPaidAmount().compareTo(debt.getAmount()) >= 0);
        debt.setStatus(Boolean.TRUE.equals(debt.getIsPaid()) ? "PAID" : "PARTIALLY_PAID");
        debt.setPaidDate(date.atTime(LocalTime.now(treasuryClock))); debt.setPaymentMethod(com.buildingmanager.payment.PaymentMethod.CASH);
        debt.setPaymentReference(reference);
    }

    private void refreshStatement(com.buildingmanager.commonExpenseStatement.CommonExpenseStatement statement) {
        boolean allPaid = debts.findByStatement_Id(statement.getId()).stream().allMatch(a -> Boolean.TRUE.equals(a.getIsPaid()));
        statement.setIsPaid(allPaid);
        statement.setStatus(allPaid ? com.buildingmanager.commonExpenseStatement.StatementStatus.PAID : com.buildingmanager.commonExpenseStatement.StatementStatus.ISSUED);
    }

    private BigDecimal paid(com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation debt) {
        return debt.getPaidAmount() != null ? debt.getPaidAmount() : Boolean.TRUE.equals(debt.getIsPaid()) ? zero(debt.getAmount()) : ZERO;
    }

    public void setup(Integer id, SetupRequest request, Authentication authentication) {
        User user = user(authentication);
        Building building = editable(id, user);
        FinanceAccount profile = accounts.findById(id).orElseGet(() -> {
            FinanceAccount fresh = new FinanceAccount(); fresh.setBuilding(building); return fresh;
        });
        if (profile.getInitializedAt() != null) {
            if (request.requestKey().equals(profile.getInitializationKey())) return;
            throw problem(HttpStatus.CONFLICT, "Opening balances have already been recorded.");
        }
        checkDate(request.openingDate(), null);
        BigDecimal bank = money(request.bankBalance(), true), cash = money(request.cashBalance(), true);
        applySettings(profile, request.bankName(), request.beneficiary(), request.iban(), user);
        profile.setOpeningDate(request.openingDate());
        profile.setInitializedAt(LocalDateTime.now(treasuryClock));
        profile.setInitializationKey(request.requestKey());
        accounts.saveAndFlush(profile);
        opening(building, user, request.requestKey(), Account.BANK, bank, request.openingDate());
        opening(building, user, request.requestKey(), Account.CASH, cash, request.openingDate());
    }

    public void settings(Integer id, SettingsRequest request, Authentication authentication) {
        User user = user(authentication);
        editable(id, user);
        FinanceAccount profile = initialized(id);
        if (!Objects.equals(profile.getVersion(), request.version())) {
            throw problem(HttpStatus.CONFLICT, "The settings changed. Reload the page before saving.");
        }
        applySettings(profile, request.bankName(), request.beneficiary(), request.iban(), user);
    }

    public void add(Integer id, EntryRequest request, Authentication authentication) {
        User user = user(authentication);
        Building building = editable(id, user);
        FinanceAccount profile = initialized(id);
        if (!Set.of(Kind.INCOME, Kind.EXPENSE, Kind.TRANSFER).contains(request.kind())) {
            throw problem(HttpStatus.BAD_REQUEST, "Select a valid transaction type.");
        }
        checkDate(request.occurredOn(), profile.getOpeningDate());
        BigDecimal amount = money(request.amount(), false);
        String category = request.kind() == Kind.TRANSFER ? "TRANSFER" : request.category();
        if (request.kind() == Kind.INCOME && "COMMON_CHARGES".equals(category))
            throw problem(HttpStatus.BAD_REQUEST, "Record common-charge payments against a debt.");
        if (request.kind() != Kind.TRANSFER && !CATEGORIES.contains(category)) {
            throw problem(HttpStatus.BAD_REQUEST, "Select a valid transaction category.");
        }
        Optional<TreasuryEntry> previous = entries.findByBuilding_IdAndRequestKey(id, request.requestKey());
        if (previous.isPresent()) {
            TreasuryEntry old = previous.get();
            if (old.getKind() != request.kind() || old.getAccount() != request.account()
                || old.getAmount().compareTo(amount) != 0 || !old.getOccurredOn().equals(request.occurredOn())
                || !old.getDescription().equals(clean(request.description())) || !Objects.equals(old.getReference(), clean(request.reference()))
                || !old.getCategory().equals(category)) {
                throw problem(HttpStatus.CONFLICT, "This transaction request has already been used.");
            }
            return;
        }
        TreasuryEntry entry = entry(building, user, request.requestKey(), request.kind(), request.account(),
            amount, request.occurredOn(), category, clean(request.description()), clean(request.reference()));
        BigDecimal delta = request.kind() == Kind.EXPENSE ? amount.negate() : amount;
        if (request.kind() == Kind.TRANSFER) {
            entry.setBankDelta(request.account() == Account.BANK ? amount.negate() : amount);
            entry.setCashDelta(entry.getBankDelta().negate());
        } else if (request.account() == Account.BANK) entry.setBankDelta(delta);
        else entry.setCashDelta(delta);
        if (request.kind() == Kind.INCOME) entry.setIncomeDelta(amount);
        if (request.kind() == Kind.EXPENSE) entry.setExpenseDelta(amount);
        entries.save(entry);
    }

    public void reverse(Integer id, Long entryId, ReversalRequest request, Authentication authentication) {
        User user = user(authentication);
        Building building = editable(id, user);
        initialized(id);
        TreasuryEntry original = entries.findByIdAndBuilding_Id(entryId, id)
            .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "The transaction was not found."));
        if (original.getKind() == Kind.OPENING || original.getKind() == Kind.REVERSAL) {
            throw problem(HttpStatus.BAD_REQUEST, "Opening balances and reversals cannot be reversed.");
        }
        UUID operation = UUID.randomUUID();
        for (TreasuryEntry part : group(original)) {
            if (entries.existsByReversalOf_Id(part.getId())) continue;
            TreasuryEntry reverse = entry(building, user, UUID.randomUUID(), Kind.REVERSAL, part.getAccount(),
                part.getAmount(), LocalDate.now(treasuryClock), part.getCategory(), clean(request.reason()), part.getReference());
            reverse.setOperationKey(operation);
            reverse.setBankDelta(part.getBankDelta().negate()); reverse.setCashDelta(part.getCashDelta().negate());
            reverse.setIncomeDelta(part.getIncomeDelta().negate()); reverse.setExpenseDelta(part.getExpenseDelta().negate());
            reverse.setReversalOf(part);
            if (part.getAllocation() != null) {
                var debt = part.getAllocation();
                BigDecimal remainingPaid = paid(debt).subtract(part.getAmount());
                if (remainingPaid.signum() < 0) throw problem(HttpStatus.CONFLICT, "The debt has changed. Check the payment history.");
                debt.setPaidAmount(remainingPaid); debt.setIsPaid(remainingPaid.compareTo(debt.getAmount()) >= 0);
                debt.setStatus(Boolean.TRUE.equals(debt.getIsPaid()) ? "PAID" : remainingPaid.signum() > 0 ? "PARTIALLY_PAID" : "UNPAID");
                if (remainingPaid.signum() == 0) { debt.setPaidDate(null); debt.setPaymentReference(null); debt.setPaymentMethod(null); }
                reverse.setAllocation(debt); refreshStatement(debt.getStatement());
            }
            if (part.getPayment() != null) {
                var payment = part.getPayment();
                BigDecimal net = payment.getAmount().subtract(part.getAmount());
                if (net.signum() < 0) throw problem(HttpStatus.CONFLICT, "The debt has changed. Check the payment history.");
                payment.setAmount(net); reverse.setPayment(payment);
            }
            reverse.setExpenseStatementId(part.getExpenseStatementId()); reverse.setExpenseItemId(part.getExpenseItemId());
            reverse.setReceiptId(part.getReceiptId()); reverse.setReceiptName(part.getReceiptName());
            entries.save(reverse);
        }
    }

    private List<TreasuryEntry> group(TreasuryEntry e) {
        List<TreasuryEntry> rows;
        if (e.getKind() == Kind.INCOME && e.getPayment() != null)
            rows = entries.findByPayment_IdAndKindOrderByIdAsc(e.getPayment().getId(), Kind.INCOME);
        else if (e.getOperationKey() != null) rows = entries.findByBuilding_IdAndOperationKeyOrderByIdAsc(e.getBuilding().getId(), e.getOperationKey());
        else rows = List.of(e);
        return rows.isEmpty() ? List.of(e) : rows;
    }

    private void opening(Building building, User user, UUID key, Account account, BigDecimal amount, LocalDate date) {
        UUID unique = UUID.nameUUIDFromBytes((key.toString() + ":" + account.name()).getBytes(StandardCharsets.UTF_8));
        TreasuryEntry entry = entry(building, user, unique, Kind.OPENING, account, amount, date, "OPENING", "Opening balance", null);
        if (account == Account.BANK) entry.setBankDelta(amount); else entry.setCashDelta(amount);
        entries.save(entry);
    }

    private TreasuryEntry entry(Building building, User user, UUID key, Kind kind, Account account,
        BigDecimal amount, LocalDate date, String category, String description, String reference) {
        TreasuryEntry e = new TreasuryEntry();
        e.setBuilding(building); e.setRequestKey(key); e.setKind(kind); e.setAccount(account);
        e.setAmount(amount); e.setBankDelta(ZERO); e.setCashDelta(ZERO); e.setIncomeDelta(ZERO); e.setExpenseDelta(ZERO);
        e.setOccurredOn(date); e.setCategory(category); e.setDescription(description); e.setReference(reference);
        e.setCreatedAt(LocalDateTime.now(treasuryClock)); e.setCreatedBy(user.getId());
        String name = ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).trim();
        e.setCreatedByName(name.isBlank() ? "Manager" : name);
        return e;
    }

    EntryView view(TreasuryEntry e) {
        List<TreasuryEntry> rows = group(e);
        BigDecimal amount = rows.stream().map(TreasuryEntry::getAmount).reduce(ZERO, BigDecimal::add);
        BigDecimal bank = rows.stream().map(TreasuryEntry::getBankDelta).reduce(ZERO, BigDecimal::add);
        BigDecimal cash = rows.stream().map(TreasuryEntry::getCashDelta).reduce(ZERO, BigDecimal::add);
        var parts = rows.stream().filter(r -> r.getAllocation() != null).map(r -> {
            var debt = r.getAllocation(); var item = debt.getItem();
            return new AllocationPart(debt.getId(), item == null || item.getCategory() == null ? r.getCategory() : item.getCategory().name(),
                item == null ? r.getDescription() : item.getDescriptionItem(), r.getAmount());
        }).toList();
        return new EntryView(e.getId(), e.getKind(), e.getAccount(), amount, bank, cash,
            e.getCategory(), e.getDescription(), e.getReference(), e.getOccurredOn(), e.getCreatedAt(), e.getCreatedByName(),
            e.getReversalOf() == null ? null : e.getReversalOf().getId(), rows.stream().allMatch(r -> r.getReversal() != null),
            parts.size() == 1 ? parts.getFirst().debtId() : null, e.getPayment() == null ? null : e.getPayment().getId(), parts,
            e.getReceiptId(), e.getReceiptName(), e.getExpenseStatementId());
    }

    public Building authorizeRead(Integer id, Authentication authentication) { return readable(id, user(authentication), false); }
    public void authorizeManagerRead(Integer id, Authentication authentication) {
        User actor=user(authentication); if(!canManage(readable(id,actor,false),actor)) throw problem(HttpStatus.FORBIDDEN,"Only the building manager can change the treasury.");
    }
    public Building authorizeManager(Integer id, Authentication authentication) { return editable(id, user(authentication)); }
    public Building requireInitializedManager(Integer id, Authentication authentication) {
        Building building = editable(id, user(authentication)); initialized(id); return building;
    }

    public void prepareStatementIssue(com.buildingmanager.commonExpenseStatement.CommonExpenseStatement statement, Authentication auth) {
        Building building = requireInitializedManager(statement.getBuilding().getId(), auth);
        statement.setBuilding(building);
        Account fallback=statement.getExpenseAccount()==null ? Account.CASH : statement.getExpenseAccount();
        for(var item:statement.getItems()) {
            if(item.getExpenseAccount()==null) item.setExpenseAccount(fallback);
            if(item.getCategory()==null) throw problem(HttpStatus.BAD_REQUEST,"Select a valid transaction category.");
            money(item.getPrice(),true);
        }
    }
    public void recordStatementExpenses(com.buildingmanager.commonExpenseStatement.CommonExpenseStatement statement, Authentication auth) {
        Building building = requireInitializedManager(statement.getBuilding().getId(), auth); User actor=user(auth);
        if(statement.getStatus()==com.buildingmanager.commonExpenseStatement.StatementStatus.DRAFT)return;
        for(var item:statement.getItems()) {
            BigDecimal amount=money(item.getPrice(),true);
            if(amount.signum()==0 || entries.existsByExpenseItemIdAndKind(item.getId(),Kind.EXPENSE))continue;
            UUID key=UUID.nameUUIDFromBytes(("statement-expense:"+item.getId()).getBytes(StandardCharsets.UTF_8));
            String description=statement.getCode()+" / "+(item.getDescriptionItem()==null?item.getCategory().name():item.getDescriptionItem());
            Account account=item.getExpenseAccount()!=null ? item.getExpenseAccount() : statement.getExpenseAccount()!=null ? statement.getExpenseAccount() : Account.CASH;
            var e=entry(building,actor,key,Kind.EXPENSE,account,amount,LocalDate.now(treasuryClock),item.getCategory().name(),description.substring(0,Math.min(500,description.length())),statement.getCode());
            e.setExpenseItemId(item.getId());e.setExpenseStatementId(statement.getId());e.setExpenseDelta(amount);
            if(account==Account.BANK)e.setBankDelta(amount.negate());else e.setCashDelta(amount.negate());
            if(item.getReceipt()!=null){e.setReceiptId(item.getReceipt().getId());e.setReceiptName(item.getReceipt().getOriginalName());}
            entries.save(e);
        }
    }
    public void assertStatementCanDelete(com.buildingmanager.commonExpenseStatement.CommonExpenseStatement statement,Authentication auth) {
        authorizeManager(statement.getBuilding().getId(),auth);
        if(entries.findByExpenseStatementIdAndKind(statement.getId(),Kind.EXPENSE).stream().anyMatch(e->!entries.existsByReversalOf_Id(e.getId())))
            throw problem(HttpStatus.CONFLICT,"Reverse the recorded expenses before deleting this statement.");
    }

    private void applySettings(FinanceAccount profile, String bank, String beneficiary, String iban, User user) {
        String normalized = iban == null ? null : iban.replaceAll("\s", "").toUpperCase(Locale.ROOT);
        if (normalized != null && !normalized.isEmpty() && !validIban(normalized)) {
            throw problem(HttpStatus.BAD_REQUEST, "Enter a valid IBAN.");
        }
        if (normalized != null && !normalized.isEmpty() && (beneficiary == null || beneficiary.isBlank())) {
            throw problem(HttpStatus.BAD_REQUEST, "Enter the account beneficiary.");
        }
        profile.setReserveTarget(ZERO); // Legacy column retained for existing databases; no reserve feature in the API.
        profile.setBankName(clean(bank)); profile.setBeneficiary(clean(beneficiary)); profile.setIban(clean(normalized));
        profile.setUpdatedAt(LocalDateTime.now(treasuryClock)); profile.setUpdatedBy(user.getId());
    }

    static boolean validIban(String iban) {
        if (!iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}")) return false;
        Map<String, Integer> lengths = Map.ofEntries(Map.entry("GR",27),Map.entry("DE",22),Map.entry("FR",27),
            Map.entry("ES",24),Map.entry("IL",23),Map.entry("GB",22),Map.entry("CY",28),Map.entry("IT",27),
            Map.entry("NL",18),Map.entry("BE",16),Map.entry("AT",20),Map.entry("IE",22),Map.entry("PT",25),
            Map.entry("LU",20),Map.entry("CH",21),Map.entry("PL",28),Map.entry("RO",24),Map.entry("BG",22));
        if (lengths.containsKey(iban.substring(0,2)) && iban.length() != lengths.get(iban.substring(0,2))) return false;
        String shifted = iban.substring(4) + iban.substring(0,4);
        int remainder = 0;
        for (char c : shifted.toCharArray()) {
            int value = Character.isDigit(c) ? c - '0' : c - 'A' + 10;
            remainder = (remainder * (value < 10 ? 10 : 100) + value) % 97;
        }
        return remainder == 1;
    }

    private Building readable(Integer id, User user, boolean lock) {
        Building b = (lock ? buildings.findForTreasuryUpdate(id) : buildings.findById(id))
            .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "The building was not found."));
        boolean companyMember = b.getCompany() != null && user.getCompany() != null
            && Objects.equals(b.getCompany().getId(), user.getCompany().getId());
        boolean member = b.getMembers() != null && b.getMembers().stream().anyMatch(m -> m.getRemovedAt() == null
            && m.getStatus() == com.buildingmanager.buildingMember.BuildingMemberStatus.JOINED && sameUser(m.getUser(), user));
        boolean apartmentMember = b.getApartments() != null && b.getApartments().stream()
            .anyMatch(a -> sameUser(a.getOwner(), user) || sameUser(a.getResident(), user));
        if (!canManage(b, user) && !companyMember && !member && !apartmentMember) {
            throw problem(HttpStatus.FORBIDDEN, "You do not have access to this building.");
        }
        return b;
    }

    private Building editable(Integer id, User user) {
        Building building = readable(id, user, true);
        if (!canManage(building, user)) throw problem(HttpStatus.FORBIDDEN, "Only the building manager can change the treasury.");
        return building;
    }

    private boolean canManage(Building b, User u) {
        if (isAdmin(u) || sameUser(b.getManager(), u) || sameUser(b.getPropertyManager(), u)) return true;
        return b.getCompany() != null && (sameUser(b.getCompany().getPropertyManager(), u)
            || (role(u).equals("PROPERTYMANAGER") && u.getCompany() != null && Objects.equals(b.getCompany().getId(), u.getCompany().getId())));
    }

    private boolean isAdmin(User user) { return role(user).equals("ADMIN"); }
    private String role(User user) {
        return user.getRole() == null || user.getRole().getName() == null ? "" : user.getRole().getName().replace("ROLE_", "").replace("_", "").toUpperCase(Locale.ROOT);
    }
    private boolean sameUser(User a, User b) { return a != null && a.getId() != null && Objects.equals(a.getId(), b.getId()); }
    private User user(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof User user) || user.getId() == null)
            throw problem(HttpStatus.UNAUTHORIZED, "Please sign in again.");
        return user;
    }
    private FinanceAccount initialized(Integer id) {
        FinanceAccount profile = accounts.findById(id).orElse(null);
        if (profile == null || profile.getInitializedAt() == null) throw problem(HttpStatus.CONFLICT, "Record the opening balances first.");
        return profile;
    }
    private void checkDate(LocalDate date, LocalDate opening) {
        if (date == null || date.isAfter(LocalDate.now(treasuryClock)) || (opening != null && date.isBefore(opening)))
            throw problem(HttpStatus.BAD_REQUEST, "The date must be between the opening date and today.");
    }
    private BigDecimal money(BigDecimal value, boolean allowZero) {
        if (value == null || value.signum() < 0 || (!allowZero && value.signum() == 0) || value.compareTo(new BigDecimal("9999999999.99")) > 0)
            throw problem(HttpStatus.BAD_REQUEST, "Enter a valid amount with up to two decimal places.");
        try { return value.setScale(2, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException e) { throw problem(HttpStatus.BAD_REQUEST, "Enter a valid amount with up to two decimal places."); }
    }
    private BigDecimal zero(BigDecimal value) { return value == null ? ZERO : value; }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private ResponseStatusException problem(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
