package com.buildingmanager.commonExpenseStatement;

import com.buildingmanager.commonExpenseItem.ExpenseCategorySchemaMigration;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class ExpenseCategorySchemaMigrationTest {
 @Test void oldPostgresCategoryCheckIsExpandedWithinOneTransaction(){
  var jdbc=mock(JdbcTemplate.class);var manager=mock(PlatformTransactionManager.class);
  when(jdbc.execute(any(ConnectionCallback.class))).thenReturn("PostgreSQL");when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
  when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("conname","category_check","definition","CHECK (category IN ('COMMON','HEATING','OTHER'))")));
  new ExpenseCategorySchemaMigration(jdbc,manager).run(null);
  verify(jdbc).execute("alter table common_expense_item drop constraint \"category_check\"");
  verify(jdbc).execute(contains("'AUTONOMY'"));verify(manager).commit(any());
 }
 @Test void currentPostgresConstraintIsLeftIntact(){
  var jdbc=mock(JdbcTemplate.class);var manager=mock(PlatformTransactionManager.class);
  when(jdbc.execute(any(ConnectionCallback.class))).thenReturn("PostgreSQL");when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
  when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("conname","category_check","definition","CHECK (category IN ('COMMON','HEATING','AUTONOMY'))")));
  new ExpenseCategorySchemaMigration(jdbc,manager).run(null);verify(jdbc,never()).execute(startsWith("alter table"));
 }
 @Test void otherDatabasesAreNotChanged(){var jdbc=mock(JdbcTemplate.class);var manager=mock(PlatformTransactionManager.class);when(jdbc.execute(any(ConnectionCallback.class))).thenReturn("H2");new ExpenseCategorySchemaMigration(jdbc,manager).run(null);verifyNoInteractions(manager);verify(jdbc,never()).queryForList(anyString());}
}
