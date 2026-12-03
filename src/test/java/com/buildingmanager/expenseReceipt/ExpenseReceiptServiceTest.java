package com.buildingmanager.expenseReceipt;

import com.buildingmanager.finance.*;
import com.buildingmanager.building.Building;
import com.buildingmanager.user.User;
import com.buildingmanager.commonExpenseItem.*;
import com.buildingmanager.commonExpenseStatement.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.support.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExpenseReceiptServiceTest {
 @Mock TreasuryService treasury;@Mock ExpenseReceiptRepository receipts;@Mock CommonExpenseItemRepository items;@Mock TreasuryEntryRepository entries;
 @TempDir Path root;
 ExpenseReceiptService service;Building building;User user;UsernamePasswordAuthenticationToken auth;
 @BeforeEach void prepare(){building=new Building();building.setId(7);user=new User();user.setId(5);auth=new UsernamePasswordAuthenticationToken(user,null,List.of());
  service=new ExpenseReceiptService(treasury,receipts,items,entries,Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"),ZoneId.of("Europe/Athens")),root.toString());}
 MockMultipartFile pdf(){return new MockMultipartFile("file","../../receipt.pdf","application/pdf","%PDF-1.7\nreceipt".getBytes());}
 @Test void receiptIsStoredWithOpaqueNameOutsidePublicUploadsAndDownloadedThroughAuthorization()throws Exception{
  when(treasury.authorizeManager(7,auth)).thenReturn(building);
  var view=service.upload(7,pdf(),auth);var capture=ArgumentCaptor.forClass(ExpenseReceipt.class);verify(receipts).save(capture.capture());var receipt=capture.getValue();
  assertEquals("receipt.pdf",view.name());assertTrue(Files.isRegularFile(root.resolve(receipt.getDiskName())));assertFalse(receipt.getDiskName().contains("receipt"));
  when(receipts.findById(view.id())).thenReturn(Optional.of(receipt));when(entries.existsByReceiptId(view.id())).thenReturn(true);
  var response=service.download(view.id(),auth);verify(treasury).authorizeRead(7,auth);assertEquals("application/pdf",response.getHeaders().getContentType().toString());assertEquals("no-store",response.getHeaders().getCacheControl());
  try(var stream=response.getBody().getInputStream()){assertArrayEquals(pdf().getBytes(),stream.readAllBytes());}
 }
 @Test void malformedAndOversizedFilesAreRejected(){
  when(treasury.authorizeManager(7,auth)).thenReturn(building);
  assertThrows(ResponseStatusException.class,()->service.upload(7,new MockMultipartFile("file","receipt.pdf","application/pdf","not a pdf".getBytes()),auth));
  assertThrows(ResponseStatusException.class,()->service.upload(7,new MockMultipartFile("file","receipt.pdf","application/pdf",new byte[10*1024*1024+1]),auth));verifyNoInteractions(receipts);
 }
 @Test void receiptExtensionMustMatchFileSignature(){
  when(treasury.authorizeManager(7,auth)).thenReturn(building);
  assertThrows(ResponseStatusException.class,()->service.upload(7,new MockMultipartFile("file","receipt.png","image/png","%PDF-1.7".getBytes()),auth));verifyNoInteractions(receipts);
 }
 @Test void receiptCannotBeAttachedToAnotherBuilding(){
  var receipt=new ExpenseReceipt();receipt.setId(UUID.randomUUID());receipt.setBuilding(building);when(receipts.findById(receipt.getId())).thenReturn(Optional.of(receipt));
  var other=new Building();other.setId(99);var statement=new CommonExpenseStatement();statement.setBuilding(other);var item=new CommonExpenseItem();item.setReceipt(receipt);statement.setItems(List.of(item));
  var error=assertThrows(ResponseStatusException.class,()->service.bind(statement));assertEquals(403,error.getStatusCode().value());
 }
 @Test void unauthorizedUsersCannotDownloadEvenWhenReceiptExists(){
  var receipt=new ExpenseReceipt();receipt.setId(UUID.randomUUID());receipt.setBuilding(building);when(receipts.findById(receipt.getId())).thenReturn(Optional.of(receipt));
  when(treasury.authorizeRead(7,auth)).thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN));
  assertEquals(403,assertThrows(ResponseStatusException.class,()->service.download(receipt.getId(),auth)).getStatusCode().value());
 }
 @Test void failedDatabaseTransactionRemovesNewlyUploadedFile()throws Exception{
  when(treasury.authorizeManager(7,auth)).thenReturn(building);TransactionSynchronizationManager.initSynchronization();
  try{service.upload(7,pdf(),auth);var callbacks=TransactionSynchronizationManager.getSynchronizations();assertFalse(callbacks.isEmpty());
   callbacks.forEach(callback->callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));try(var files=Files.list(root)){assertEquals(0,files.count());}
  }finally{TransactionSynchronizationManager.clearSynchronization();}
 }
}
