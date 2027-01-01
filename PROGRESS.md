# Progress

| Phase | State |
|---|---|
| 1 Research and feature list | Done from public store pages; most help articles were not readable |
| 2 Architecture and database | Done |
| 3 Design system and navigation | Done |
| 4 Accounting engine | Done |
| 5 Accounts and transactions | Done |
| 6 Budgets, goals, planned payments, debts | Done |
| 7 Analytics and reports | Done |
| 8 Creator business | Done |
| 9 Imports and automation | Done, except PDF statements and bank connections |
| 10 Security, backup, sync | Security and backup done. Cloud sync and backend not started |
| 11 Performance | Database measured at 100,000 rows. Not profiled on a phone |
| 12 Quality assurance | Automated tests, lint and an Android 10 emulator. No physical phone |
| 13 APK | Debug APK, optimised test APK, unsigned release APK and unsigned bundle built |

To resume: read ARCHITECTURE.md, then PLAN.md. Run `gradlew test` before and after any change.

Build setup notes: Android Gradle Plugin 8.13.2 with Gradle 8.14.9, Kotlin 2.2.21, SDK 36. Newer AndroidX releases may need Gradle Plugin 9, so upgrade the plugin, Kotlin, KSP and Hilt together.
