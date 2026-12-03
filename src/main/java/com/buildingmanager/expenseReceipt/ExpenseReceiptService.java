package com.buildingmanager.expenseReceipt;

import com.buildingmanager.finance.*;
import com.buildingmanager.user.User;
import com.buildingmanager.commonExpenseItem.CommonExpenseItemRepository;
import com.buildingmanager.commonExpenseStatement.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.io.IOException;

@Service @Transactional
public class ExpenseReceiptService {
    public record ReceiptView(UUID id, String name, String contentType, long size) {}
    private final TreasuryService treasury;
    private final ExpenseReceiptRepository receipts;
    private final CommonExpenseItemRepository items;
    private final TreasuryEntryRepository entries;
    private final Clock clock;
    private final Path root;
    public ExpenseReceiptService(TreasuryService treasury, ExpenseReceiptRepository receipts, CommonExpenseItemRepository items,
        TreasuryEntryRepository entries, Clock clock, @Value("${app.expense-receipts-path:local-private/expense-receipts}") String directory) {
        this.treasury=treasury;this.receipts=receipts;this.items=items;this.entries=entries;this.clock=clock;
        this.root=Path.of(directory).toAbsolutePath().normalize();
    }
    public ReceiptView upload(Integer buildingId, MultipartFile file, Authentication auth) {
        var building=treasury.authorizeManager(buildingId,auth);
        if(file==null || file.isEmpty() || file.getSize()>10*1024*1024) throw bad("Choose a PDF, JPG or PNG receipt up to 10 MB.");
        try {
            byte[] header;
            try(var stream=file.getInputStream()){header=stream.readNBytes(12);}
            String extension=detect(header);
            String original=file.getOriginalFilename()==null ? "receipt."+extension : file.getOriginalFilename().replace('\\','/');
            original=original.substring(original.lastIndexOf('/')+1).replaceAll("[\\p{Cntrl}]", "");
            if(original.length()>255 || original.isBlank() || !original.toLowerCase(Locale.ROOT).matches(".*\\.(pdf|jpe?g|png)$"))
                throw bad("Choose a PDF, JPG or PNG receipt up to 10 MB.");
            String suffix=original.substring(original.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
            if(!(suffix.equals(extension) || extension.equals("jpg") && suffix.equals("jpeg"))) throw bad("The receipt file type does not match its contents.");
            UUID id=UUID.randomUUID(); String disk=id+"."+extension;Path path=root.resolve(disk).normalize();
            if(!path.startsWith(root)) throw bad("Invalid receipt file.");
            Files.createDirectories(root);
            try(var stream=file.getInputStream()){Files.copy(stream,path);}
            if(TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
                @Override public void afterCompletion(int status){if(status!=STATUS_COMMITTED)try{Files.deleteIfExists(path);}catch(IOException ignored){}}
            });
            var receipt=new ExpenseReceipt();receipt.setId(id);receipt.setBuilding(building);receipt.setOriginalName(original);receipt.setDiskName(disk);
            receipt.setContentType(extension.equals("pdf")?"application/pdf":extension.equals("png")?"image/png":"image/jpeg");
            receipt.setSize(file.getSize());receipt.setUploadedAt(LocalDateTime.now(clock));receipt.setUploadedBy(((User)auth.getPrincipal()).getId());
            try{receipts.save(receipt);}catch(RuntimeException error){Files.deleteIfExists(path);throw error;}
            return new ReceiptView(id,original,receipt.getContentType(),receipt.getSize());
        }catch(IOException error){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"Could not store the receipt. Please try again.",error);}
    }
    static String detect(byte[] bytes){
        if(bytes.length>=5 && bytes[0]=='%' && bytes[1]=='P' && bytes[2]=='D' && bytes[3]=='F' && bytes[4]=='-')return "pdf";
        if(bytes.length>=3 && (bytes[0]&255)==255 && (bytes[1]&255)==216 && (bytes[2]&255)==255)return "jpg";
        byte[] png={(byte)137,80,78,71,13,10,26,10};if(bytes.length>=8 && Arrays.equals(Arrays.copyOf(bytes,8),png))return "png";
        throw bad("Choose a PDF, JPG or PNG receipt up to 10 MB.");
    }
    public void bind(CommonExpenseStatement statement){
        for(var item:statement.getItems())if(item.getReceipt()!=null){
            var receipt=receipts.findById(item.getReceipt().getId()).orElseThrow(()->bad("The receipt was not found. Upload it again."));
            if(!Objects.equals(receipt.getBuilding().getId(),statement.getBuilding().getId()))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"The receipt belongs to another building.");
            item.setReceipt(receipt);
        }
    }
    @Transactional(readOnly=true)
    public ResponseEntity<Resource> download(UUID id, Authentication auth){
        var receipt=receipts.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"The receipt was not found."));
        treasury.authorizeRead(receipt.getBuilding().getId(),auth);
        if(!entries.existsByReceiptId(id) && !items.existsByReceipt_IdAndStatement_StatusNot(id,StatementStatus.DRAFT))
            treasury.authorizeManagerRead(receipt.getBuilding().getId(),auth);
        Path path=root.resolve(receipt.getDiskName()).normalize();
        if(!path.startsWith(root) || !Files.isRegularFile(path))throw new ResponseStatusException(HttpStatus.NOT_FOUND,"The receipt was not found.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(receipt.getContentType()))
            .header("X-Content-Type-Options","nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(receipt.getOriginalName(),StandardCharsets.UTF_8).build().toString())
            .body(new FileSystemResource(path));
    }
    private static ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
}
