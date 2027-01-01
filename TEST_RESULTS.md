# Test results

Run on 31 December 2026 against version 1.1.0.

| Check | Result |
|---|---|
| `gradlew test` | 141 tests, 0 failures |
| `gradlew lintDebug` | 0 errors, 22 warnings |
| Device tests on Android 10 (x86_64 emulator) | 3 tests, 0 failures |
| Random input on the optimised APK (500 to 800 events per run) | No crash |

Passing tests do not prove the app is free of bugs. KNOWN_ISSUES.md lists what was not exercised.

## What the tests cover

| Suite | Tests | Covers |
|---|---|---|
| Engine (`core`) | 87 | Minor units, rounding, currency conversion, transfers, refunds, pending entries, reports, forecasts, month ends and leap years, budgets, goals, EMI schedules, portfolio, creator deals, group splitting, typed commands, receipts, notification filter, CSV/OFX/QIF/XLSX, encryption |
| `LedgerRepoTest` | 38 | A real database: edit, delete, undo, cross-currency transfers, credit card cycle, refunds, splits, planned payments posted once even in parallel, repeated imports, rollback of a failed import, deal payments and linking, loans, investments, goals, changing main currency, rules, search, restart, 100,000 rows |
| `BackupTest` | 4 | Full restore on a fresh install, wrong password, truncated and altered files, erase, PIN hashing |
| `UiTest` | 12 | First run to first expense, all 33 screens open with data, assistant, PIN lock, hidden balances, undo, spreadsheet totals, text contrast of at least 4.5:1 in every theme, on hero areas and on account cards |
| `DeviceTest` | 3 | SQLCipher file is unreadable and reopens, Keystore sealing, invoice and report PDFs draw |

`BackupTest`, `LedgerRepoTest` and `UiTest` run on a desktop simulation of Android 14 with an unencrypted in-memory database. `DeviceTest` checks the encrypted one.

By hand on the emulator with the optimised APK: updating from 1.0.0 to 1.1.0 with data kept, first run, adding an expense, balance update, restart with data kept, opening the creator screens, and switching to Nepali.

## Speed with 100,000 transactions

Measured on a 2-core Linux server, not on a phone. A phone will differ.

| Action | Time |
|---|---|
| Account balance | 5 to 11 ms |
| One month's report | 4 to 21 ms |
| Ten-year report over every row | 0.6 to 1.1 s |
| First page of the list | 3 to 16 ms |
| Text search | 81 to 162 ms |
| Saving one more entry | 5 to 9 ms |

Frame rate, cold start and battery use were not measured on a phone. On the software-only emulator a cold start takes about 10 seconds or more in both 1.0.0 and 1.1.0, which says little about a real device.

## Not covered

Shared-account access (the feature does not exist), database migrations (there is only version 1), and everything under "Built but not tried on a real phone" in KNOWN_ISSUES.md.
