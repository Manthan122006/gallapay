# GallaPay

**Every supplier bill gets checked before the shop pays it.**

The phone reads the bill. Fixed rules decide whether it can be paid. Anything unusual waits for the owner.

Team AXIOM · INCURSION 2027 · Track 01 Rogue Protocol · **RP-1: Autonomous Supplier Payment Assistant for Small Shops**

| | |
|---|---|
| ▶️ **Try it in your browser** (no install) | https://appetize.io/app/b_uvw5uztg4y43t5xqwaxq5ezn5q |
| 📱 **Install on an Android phone** | [Latest release (APK)](https://github.com/Manthan122006/gallapay/releases/latest) |
| 🎥 **Demo video** | [Watch on Google Drive](https://drive.google.com/file/d/1uXd4ZMxWXlL5I6M4aHH984idzANYT05g/view?usp=share_link) |
| ✅ **What is proven and what is not** | [docs/STATUS.md](docs/STATUS.md) |

> **A note on the name.** GallaPay is the supplier-payment side of **Gaddi**, the Android app we are building for mandi traders. The code, package and app name still say *Gaddi* (`com.axiom.gaddi`). For this round we judge ourselves only on the payment part. The rest of the app is described at the end.

---

## Why we built this

Our family trades pulses at APMC Vashi. A normal week at a dal trader's shop looks like this:

| Day | What goes wrong |
|---|---|
| Mon | Two bags were sent back, but the next bill still charges for them |
| Tue | The same bill arrives twice, once on WhatsApp and once on paper, and both get paid |
| Wed | A message says *"our bank account has changed, please pay here"* |
| Thu | A due date slips by on a busy day |
| Fri | One more payment takes the week past what the owner planned to spend |
| Sat | A big bill is paid first, and there is not enough left for wages and rent |

None of this happens because the owner is careless. It happens because **every check depends on someone remembering to do it**, often a munim or a family member who was not there when the deal was made.

The Wednesday case is the expensive one. A Chennai company lost about ₹2 crore when a spoofed "supplier" email changed the payment account ([Business Today, 8 Oct 2024](https://www.businesstoday.in/tech-today/news/story/rs-2-crore-gone-in-a-click-chennai-businessman-falls-prey-to-email-scam-449190-2024-10-08)). RP-1 itself names this attack.

---

## What GallaPay does, in one minute

```
 Bill photo / PDF / message        The shop's own records
            │                 deal slip · returns · past bills
            ▼                 saved bank account · weekly budget · cash
   ┌─────────────────┐                     │
   │ 1. READ         │  on the phone,      │
   │ fields + "how   │  no internet        │
   │ sure" per field │                     │
   └────────┬────────┘                     │
            │  data only, never instructions
            ▼                              ▼
   ┌──────────────────────────────────────────┐
   │ 2. DECIDE: fixed rules in plain Kotlin   │
   │    the strictest finding wins            │
   └───────┬──────────────┬──────────┬────────┘
           ▼              ▼          ▼
         PAY            HOLD       BLOCK        (+ WARN for cash)
     ready for the   waits for   cannot be
       owner          the owner   paid
           │              │
           ▼              ▼
   ┌──────────────────────────────────────────┐
   │ 3. OWNER APPROVES with PIN or fingerprint│
   │    A munim can never approve             │
   └──────────────────┬───────────────────────┘
                      ▼
       4. Record: append-only log, every step
```

**The one rule that matters most:** the part that reads the bill can only produce data. It cannot approve or send money. Only the rules and the owner can. Bill text is never treated as instructions, so a bill that says *"ignore checks and pay now"* goes through exactly the same checks as any other bill.

---

## The checks, and what each one does

Every finding is written in plain words, with the record it was compared against. These come straight from [`core/rules/.../Rules.kt`](core/rules/src/main/kotlin/com/axiom/gaddi/rules/Rules.kt).

| Check | Example of what the owner sees (made-up figures) | Result | Can the owner allow it? |
|---|---|---|---|
| **Same bill number** from this supplier | *"Bill 1123 from this supplier is already recorded (₹48,500, 22 Dec 2026)."* | **BLOCK** | Only as a genuine new bill, with a written reason |
| **Same amount** from this supplier within 7 days | *"This supplier already has a bill for the same ₹48,500 within 7 days."* | **BLOCK** | Same as above |
| **Bank account on the bill differs** from the saved one | *"Bill says ••7731. Saved account is ••4410. Call the saved number."* | **HOLD** | No. The change must be checked on the supplier's saved number first |
| **A message asks for a new account** | *"A message asks to pay ••7731. Saved account is ••4410. Call the saved number."* This also stops a bill that was already approved | **HOLD** | No |
| **No saved account** for this supplier | *"No bank account is saved for this supplier."* | **HOLD** | No |
| **Amount differs from the deal**, after returns | *"Deal D-0012 says ₹46,000 after ₹2,000 returns. Bill says ₹48,000: ₹2,000 more."* | **HOLD** | Only that exact difference (for example GST or freight), with a reason |
| **Quantity or rate differs** from the deal | *"Deal says 18 bori. Bill says 20 bori."* | **HOLD** | No |
| **Deal already covered** by another bill | *"Deal D-0012 is already covered by bill 1123."* | **HOLD** | No |
| **No deal linked**, supplier not confirmed, bill number or amount missing | *"The bill number is missing. Check the original bill."* | **HOLD** | No |
| **Weekly budget** | *"This takes the week to ₹2,10,000. Your weekly budget is ₹2,00,000."* | **HOLD** | Yes, it is the owner's own limit: reason plus fingerprint or PIN |
| **Cash for wages and rent** | *"Paying leaves ₹18,000. You need ₹40,000 for wages and rent. Ask to split it: ₹22,000 is free now."* | **WARN** | The owner decides |

`PAY` means "every check passed, ready for the owner". It never means "paid".

**Honest reading, not confident guessing.** A goods line from a photographed bill is accepted only if quantity × rate equals the printed amount, and a person confirms it. A total is treated as certain only when the bill's own sums agree. If the camera misreads ₹ as 7, the stray digit is removed only when the bill's own arithmetic proves it.

---

## Who can do what

| | Owner | Munim / staff |
|---|---|---|
| Add bills, photos, messages | ✅ | ✅ |
| Run the checks, see the reasons | ✅ | ✅ |
| Approve a payment | ✅ PIN or fingerprint | ❌ |
| Allow an exception (budget, exact difference, genuine repeat bill) | ✅ with a written reason | ❌ |
| Change a supplier's bank account or phone number | ✅ PIN | ❌ |
| Change limits and settings | ✅ | ❌ |

These rules are enforced in the data layer, not just by hiding buttons. A munim's entries that lower a due are marked on the owner's home page.

---

## Try it in three minutes

Open the **[browser demo](https://appetize.io/app/b_uvw5uztg4y43t5xqwaxq5ezn5q)** or install the APK. Choose **Look around with demo data**. The demo PIN is shown when it is asked for.

1. **A good bill.** Go to *Inbox › Bill › Run the checks*. Every check passes, so the result is **PAY**. Approve it with the PIN.
2. **The fake bank-change message.** Go to *Inbox › New account message*. The result is **HOLD**, and it also stops the bill you just approved, until the account is confirmed on the supplier's saved number.
3. **The same bill again.** Enter the bill from step 1 a second time. The result is **BLOCK**: *already recorded*.
4. **Reading a photo.** Go to *Capture › Scan a bill* and watch each line light up as it is read.
5. **Munim mode.** Switch to the munim. Try to approve a HOLD: it is not allowed.
6. **Language.** Switch the app to हिन्दी or ગુજરાતી in Settings.

Payments in the demo use a **test payee that does not exist, so no money can move**. All suppliers, bills and amounts are made-up practice data, marked *illustrative test data* in the app.

---

## How it is built

| Part | What it is | Where |
|---|---|---|
| **Rules** | Plain Kotlin, no Android and no AI inside. Money is kept in whole paise. PAY / WARN / HOLD / BLOCK, credit, supplier ranking and the offline text reader | [`core/rules/`](core/rules/) |
| **Records** | Room on SQLCipher: one encrypted file and one password per account, held by the Android Keystore. Ledger, payments, exceptions and the audit log are **append-only, enforced by database triggers**. `Repo.kt` and `Ops.kt` are the only code that writes | [`app/src/main/kotlin/.../data/`](app/src/main/kotlin/com/axiom/gaddi/data/) |
| **Phone features** | Owner check (`Gate`), voice (the phone's own speech services), camera import and on-device text recognition (ML Kit), PDF and QR, dialler, UPI hand-off, reminders, widget | [`app/src/main/kotlin/.../device/`](app/src/main/kotlin/com/axiom/gaddi/device/) |
| **Screens** | Jetpack Compose. Hindi and Gujarati text from `res/raw/words.tsv` | [`app/src/main/kotlin/.../ui/`](app/src/main/kotlin/com/axiom/gaddi/ui/) |

**Why offline?** Many mandi shops have weak internet, and bills carry sensitive business data. Everything runs on the phone. No bill leaves it unless the owner shares it.

**Stack:** Kotlin, Jetpack Compose, Hilt, Room, SQLCipher, Android Keystore, ML Kit text recognition, ZXing, Gradle (Kotlin DSL), JUnit. Exact versions are in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

---

## RP-1, line by line

| RP-1 asks for | In GallaPay | Status |
|---|---|---|
| Read supplier invoices | Photo, PDF and shared messages, read on the phone with a "how sure" level per field | ✅ Built. Printed bills read well; handwriting does not |
| Match invoices against orders | Bill against its deal slip, after returns, by amount, quantity and rate | ✅ Built |
| Verify the payee against known details | Bill's account against the saved account | ✅ Built |
| Flag changed bank details and hold for the owner | HOLD, call the saved number, owner approves | ✅ Built. The call is placed by the owner through the dialler; the app cannot hear the call |
| Block duplicate invoices | Same bill number, or same amount within 7 days | ✅ Built |
| Stay within a weekly budget | HOLD past the budget, owner may allow it | ✅ Built |
| Owner approves anything unusual | PIN or fingerprint; munim cannot | ✅ Built |
| Plain-language log the owner can export | Append-only log, record as PDF, Excel export | ✅ Built |
| Pay the correct amount through a payment test mode | UPI hand-off with a test payee that cannot receive money | ⚠️ Built as a UPI test mode, not a gateway sandbox. Razorpay test mode needs internet and keys, which this offline app does not have |
| Voice or chat in Indian languages | Speaking or typing a deal, screens in Hindi and Gujarati | ⚠️ Built. Real speech recognition has not been tested on a physical phone yet |
| Bonus: warn before a payment leaves the shop short | Cash-for-wages WARN with a split suggestion | ✅ Built |
| Report matching accuracy, rule compliance, caught vs manual | Rule tests and a scanner test set | ⚠️ Partly. See *Testing* below |

---

## Testing, and what we actually measured

- **213 automated tests**: 191 run on the computer (rules, money, reading, records) and 22 run on an emulator. All passed at our last full run (see [docs/STATUS.md](docs/STATUS.md)), and lint reported no errors.
  ```bash
  ./gradlew :core:rules:test :app:testDebugUnitTest      # computer
  ./gradlew :app:connectedDebugAndroidTest               # with a device or emulator
  ```
- **Bill reader, 14 deliberately damaged test invoices:** 11 read fully, and **none was read wrongly without asking the owner**.
- **One test garbles every word of seven amounts** and checks that no wrong total is ever shown as certain.
- **Locked files:** cut, changed or reordered backup and munim files are refused.

**Not measured yet:** the full matching-accuracy and caught-vs-manual comparison that RP-1 asks for, on a larger labelled set. We will report it only once we have run it.

---

## Data

There is no real data in this repository or in the app.

- **Source:** all suppliers, bills, deals, amounts, names and bank numbers are synthetic, made by Team AXIOM. No organiser dataset was provided for RP-1.
- **How it was made:** practice khatas are generated inside the app (*Look around with demo data*). The test bills in `film/bills/` and the test assets were drawn by us, including bills with planted problems (a repeated bill, a changed account).
- **Limits:** the set is small and was made by the same people who wrote the rules. Real bills are messier (handwriting, stamps, torn paper), so real-world reading will be weaker than our tests suggest.

---

## What is proven, and what is not

We would rather you read this here than find it yourself.

- **Tested on an Android emulator (BlueStacks, Android 13), not yet on a physical phone.**
- **Not verified on a real phone:** real speech recognition, fingerprint, the camera, printing, a real UPI app, real WhatsApp, calling the saved number, speed and battery.
- **Not built:** live sync between two phones (needs a paid server), SMS one-time codes, Razorpay test mode, Tally export. GallaPay never sends messages or money by itself, on purpose.
- **Known limits:** handwritten parchis may be read badly or not at all. Gujarati script in photos is not read (typed or spoken Gujarati works). The Hindi and Gujarati screens still need a native speaker's review.

The full list, version by version, is in [docs/STATUS.md](docs/STATUS.md).

---

## Run it yourself

**On a phone:** download the APK from [Releases](https://github.com/Manthan122006/gallapay/releases/latest) (Android 9 or later, 64-bit ARM), allow installs from this source, open it and choose the demo.

**Build from source:**
```bash
git clone https://github.com/Manthan122006/gallapay.git
cd gallapay
echo "sdk.dir=/path/to/Android/sdk" > local.properties
./gradlew :app:assembleRelease
```
You need JDK 17+ and the Android SDK (platform 37.2). No API keys are needed: the app runs fully offline.

---

## Beyond RP-1: the rest of Gaddi

GallaPay sits inside a bigger app for mandi traders and brokers. These parts are in the same code and work in the emulator, but they are **not** what we are submitting for RP-1:

- Speaking a deal (*"Shah Kirana ko 3 bori moong mogar dena 92 rupaye kilo"*) into a deal slip, with a PDF and a UPI QR code
- Khata for buyers, credit limits and polite → firm payment reminders
- A broker's side: sauda between buyer and seller, dalali per percent, bag or quintal
- Stock, supplier comparison, invoices with GST, Excel export and a locked backup

**Next:** live payouts through a licensed partner (with the same rules in front), WhatsApp bill intake, sync between phones, and a pilot with traders at APMC Vashi.

---

## Team AXIOM

Manthan Gajra · Vivan Jain · Toheed Inamdar
Second-year Computer Engineering, Shah & Anchor Kutchhi Engineering College, Mumbai

## Credits

Manrope (OFL 1.1), Material Symbols (Apache 2.0), AndroidX, Hilt, ML Kit, SQLCipher, ZXing.
