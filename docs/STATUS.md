# Status, 16 Dec 2026

| Feature | Status | Evidence |
|---|---|---|
| PAY / HOLD / BLOCK / WARN, credit, totals, ranking | Tested | 19 rule tests |
| Reading Hinglish, Hindi, Gujarati orders, price lists, bills | Tested | 13 reader tests |
| Khata, approvals, account verification, duplicates, audit | Tested | 13 database tests |
| Bill photo and PDF reading offline, Hindi OCR, slip PDF + QR, encryption | Tested in emulator | 6 device tests |
| Selling, Paying, Buying journeys | Tested in emulator | BlueStacks, Android 13; photo bill in airplane mode |
| Release APK: photo → HOLD, slip share, restart, no internet permission | Tested in emulator | `Gaddi-0.1.0.apk` |
| Fingerprint / PIN approval, app lock | **Not verified** | BlueStacks has no screen lock. Release correctly refuses |
| Voice to text | **Not verified** | BlueStacks has no speech service. App says so and offers typing |
| Camera capture, call to saved number, real UPI app | **Not verified** | Need a phone |
| Speed, heat, battery on a phone | **Not verified** | Need a phone |

## Known limits
- The reader is pattern based, not a language model. Gemma and IndicConformer are not included; they wait for a device test.
- Voice uses the phone's own speech service. Language support and offline use depend on the phone. The audio is not kept.
- ML Kit does not read Gujarati script in photos. Typed or spoken Gujarati works.
- Bill photos sit in private app storage but are not inside the encrypted database.
- "Called" means the dialler was opened. Gaddi cannot hear the call; the owner confirms the answer.
- One bill per purchase. Part bills and returns are not supported yet.
- Screens are in English with mandi words. No Hindi interface yet.
- Screenshots of real data are blocked on purpose; practice data can be captured.

## Decisions for the team
- Practice supplier rates, quality and test bills are placeholders marked "illustrative test data".
- Supplier score weights (price 40, quality 40, regularity 20) are our choice; the Master Plan gives no split.
- Added safeguard: a purchase already covered by one bill puts a second bill on HOLD.
- UPI test mode uses a payee that does not exist, so money cannot move.
- The launcher icon is a placeholder.
