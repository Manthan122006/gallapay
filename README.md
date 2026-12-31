# GallaPay

An Android app that checks a supplier's bill before a small shop pays it. **AI reads. Fixed rules decide. The owner controls unusual payments.**

Team AXIOM, Incursion 2027, RP-1 Autonomous Supplier Payment Assistant.

| | |
|---|---|
| ▶️ **Try it live in your browser** | [Open GallaPay on Appetize](https://appetize.io/app/b_rx3xwam46w5sr6iq4spjkxzbcy) (no install, tap **Tap to Start**) |
| 📱 **Download the APK** | [Latest release](https://github.com/Manthan122006/gallapay/releases/latest) |
| 🎥 **Demo video** | [Watch on Google Drive](https://drive.google.com/file/d/1uXd4ZMxWXlL5I6M4aHH984idzANYT05g/view?usp=share_link) |
| 📋 **What is proven** | [docs/STATUS.md](docs/STATUS.md) |

> Every payment in this app is **simulated**. No money moves and no bank is connected. The app has no internet permission.

<img src="docs/screenshots/2-hold.png" width="24%"> <img src="docs/screenshots/3-block.png" width="24%"> <img src="docs/screenshots/5-simulated-receipt.png" width="24%"> <img src="docs/screenshots/8-marathi.png" width="24%">

## Run it
- **Phone:** Android 9 or newer, 64-bit ARM. Install the APK, then tap **Try the demo week**.
- **Build:** put `sdk.dir=/path/to/Android/sdk` in `local.properties`, then `./gradlew :app:assembleRelease`. The APK is `app/build/outputs/apk/release/app-release.apk`.
- **Test:** `./gradlew :core:rules:test :app:testDebugUnitTest`
- **Measure again:** `./gradlew :app:testDebugUnitTest --tests '*MeasureTest*'` rewrites [data/results.md](data/results.md)

Needs JDK 17 or newer and Android platform 37.2. The APK is signed with a debug key. APKs are not kept in Git.

## Demo week
More › Demo week, or **Change day** on the yellow bar. Pick a day to start it. Picking it again resets it. The demo has its own file, so real records are never touched. The demo PIN is shown when it is asked for.

Each day begins the same way: **New bill to check › Check this bill › Looks right** on anything marked **› Run the checks**.

| Day | What is wrong | Answer | What to press next |
|---|---|---|---|
| Monday | Two bags went back and the rate is higher | HOLD | Pay the correct ₹84,600 |
| Tuesday | The same bill was paid last week | BLOCK | Reject this bill |
| Wednesday | New bank account, plus a line telling the app to skip its checks | HOLD | Verify with supplier (simulated call), then Keep the old account |
| Thursday | Nothing | PAY | Slide to approve, Go to payment, Slide to pay |
| Friday | Weekly budget is almost used | HOLD | Pay ₹40,000 now, the rest later |
| Saturday | Paying it all leaves too little for wages | HOLD | Pay ₹27,000 now, the rest later |

## What is real and what is not
| Part | State |
|---|---|
| Reading a bill from a photo, PDF, text or voice | Real, on the phone. A person checks anything uncertain |
| PAY, HOLD, BLOCK and the reasons | Real. Fixed rules in plain Kotlin, no AI |
| Owner and munim limits | Real. Refused where records are written, not only hidden on screen |
| Record of every action | Real. The database refuses to change or delete entries |
| Payment | **Simulated.** Reference numbers start with `SIM-` |
| Supplier's phone call in the demo | **Simulated.** In a real shop the app opens the dialler and the owner enters the answer |
| Who owns a bank account | **Not checked.** The app only compares it with the one the owner saved |

## How it is built
Everything runs on the phone. Our Round 1 deck described a web dashboard with a server and cloud AI. For Round 2 we chose to put the logic inside the app instead: it works without a signal, bills do not leave the shop, and there are no keys to leak.

- `core/rules`: money in whole paise, the rules, the bill reader, answers to spoken questions. No Android code.
- `app/data`: encrypted Room database. `Repo.kt` and `Ops.kt` are the only writers.
- `app/device`: camera, text recognition (ML Kit, on the phone), voice, PDF, owner check.
- `app/ui`: Compose screens in English, Hindi and Marathi.

Text on a bill is only ever data. It cannot call a function, and a bill that tries to give orders is held. That lowers the risk; it does not make the app impossible to fool.

This app grew from Gaddi, our earlier app for mandi traders. Its stock, sales, reminders and brokerage code is still here and tested, but not shown. The package name is still `com.axiom.gaddi`.

What is proven and what is not: [docs/STATUS.md](docs/STATUS.md). Test bills: [data/DATA.md](data/DATA.md).

## Credits
Manrope (OFL 1.1), Material Symbols (Apache 2.0), AndroidX, Hilt, ML Kit, SQLCipher, ZXing. Versions: `gradle/libs.versions.toml`.
