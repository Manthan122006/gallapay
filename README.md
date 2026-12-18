# Gaddi

A native Android app for mandi traders. **Gaddi reads. Fixed rules decide. The owner approves.**
Team AXIOM, iQOO Builders Cup India Edition, FinTech & Commerce.

## Run it
- **Phone:** install `outputs/Gaddi-0.4.1.apk` (Android 9+, 64-bit ARM). Sign up with a mobile number and a 6-digit PIN, or choose the demo. A khata from an older version is kept: add a login to it.
- **Build:** put `sdk.dir=/path/to/Android/sdk` in `local.properties`, then `./gradlew :app:assembleRelease`. Needs JDK 17+, Android platform 37.2.
- **Test:** `./gradlew :core:rules:test :app:testDebugUnitTest`, and with a device `:app:connectedDebugAndroidTest`.

APKs are not in Git. Release is signed with the local debug key; use a real key before any store release.

## Five-minute demo (Look around with demo data; the demo PIN is shown when it is asked for)
1. **Selling:** Aaj › Boli se Deal Slip. Say or type "Shah Kirana ko 3 bori moong mogar dena 92 rupaye kilo kal bhejna". The slip fills line by line; ₹27,600 due + ₹27,600 new passes the ₹50,000 limit → WARN. Share the PDF slip with its QR, then mark delivery, returns and the invoice on the same page.
2. **Paying:** Inbox › Bill › Run the checks → PAY › approve. Then Inbox › New account message → HOLD, which also stops the approved bill. Enter the same bill again → BLOCK. Or Capture › Scan a bill and watch each found line light up.
3. **Buying:** More › Stock and orders says what to buy and from whom. More › Compare suppliers shows why the cheapest is not the best.

## How it is built
- `core/rules`: plain Kotlin. Money in whole paise, PAY/HOLD/BLOCK/WARN, credit, supplier ranking, and the offline text reader.
- `app/data`: Room on SQLCipher, one file and one password per account, held by Android Keystore. `Accounts.kt` is sign-in; `Who` tells the writers whether an owner or a munim is at the phone. Ledger, payments, exceptions and audit log are append-only, enforced by database triggers. `Repo.kt` (deals, bills, accounts) and `Ops.kt` (stock, reminders, brokerage, invoices) are the only writers.
- `app/device`: owner check (`Gate`), voice (`Voice` switches between the phone's speech services), camera import, OCR, PDF/QR, dialler, UPI hand-off, spoken replies, voice notes, morning reminder and widget. `app/ui`: Compose screens; Hindi and Gujarati come from `res/raw/words.tsv`.

Read [docs/STATUS.md](docs/STATUS.md) for what is proven and what is not.

## Credits
Manrope (OFL 1.1), Material Symbols (Apache 2.0), AndroidX, Hilt, ML Kit, SQLCipher, ZXing. Versions: `gradle/libs.versions.toml`.
