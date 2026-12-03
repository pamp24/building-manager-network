package com.buildingmanager.commonExpenseItem;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.Arrays;
import java.util.stream.Collectors;

/** Expand legacy PostgreSQL category checks when they do not yet include the new value. */
@Component @RequiredArgsConstructor
public class ExpenseCategorySchemaMigration implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactions;
    @Override public void run(ApplicationArguments arguments) {
        String database=jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getDatabaseProductName());
        if(!"PostgreSQL".equals(database))return;
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.execute("select pg_advisory_xact_lock(hashtext('oikio-expense-category-schema'))");
            var constraints=jdbc.queryForList("select conname, pg_get_constraintdef(oid) as definition from pg_constraint where conrelid=to_regclass('common_expense_item') and contype='c'");
            String allowed=Arrays.stream(ExpenseCategory.values()).map(value->"'"+value.name()+"'").collect(Collectors.joining(","));
            for(var constraint:constraints){
                String definition=String.valueOf(constraint.get("definition"));
                if(!definition.contains("category") || !definition.contains("'COMMON'") || !definition.contains("'HEATING'") || definition.contains("'AUTONOMY'"))continue;
                String name="\""+String.valueOf(constraint.get("conname")).replace("\"","\"\"")+"\"";
                jdbc.execute("alter table common_expense_item drop constraint "+name);
                jdbc.execute("alter table common_expense_item add constraint "+name+" check (category in ("+allowed+"))");
            }
        });
    }
}
