package com.buildingmanager.finance;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import static com.buildingmanager.finance.TreasuryModels.*;

@RestController
@RequestMapping("/finance")
@RequiredArgsConstructor
public class TreasuryController {
    private final TreasuryService service;

    @GetMapping("/buildings")
    public List<BuildingOption> buildings(Authentication authentication) {
        return service.buildings(authentication);
    }

    @GetMapping("/building/{id}/treasury")
    public Snapshot get(@PathVariable Integer id, Authentication authentication,
        @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="10") int size,
        @RequestParam(required=false) String search, @RequestParam(required=false) Kind kind,
        @RequestParam(required=false) Account account,
        @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate to) {
        return service.snapshot(id, authentication, page, size, search, kind, account, from, to);
    }

    @GetMapping("/building/{id}/treasury/debts")
    public List<DebtView> debts(@PathVariable Integer id, Authentication authentication) {
        return service.debts(id, authentication);
    }

    @GetMapping("/building/{id}/treasury/grouped-debts")
    public List<DebtView> groupedDebts(@PathVariable Integer id, Authentication authentication) {
        return service.groupedDebts(id, authentication);
    }

    @PostMapping("/building/{id}/treasury/grouped-receipts")
    public ResponseEntity<Void> groupedReceipt(@PathVariable Integer id, @Valid @RequestBody ReceiptRequest request, Authentication authentication) {
        service.groupedReceipt(id, request, authentication);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/building/{id}/treasury/receipts")
    public ResponseEntity<Void> receipt(@PathVariable Integer id, @Valid @RequestBody ReceiptRequest request, Authentication authentication) {
        service.receipt(id, request, authentication);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/building/{id}/treasury/unrecorded-cash")
    public List<UnrecordedCash> unrecordedCash(@PathVariable Integer id, Authentication authentication) {
        return service.unrecordedCash(id, authentication);
    }

    @PostMapping("/building/{id}/treasury/payments/{paymentId}/import")
    public ResponseEntity<Void> importCash(@PathVariable Integer id, @PathVariable Integer paymentId, Authentication authentication) {
        service.importCash(id, paymentId, authentication);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/building/{id}/treasury/setup")
    public ResponseEntity<Void> setup(@PathVariable Integer id, @Valid @RequestBody SetupRequest request, Authentication authentication) {
        service.setup(id, request, authentication);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/building/{id}/treasury/settings")
    public ResponseEntity<Void> settings(@PathVariable Integer id, @Valid @RequestBody SettingsRequest request, Authentication authentication) {
        service.settings(id, request, authentication);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/building/{id}/treasury/transactions")
    public ResponseEntity<Void> add(@PathVariable Integer id, @Valid @RequestBody EntryRequest request, Authentication authentication) {
        service.add(id, request, authentication);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/building/{id}/treasury/transactions/{entryId}/reverse")
    public ResponseEntity<Void> reverse(@PathVariable Integer id, @PathVariable Long entryId,
        @Valid @RequestBody ReversalRequest request, Authentication authentication) {
        service.reverse(id, entryId, request, authentication);
        return ResponseEntity.noContent().build();
    }
}
