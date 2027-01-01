# Known issues and limits

## Not built

- **Cloud sync, shared family accounts and the backend.** This needs a hosted server, sign-in and conflict handling. The app is single-device.
- **Bank and PayPal connections.** They need contracts or approval from licensed providers.
- **PDF statement import**, live stock and fund prices, several user profiles, a personal REST API, GPS locations, external AI.

## Built but not tried on a real phone

Fingerprint and face unlock, camera and receipt scanning, voice entry, payment notifications, the home screen widget, the quick settings tile, icon switching, daily automatic backup, saving to Google Drive, and live downloads of exchange rates and crypto prices. The build environment had no phone and could not reach the two rate services.

## Limits

- If you forget the PIN, clear the app's data and restore a backup.
- Uninstalling the app or clearing its data deletes everything not in a backup.
- Payment notifications: wording differs between apps, so some payments may be missed. Nothing is added until you confirm it.
- The assistant uses fixed patterns in English. It asks you to confirm and does not hold a conversation.
- Hindi and Nepali cover the main labels only and have not been checked by a native speaker.
- Moving investments, debts and deals between currencies uses today's rate for display. Recorded transactions keep their own rate.
- Fixed deposits do not add interest by themselves. Update the price by hand.
- Repayment schedules show the original terms and do not recalculate after extra payments.
- The debug APK is large and slower because it is not optimised. Use the optimised APK every day.
- Tested on an emulator with Android 10 and a desktop simulation of Android 14. Other versions and screen sizes were not run.
