# Treasury expense issuance and receipts

Payment ledger rows remain linked to their allocation parts for audit and debt reversal. History selects one representative per payment, aggregates the full amount and returns the breakdown. Pagination and counts operate on these representatives. Existing 9.50 + 7.50 cash rows therefore appear as one 17.00 receipt without rewriting historical balances. A reversal acts on every unreversed part and records one visible correction operation.

Statement issuance records every positive expense line as paid, preserving its category and price. Each expense line selects CASH or BANK independently, so one statement may contain both. Legacy draft defaults are used only when a row has no account. Issuance and ledger posting share one database transaction. Drafts do not create expense entries. Existing issued statements are not imported automatically because opening balances may already include those expenses. Stable issue request keys and payload fingerprints make retries idempotent and reject changed retries. An initialized treasury is required before issuing paid expenses.

Categories are shared by the frontend issuance form, draft editor and treasury selector. AUTONOMY, BOILER, OWNERS and OTHER retain distinct values instead of collapsing into EQUAL. PDF rendering includes the autonomy category.

Receipts are optional per expense line. Upload PDF, JPG or PNG files up to 10 MB, with signature and extension validation. Metadata belongs to a building; a receipt from another building cannot be attached. Files are stored under local-private/expense-receipts by default, configurable through app.expense-receipts-path. Download through GET /api/v1/expenses/receipts/{uuid}, using authenticated building access. Unissued receipts require manager access. The frontend downloads authenticated blobs; no public file URLs are exposed. Uncommitted uploads are removed on database rollback. Receipt metadata and ledger file references remain available for audit when a statement is subsequently removed.

New issuance, single-cash receipt history, grouped reversals and ledger totals preserve original amounts. Expense corrections use explicit reversal entries. Recorded statement expenses must be reversed before deleting the statement; deletion does not silently add money back to cash or bank.

Tests include a real H2 JPA repository test for 17.00 grouping, pagination and full reversal; cash/bank expense posting; issuance retry protection; receipt upload validation, rollback and access; existing statement and SPECIAL allocation tests. H2 is a test-only dependency and does not replace the production PostgreSQL database.

Run: mvn -Dtest=TreasuryHistoryJpaTest,TreasuryServiceTest,TreasuryControllerTest,StatementCashSettlementTest,ExpenseReceiptServiceTest,StatementIssueFinanceTest,SpecialExpenseTest,CommonExpenseStatementServiceTest test

Frontend: node scripts/check-expense-issue-browser.cjs (local development server at port 4303, mocked API). This checks full-payment display, nine matching categories, PDF receipt upload and download, issuance and balances for both cash and bank.

On PostgreSQL startup, ExpenseCategorySchemaMigration expands an existing legacy expense-category CHECK when AUTONOMY is missing. This uses a transaction and advisory lock, changes no expense rows, and leaves current checks and other database vendors untouched.

The compact receipt control uses icon buttons matching the expense delete action; file name and supported formats are available through accessible labels and tooltips. Row accounts are included in the issue fingerprint and preserved through draft editing.
