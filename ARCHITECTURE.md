# Architecture

```
core/   Pure Kotlin, no Android. All money rules, parsing and file formats.
app/
  data/      Room entities, DAOs, settings, key vault, LedgerRepo (the only write path)
  services/  Backup, online rates, exports, reminders, OCR, notification import, widget
  ui/        Compose screens; ui/kit holds the theme, components and charts
```

## Money rules

- Amounts are `Long` minor units. Rates, prices and quantities are `BigDecimal`. Float is used only to draw charts.
- `core/Ledger.kt` is the only place that decides how a transaction type affects a balance or a report. Its result is stored on the row when it is written (`delta`, `toDelta`, `flow`, `flowBase`), so SQL sums and screens cannot disagree.
- Transfers, loans, investments and corrections have a neutral flow. Refunds are negative expenses. Pending rows have zero effect.
- Each row keeps the original amount and currency, the rate used, and the reporting-currency rate for its date. Editing a note does not re-price history. A missing rate raises an error instead of a guess.
- `core/Reports.kt` does all report maths. Splits use largest-remainder allocation, so parts always equal the total.

## Consistency

- Every change goes through `LedgerRepo` inside one Room transaction. Imports, restores and currency changes are all-or-nothing.
- A planned payment is claimed by inserting `(scheduleId, dueDate)`, a primary key, so it cannot post twice even from parallel workers.
- Payments on deals, debts, goals and trades count only while their transaction is not deleted. Deleting or undoing a transaction therefore updates the linked record without extra bookkeeping.
- Imported rows carry a fingerprint with a unique index. Identical rows inside one file are numbered, so real repeats are kept.
- Goals label existing money and never enter net worth.

Net worth = account balances + holdings + money lent − money borrowed.

## Security

- The database uses SQLCipher with a random 256-bit key, wrapped by a non-exportable Android Keystore key.
- Attachments are encrypted one by one. Android cloud backup and device transfer are turned off, because the key cannot leave the phone.
- The PIN is stored as a salted PBKDF2 hash and repeated failures add a delay. The PIN locks the screen; it does not encrypt the database.
- Backups use AES-256-GCM with a PBKDF2-SHA256 key (310,000 rounds). A wrong password or a damaged file is detected before anything changes.
- Clear-text network traffic is blocked. Permissions: internet, notifications, biometrics. Camera and speech use the phone's own apps.
- ML Kit reads receipts on the device. Its usage-statistics uploader is removed in the manifest.

## Visual design

- Ground: midnight blue in dark mode, white in light mode. Emerald is the brand colour; marigold is kept for the line on hero areas and for warnings.
- Signature: banknote-style line engraving from `ui/kit/Engrave.kt`. It is computed from a seed, so every account card has its own pattern. Use it only on hero areas, account cards and empty states.
- One hero per screen, holding the one number that matters. Everything else stays on plain panels.
- `Hues` are for marks and badges. `Notes` are the same colours made deep enough for white text. `UiTest` fails if any text pairing drops below 4.5:1.
- Motion answers a touch or shows data arriving. All of it stops when the phone's "remove animations" setting is on.

## Database

Schema version 1 is exported to `app/schemas`. There are no migrations yet because no earlier version exists. For any change, raise the version, add a `Migration`, and test it with `room-testing`, which is already a dependency.

## Adding a bank provider later

Turn the provider's transactions into `ImportRow` with its stable id as `externalId`, then call `previewImport` and `commitImport`. Duplicate checks, matching and categories already work from there. Provider secrets need a server and must not ship in the app.
