package com.buildingmanager.expenseReceipt;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.UUID;

@RestController @RequestMapping("/expenses/receipts") @RequiredArgsConstructor
public class ExpenseReceiptController {
    private final ExpenseReceiptService service;
    @PostMapping(value="/building/{id}",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ExpenseReceiptService.ReceiptView upload(@PathVariable Integer id,@RequestPart("file") MultipartFile file,Authentication auth){return service.upload(id,file,auth);}
    @GetMapping("/{id}")
    public ResponseEntity<Resource> download(@PathVariable UUID id,Authentication auth){return service.download(id,auth);}
}
