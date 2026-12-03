package com.buildingmanager.commonExpenseStatement;

import com.buildingmanager.apartment.Apartment;
import com.buildingmanager.apartment.ApartmentRepository;
import com.buildingmanager.building.Building;
import com.buildingmanager.building.BuildingRepository;
import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation;
import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocationRepository;
import com.buildingmanager.commonExpenseItem.CommonExpenseItem;
import com.buildingmanager.commonExpenseItem.ExpenseCategory;
import com.buildingmanager.audit.AuditAction;
import com.buildingmanager.audit.Auditable;
import com.buildingmanager.email.EmailService;
import com.buildingmanager.notification.NotificationService;
import com.buildingmanager.notificationPreference.NotificationPreferenceService;
import com.buildingmanager.user.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.Comparator;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
@Slf4j
public class CommonExpenseStatementService {

    private final CommonExpenseStatementRepository commonExpenseStatementRepository;
    private final ApartmentRepository apartmentRepository;
    private final CommonExpenseAllocationRepository commonExpenseAllocationRepository;
    private final NotificationService notificationService;
    private final BuildingRepository buildingRepository;
    private final ObjectMapper objectMapper;
    private final NotificationPreferenceService notificationPreferenceService;
    private final EmailService emailService;
    private final StatementPdfService statementPdfService;
    private final com.buildingmanager.finance.TreasuryService treasuryService;
    private final com.buildingmanager.expenseReceipt.ExpenseReceiptService receiptService;
    private org.springframework.security.core.Authentication authentication(){return org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();}

    private static BigDecimal bd(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal pct100(BigDecimal percent) {
        // 15 -> 0.15
        return bd(percent).divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP);
    }

    private static BigDecimal milli(Double mills) {
        // 125 -> 0.125 (χιλιοστά)
        return mills == null
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(mills).divide(BigDecimal.valueOf(1000), 10, RoundingMode.HALF_UP);
    }

    private static BigDecimal s2(BigDecimal v) {
        return bd(v).setScale(2, RoundingMode.HALF_UP);
    }

    // Δείκτης του διαμερίσματος με το μεγαλύτερο κλασματικό υπόλοιπο
    private static int indexOfLargestFraction(BigDecimal[] fractions) {
        int idx = 0;
        for (int i = 1; i < fractions.length; i++) {
            if (fractions[i].compareTo(fractions[idx]) > 0) {
                idx = i;
            }
        }
        return idx;
    }


    @Transactional
    @Auditable(action = AuditAction.CREATE)
    public CommonExpenseStatement createAndSend(CommonExpenseStatement statement) {

        treasuryService.prepareStatementIssue(statement, authentication());
        String fingerprint=issueFingerprint(statement);
        if(statement.getIssueRequestKey()!=null){
            var previous=commonExpenseStatementRepository.findByIssueRequestKey(statement.getIssueRequestKey());
            if(previous.isPresent()){
                if(!java.util.Objects.equals(previous.get().getIssueFingerprint(),fingerprint))
                    throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"This issue request has already been used with different details.");
                return previous.get();
            }
        }
        statement.setIssueFingerprint(fingerprint);
        receiptService.bind(statement);
        if (statement.getId() != null || statement.getItems().stream().anyMatch(i -> i.getId() != null)) {
            throw new IllegalArgumentException("Creation requires a new statement and new items without IDs.");
        }
        statement.setStatus(StatementStatus.ISSUED);

        // 1) buildingId
        Integer buildingId = statement.getBuilding().getId();

        // 2) totals
        BigDecimal subTotal = statement.getItems().stream()
                .map(i -> bd(i.getPrice()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal discount = subTotal.multiply(pct100(statement.getDiscountPercent()));
        BigDecimal taxed    = subTotal.subtract(discount).multiply(pct100(statement.getTaxPercent()));
        BigDecimal total    = subTotal.subtract(discount).add(taxed);

        // Κλειδώνουμε 2 δεκαδικά πριν το save
        statement.setSubTotal(s2(subTotal));
        statement.setTotal(s2(total));

        // 3) sequenceNumber
        Integer maxSeq = commonExpenseStatementRepository.findMaxSequenceByBuilding(buildingId);
        int nextSeq = (maxSeq == null) ? 1 : maxSeq + 1;
        statement.setSequenceNumber(nextSeq);

        // 4) link items
        statement.getItems().forEach(i -> i.setStatement(statement));

        // 5) status
        if (statement.getStatus() == null) {
            statement.setStatus(StatementStatus.ISSUED);
        }

        // 7) apartments
        List<Apartment> apartments = apartmentRepository.findAllByBuilding_Id(buildingId);
        Set<Integer> apartmentIds = new HashSet<>();
        apartments.forEach(a -> apartmentIds.add(a.getId()));
        for (CommonExpenseItem item : statement.getItems()) {
            if (item.getCategory() == ExpenseCategory.SPECIAL) {
                List<Integer> selected = item.getSelectedApartmentIds();
                if (selected == null || selected.isEmpty() || selected.stream().anyMatch(java.util.Objects::isNull)
                        || new HashSet<>(selected).size() != selected.size() || !apartmentIds.containsAll(selected)) {
                    throw new IllegalArgumentException("SPECIAL expenses require distinct apartment IDs belonging to the statement building.");
                }
                if (item.getPrice() == null || item.getPrice().signum() < 0
                        || item.getPrice().stripTrailingZeros().scale() > 2) {
                    throw new IllegalArgumentException("SPECIAL expense price must be non-negative and have at most two decimal places.");
                }
            }
        }

        // 7b) Έλεγχος χιλιοστών: το άθροισμα των commonPercent πρέπει να είναι 1000
        BigDecimal sumCommonPercent = apartments.stream()
                .map(a -> a.getCommonPercent() == null ? BigDecimal.ZERO : BigDecimal.valueOf(a.getCommonPercent()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (sumCommonPercent.compareTo(new BigDecimal("1000")) != 0) {
            throw new IllegalStateException(
                    "Τα χιλιοστά της πολυκατοικίας δεν είναι σωστά μοιρασμένα "
                            + "(άθροισμα: " + sumCommonPercent.stripTrailingZeros().toPlainString() + " / 1000). "
                            + "Μοιράστε ισόποσα τα υπόλοιπα χιλιοστά και δοκιμάστε ξανά."
            );
        }

        CommonExpenseStatement saved = commonExpenseStatementRepository.save(statement);

        // 8) allocations
        for (CommonExpenseItem item : saved.getItems()) {
            BigDecimal itemTotal = bd(item.getPrice());
            List<Apartment> itemApartments = item.getCategory() == ExpenseCategory.SPECIAL
                    ? apartments.stream().filter(a -> item.getSelectedApartmentIds().contains(a.getId()))
                            .sorted(Comparator.comparing(Apartment::getId)).toList()
                    : apartments;
            int n = itemApartments.size();

            boolean proportional = switch (item.getCategory()) {
                case COMMON, ELEVATOR, HEATING -> true;
                default -> false;
            };

            // Ακριβείς μερίδες (πριν τη στρογγυλοποίηση)
            BigDecimal[] exactShares = new BigDecimal[n];
            // Μερίδες κλειδωμένες στα 2 δεκαδικά (προς τα κάτω)
            BigDecimal[] shares = new BigDecimal[n];
            // Κλασματικά υπόλοιπα για τη μέθοδο μεγαλύτερου υπολοίπου
            BigDecimal[] fractions = new BigDecimal[n];

            BigDecimal flooredSum = BigDecimal.ZERO;

            for (int idx = 0; idx < n; idx++) {
                Apartment apt = itemApartments.get(idx);

                BigDecimal exact;
                if (proportional) {
                    BigDecimal mills = switch (item.getCategory()) {
                        case COMMON -> milli(apt.getCommonPercent());
                        case ELEVATOR -> milli(apt.getElevatorPercent());
                        default -> milli(apt.getHeatingPercent());
                    };
                    exact = itemTotal.multiply(mills);
                } else {
                    // EQUAL / OTHER / SPECIAL / OWNERS / BOILER
                    exact = itemTotal.divide(BigDecimal.valueOf(n), 10, RoundingMode.HALF_UP);
                }

                exactShares[idx] = exact;
                shares[idx] = exact.setScale(2, RoundingMode.DOWN);
                fractions[idx] = exact.subtract(shares[idx]);
                flooredSum = flooredSum.add(shares[idx]);
            }

            // Υπόλοιπο: ό,τι λείπει ώστε το άθροισμα να ισούται ακριβώς με το itemTotal
            BigDecimal leftover = itemTotal.subtract(flooredSum);
            int extraCents = leftover.movePointRight(2).intValue(); // πόσα +0.01

            // Δίνουμε +0.01 στα διαμερίσματα με το μεγαλύτερο κλασματικό υπόλοιπο
            for (int c = 0; c < extraCents; c++) {
                int target = indexOfLargestFraction(fractions);
                shares[target] = shares[target].add(BigDecimal.valueOf(0.01));
                fractions[target] = BigDecimal.ZERO; // δεν το ξαναπαίρνουμε
            }

            for (int idx = 0; idx < n; idx++) {
                Apartment apt = itemApartments.get(idx);
                BigDecimal share = shares[idx];

                CommonExpenseAllocation allocation = CommonExpenseAllocation.builder()
                        .statement(saved)
                        .item(item)
                        .apartment(apt)
                        .commonPercent(apt.getCommonPercent())
                        .elevatorPercent(apt.getElevatorPercent())
                        .heatingPercent(apt.getHeatingPercent())
                        .amount(share)
                        .paidAmount(BigDecimal.ZERO)
                        .isPaid(false)
                        .status("UNPAID")
                        .build();

                // ποιος πληρώνει
                if (apt.getResident() != null) {
                    allocation.setUser(item.getCategory() == ExpenseCategory.OWNERS ? apt.getOwner() : apt.getResident());
                } else {
                    allocation.setUser(apt.getOwner());
                }

                commonExpenseAllocationRepository.save(allocation);
            }
        }


        treasuryService.recordStatementExpenses(saved, authentication());

        // 9) Notifications ΜΙΑ φορά σε όλους τους χρήστες
        Building building = buildingRepository.findById(buildingId)
                .orElseThrow(() -> new RuntimeException("Building not found"));

        Set<User> receivers = new HashSet<>();
        for (Apartment a : apartments) {
            if (a.getOwner() != null) receivers.add(a.getOwner());
            if (a.getResident() != null) receivers.add(a.getResident());
        }
        if (building.getManager() != null) receivers.add(building.getManager());

        String payload;
        try {
            payload = objectMapper.writeValueAsString(Map.of(
                    "buildingId", buildingId,
                    "statementId", saved.getId(),
                    "code", saved.getCode(),
                    "month", saved.getMonth(),
                    "tab", "invoice"
            ));
        } catch (Exception e) {
            payload = null;
        }

        String message = "Εκδόθηκε νέο παραστατικό: " + saved.getCode() + " (" + saved.getMonth() + ")";

        for (User user : receivers) {
            var prefs = notificationPreferenceService.getPreferencesForUser(user.getId());

            if (Boolean.TRUE.equals(prefs.getAppForStatementIssued())) {
                notificationService.create(user, "NEW_STATEMENT", message, payload);
            }

            if (Boolean.TRUE.equals(prefs.getEmailForStatementIssued()) && user.getEmail() != null) {
                try {
                    emailService.sendNotificationEmail(
                            user.getEmail(),
                            user.getFullName(),
                            "Νέο παραστατικό κοινοχρήστων",
                            message
                    );
                } catch (MessagingException e) {
                    log.warn("Αποτυχία αποστολής email για το νέο παραστατικό: {}", user.getEmail());
                }
            }
        }

        statementPdfService.regenerateAllPdfs(saved);
        return saved;
    }



    @Transactional
    @Auditable(action = AuditAction.CREATE, description = "Saved draft statement")
    public CommonExpenseStatement saveDraft(CommonExpenseStatement statement) {
        if (statement.getId() != null || statement.getItems().stream().anyMatch(i -> i.getId() != null)) {
            throw new IllegalArgumentException("Creation requires a new statement and new items without IDs.");
        }
        treasuryService.authorizeManagerRead(statement.getBuilding().getId(),authentication());
        receiptService.bind(statement);
        statement.setIssueRequestKey(null);
        Integer buildingId = statement.getBuilding().getId();

        // Υπολογισμός sequence
        Integer maxSeq = commonExpenseStatementRepository.findMaxSequenceByBuilding(buildingId);
        int nextSeq = (maxSeq == null) ? 1 : maxSeq + 1;
        statement.setSequenceNumber(nextSeq);

        // Υπολογισμός συνολικών ποσών
        BigDecimal subTotal = statement.getItems().stream()
                .map(i -> bd(i.getPrice()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal discountPercent = bd(statement.getDiscountPercent());
        BigDecimal taxPercent = bd(statement.getTaxPercent());

        BigDecimal discount = subTotal
                .multiply(discountPercent)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        BigDecimal taxed = subTotal.subtract(discount)
                .multiply(taxPercent)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        BigDecimal total = subTotal.subtract(discount).add(taxed);

        statement.setSubTotal(s2(subTotal));
        statement.setTotal(s2(total));

        // Status = DRAFT
        statement.setStatus(StatementStatus.DRAFT);

        // Συνδέουμε items
        statement.getItems().forEach(i -> i.setStatement(statement));
        statement.setStatus(StatementStatus.DRAFT);
        return commonExpenseStatementRepository.save(statement);
    }

    public List<CommonExpenseStatement> getAll() {
        return commonExpenseStatementRepository.findAll();
    }
    public List<CommonExpenseStatement> getAllActive() {
        return commonExpenseStatementRepository.getAllActive();
    }

    public CommonExpenseStatement getById(Integer id) {
        return commonExpenseStatementRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Δεν βρέθηκε κατάσταση με id " + id));
    }

    @Transactional
    public ResponseEntity<Resource> downloadPdf(Integer id) {
        CommonExpenseStatement statement = commonExpenseStatementRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Δεν βρέθηκε κατάσταση με id " + id));

        statementPdfService.regeneratePdf(statement);
        Path pdfPath = statementPdfService.ensurePdfExists(statement);

        try {
            InputStream stream = Files.newInputStream(pdfPath);
            String filename = "statement_" + (statement.getCode() == null ? id : statement.getCode()) + ".pdf";
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                    .body(new InputStreamResource(stream));
        } catch (IOException exception) {
            throw new RuntimeException("Αποτυχία ανάγνωσης του PDF κοινοχρήστων.", exception);
        }
    }

    @Transactional
    public ResponseEntity<Resource> downloadApartmentPdf(Integer statementId, Integer apartmentId) {
        CommonExpenseStatement statement = commonExpenseStatementRepository.findById(statementId)
                .orElseThrow(() -> new RuntimeException("Δεν βρέθηκε κατάσταση με id " + statementId));

        statementPdfService.regenerateApartmentPdf(statement, apartmentId);
        Path pdfPath = statementPdfService.ensureApartmentPdfExists(statement, apartmentId);

        try {
            InputStream stream = Files.newInputStream(pdfPath);
            String filename = "statement_" + (statement.getCode() == null ? statementId : statement.getCode()) + "_apartment_" + apartmentId + ".pdf";
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                    .body(new InputStreamResource(stream));
        } catch (IOException exception) {
            throw new RuntimeException("Αποτυχία ανάγνωσης του PDF διαμερίσματος.", exception);
        }
    }

    public List<CommonExpenseStatementDTO> getStatementsByBuilding(Integer buildingId) {
        List<CommonExpenseStatement> statements = commonExpenseStatementRepository.findByBuildingIdOrderByStartDateDesc(buildingId);
        LocalDateTime now = LocalDateTime.now();

        return statements.stream().map(s -> {

            Boolean isPaid = s.getIsPaid() != null ? s.getIsPaid() : false;

            if (!isPaid && s.getEndDate() != null
                    && s.getEndDate().isBefore(now)
                    && s.getStatus() == StatementStatus.ISSUED) {
                s.setStatus(StatementStatus.EXPIRED);
                commonExpenseStatementRepository.save(s);
            } else if (Boolean.TRUE.equals(isPaid) && s.getStatus() != StatementStatus.PAID) {
                s.setStatus(StatementStatus.PAID);
                commonExpenseStatementRepository.save(s);
            }

            boolean hasPayments = commonExpenseAllocationRepository.hasAnyPaymentForStatement(s.getId());

            CommonExpenseStatementDTO dto = CommonExpenseStatementMapper.toDTO(s);
            dto.setHasPayments(hasPayments);
            return dto;

        }).toList();
    }

    public List<CommonExpenseStatementDTO> getActiveStatementsByBuildingDTO(Integer buildingId) {
        return commonExpenseStatementRepository.findActiveByBuildingId(buildingId)
                .stream()
                .map(s -> {
                    boolean hasPayments = commonExpenseAllocationRepository.hasAnyPaymentForStatement(s.getId());
                    CommonExpenseStatementDTO dto = CommonExpenseStatementMapper.toDTO(s);
                    dto.setHasPayments(hasPayments);
                    return dto;
                }).toList();
    }

    @Transactional
    @Auditable(action = AuditAction.DELETE)
    public void delete(Integer id) {
        if (commonExpenseAllocationRepository.hasAnyPaymentForStatement(id)) {
            throw new IllegalStateException("Δεν επιτρέπεται επεξεργασία/διαγραφή μετά από πληρωμή.");
        }

        CommonExpenseStatement statement = commonExpenseStatementRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Δεν βρέθηκε statement με ID: " + id));

        treasuryService.assertStatementCanDelete(statement, authentication());
        boolean hasAllocations = statement.getItems().stream()
                .anyMatch(item -> item.getAllocations() != null && !item.getAllocations().isEmpty());

        if (statement.getStatus() == StatementStatus.DRAFT && !hasAllocations) {
            statementPdfService.deleteAllPdfs(statement);
            commonExpenseStatementRepository.delete(statement);
            log.info("Hard delete statement id={}", id);
        } else {
            statementPdfService.deleteAllPdfs(statement);
            commonExpenseStatementRepository.delete(statement);
            log.info("Soft delete statement id={}", id);
        }
    }



    public String generateNextCode(Integer buildingId) {
        // Βρίσκουμε το max sequence του συγκεκριμένου building
        Integer maxSeq = commonExpenseStatementRepository.findMaxSequenceByBuilding(buildingId);
        int nextSeq = (maxSeq == null) ? 1 : maxSeq + 1;

        // Παίρνουμε την ημερομηνία σε μορφή YYYYMMDD
        String datePart = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);

        // Building id padded σε 6 ψηφία
        String buildingPart = String.format("%06d", buildingId);

        // Sequence padded σε 6 ψηφία
        String seqPart = String.format("%06d", nextSeq);

        // Τελικός κωδικός
        return String.format("%s-%s-%s", datePart, buildingPart, seqPart);
    }

    @Auditable(action = AuditAction.UPDATE)
    @Transactional
    public CommonExpenseStatementDTO updateStatement(Integer id, CommonExpenseStatementDTO dto) {
        if (commonExpenseAllocationRepository.hasAnyPaymentForStatement(id)) {
            throw new IllegalStateException("Δεν επιτρέπεται επεξεργασία/διαγραφή μετά από πληρωμή.");
        }

        CommonExpenseStatement entity = commonExpenseStatementRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Δεν βρέθηκε statement με id " + id));

        if (entity.getStatus() != StatementStatus.DRAFT
                || (entity.getAllocations() != null && !entity.getAllocations().isEmpty())
                || entity.getItems().stream().anyMatch(i -> i.getAllocations() != null && !i.getAllocations().isEmpty())) {
            throw new IllegalStateException("Only drafts without allocations can be edited.");
        }

        treasuryService.authorizeManagerRead(entity.getBuilding().getId(),authentication());
        entity.setExpenseAccount(dto.getExpenseAccount());
        entity.setCode(dto.getCode());
        entity.setType(dto.getType());
        entity.setMonth(dto.getMonth());
        entity.setStartDate(dto.getStartDate());
        entity.setEndDate(dto.getEndDate());
        entity.setDiscountPercent(dto.getDiscountPercent());
        entity.setTaxPercent(dto.getTaxPercent());
        entity.setDescription(dto.getDescription());

        // Καθαρίζουμε τα items και ξαναβάζουμε
        entity.getItems().clear();
        dto.getItems().forEach(itemDto -> {
            CommonExpenseItem item = new CommonExpenseItem();
            item.setCategory(ExpenseCategory.valueOf(itemDto.getCategory()));
            item.setDescriptionItem(itemDto.getDescriptionItem());
            item.setPrice(itemDto.getPrice());
            item.setSelectedApartmentIds(itemDto.getSelectedApartmentIds() == null
                    ? new ArrayList<>() : new ArrayList<>(itemDto.getSelectedApartmentIds()));
            item.setExpenseAccount(itemDto.getExpenseAccount()!=null ? itemDto.getExpenseAccount() : dto.getExpenseAccount()!=null ? dto.getExpenseAccount() : com.buildingmanager.finance.TreasuryModels.Account.CASH);
            item.setReceipt(CommonExpenseStatementMapper.receipt(itemDto.getReceiptId()));
            item.setStatement(entity);
            entity.getItems().add(item);
        });

        receiptService.bind(entity);
        // Υπολογισμός συνόλων
        BigDecimal subTotal = entity.getItems().stream()
                .map(i -> bd(i.getPrice()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal discountPercent = bd(entity.getDiscountPercent());
        BigDecimal taxPercent = bd(entity.getTaxPercent());

        BigDecimal discount = subTotal
                .multiply(discountPercent)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        BigDecimal taxed = subTotal.subtract(discount)
                .multiply(taxPercent)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        BigDecimal total = subTotal.subtract(discount).add(taxed);

        entity.setSubTotal(s2(subTotal));
        entity.setTotal(s2(total));


        // αποθήκευση
        CommonExpenseStatement saved = commonExpenseStatementRepository.save(entity);

        if (saved.getStatus() != StatementStatus.DRAFT) {
            statementPdfService.regenerateAllPdfs(saved);
        }

        // Επιστρέφουμε DTO
        return CommonExpenseStatementMapper.toDTO(saved);
    }



    private String issueFingerprint(CommonExpenseStatement statement){
        try{
            List<Object> values=new ArrayList<>();
            values.add(statement.getBuilding().getId());values.add(statement.getExpenseAccount());values.add(statement.getCode());
            values.add(statement.getType());values.add(statement.getMonth());values.add(String.valueOf(statement.getStartDate()));values.add(String.valueOf(statement.getEndDate()));
            values.add(statement.getDiscountPercent());values.add(statement.getTaxPercent());values.add(statement.getDescription());
            for(var item:statement.getItems())values.add(java.util.Arrays.asList(item.getCategory(),item.getDescriptionItem(),s2(item.getPrice()).toPlainString(),item.getExpenseAccount(),
                item.getReceipt()==null?null:item.getReceipt().getId(),item.getSelectedApartmentIds()==null?List.of():item.getSelectedApartmentIds().stream().sorted(Comparator.nullsFirst(Comparator.naturalOrder())).toList()));
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(objectMapper.writeValueAsBytes(values)));
        }catch(java.security.NoSuchAlgorithmException|java.io.IOException ex){throw new IllegalStateException("Could not validate the issue request",ex);}
    }

}
