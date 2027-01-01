# Feature checklist

**Done** = built and covered by an automated test or opened in one. **Built, check on phone** = built, but this environment could not exercise it. **Partial** and **Not built** say what is missing.

Reference app: Wallet by BudgetBakers, from its public store listings and help centre. Only two store pages and the help centre's front page were readable, so this compares documented headline features, not every help article.

## Compared with Wallet

| Wallet feature (as publicly described) | Finora |
|---|---|
| Automatic bank updates (premium) | Not built. Needs a licensed provider. Statement import and payment notifications instead |
| Unlimited accounts (premium) | Done, no limit |
| Budgets, one-time or recurring | Done, plus daily, project, rollover and recommendations |
| Bills, subscriptions, planned payments | Done |
| Cash flow and balance trends | Done |
| Stock and portfolio tracking | Done by hand; live prices for crypto only |
| Detailed reports (premium) | Done |
| Customisable dashboard | Done |
| Overspending alerts | Done |
| Imports from banks or spreadsheets | Done for CSV, XLSX, OFX, QIF |
| Multiple currencies | Done |
| Account sharing, cloud sync, web app | Not built |
| Categories, templates, custom icons | Done |
| Creator deals, invoices, brand earnings | Done (not in Wallet) |
| Works with no account and an encrypted local database | Done |

Complaints seen in reviews, and the response here: miscategorised entries (your rules, then what you chose before, with a preview before changing history); a complicated interface (amount, category, save); records lost after sync or setup problems (local storage, atomic writes, backups that are verified after saving).

## By section of the brief

| # | Area | Status |
|---|---|---|
| 2 | Identity: name, icon, splash, dark/light/system, 4 accents, 3 icons, haptics | Done. Icon switching: check on phone |
| 4 | Dashboard: 16 blocks, drag to reorder, add/remove, several dashboards, period, chart type, account filter, hide balances | Done |
| 5 | Accounts: 15 types, opening balance, currency, colour, icon, groups, credit limit, statement and due day, archive, correct balance, net worth switch | Done |
| 6 | Income, expense, transfer, edit, delete, undo, copy, split, refund, reimbursement, pending, templates, bulk edit, search, filters, calendar, calculator | Done. Bulk edit covers category, tag and delete |
| 6 | Location | Partial: a typed place, no GPS or map |
| 6 | Partial payments | Partial: for brand deals and debts only |
| 7 | Categories, subcategories, merge, rules, rule preview and history, learning, recurring detection | Done |
| 8 | Budgets: every period, category, account, project, rollover, recommendation, daily allowance, forecast, 50/75/90/100% alerts | Done |
| 9 | Reports: all requested charts including Sankey and heatmap, tap to see records, comparisons, forecast | Done |
| 9 | Net worth history | Partial: the line covers account balances, not separately tracked investments or debts |
| 9 | PDF, CSV, XLSX export | Done |
| 10 | ISO currencies, manual rates, history, converter, cross-currency transfers, fees, offline rates | Done. Live download: check on phone |
| 11 | Planned payments, subscriptions, complex repeats, reminders, no double posting | Done |
| 12 | Goals: image, priority, plan, automatic allocation, celebration | Done |
| 13 | Debts: lent and borrowed, EMI, schedule, principal and interest separated | Done |
| 14 | Portfolio: 8 asset kinds, average cost, gains, dividends, fees, allocation, history | Done |
| 14 | Live prices | Partial: crypto through CoinGecko (check on phone). No live stock or fund prices |
| 15 | Creator module: deals, stages, fees, tax, invoices, reminders, earnings by brand, platform and type, link to an existing income entry | Done |
| 16 | Typed commands and questions, duplicates, unusual spending, monthly summary | Done |
| 16 | Receipt scanning and voice entry | Built, check on phone. The text parser is tested; camera and microphone are not |
| 16 | Optional external AI | Not built. Nothing is sent to any AI service |
| 17 | Import preview, column mapping, duplicate prevention, matching, rollback | Done |
| 17 | Payment notifications | Built, check on phone. The parser and security-code filter are tested |
| 17 | PDF statements, bank providers, PayPal connection | Not built |
| 18 | Group costs, shopping lists, warranties, templates, global search, notification centre, calendar | Done |
| 18 | Home screen widget, quick settings tile, app shortcuts | Built, check on phone |
| 18 | Hindi and Nepali | Partial: about 65 main labels. Detailed screens are in English. A native speaker should review them |
| 18 | Personal and business separation | Done |
| 18 | Shared family accounts, several user profiles, personal REST API | Not built |
| 19 | SQLCipher database, Keystore keys, PIN, auto-lock, screenshot block, hidden previews, encrypted attachments | Done. Fingerprint and face: check on phone |
| 20 | Encrypted backup, verification, full restore | Done |
| 20 | Daily automatic backup, Google Drive through the Android file picker | Built, check on phone |
| 20 | Cloud sync, several devices, conflict handling, backend | Not built |
| 21 | Central calculation engine and its rules | Done |
| 22 | 100,000 transactions, indexes, paging | Done, measured in TEST_RESULTS.md. Frame rate and cold start on a real phone were not measured |
