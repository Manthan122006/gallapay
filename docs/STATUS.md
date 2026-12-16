# Status of 0.2.0, 16 Dec 2026

"Emulator" means BlueStacks, Android 13. Nothing has been checked on a physical phone yet.

| Master Plan module | In the app | Evidence |
|---|---|---|
| M1 Inbox | Messages, photos, PDFs and voice notes shared in, several at once | Emulator; voice-note sound decoding has a device test |
| M2 Orders and demand | Orders, "Aaj kya kharidna hai" | Rule and database tests, emulator |
| M3 Smart replies | Stock check, lower/keep/raise, 4 languages, text or voice | Tests, emulator. Voice output **not verified** |
| M4 Prices | Supplier lists, own rates, rate per type of buyer | Tests, emulator |
| M5 Deals and slips | Live slip, margin, credit, PDF + QR, buyer reply attached by owner | Tests, emulator, QR scanned in a device test |
| M6 Buying and quality | Supplier score, poor-quality warning | Tests, emulator |
| M7 Stock and delivery | Stock from deals, delivery steps, returns, complaints | Tests, emulator |
| M8 Khata and credit | Limits, scorecard | Tests, emulator |
| M9 Collections | Day 0/3/7/15 reminders, owner sends each one | Tests, emulator; morning notification has a device test |
| M10 Safe payments | PAY/HOLD/BLOCK, account check, weekly budget and cash warnings | Tests, emulator; photo to HOLD repeated on the release APK offline |
| M11 Brokerage | Per deal, settled or not | Tests, emulator |
| M12 Billing | Invoice with GST split | Tests; the no-tax invoice in the emulator |
| M13 Munim mode | **Not built.** Needs a server and login | |
| M14 Reports, record, widget | Profit, today, cash ahead, record PDF, widget | Emulator; the widget's layout has a device test |

Tests: 71 on the computer, 10 in the emulator, all passing. Lint has no errors.
Upgrade: a khata made in 0.1.0 opened in the 0.2.0 release with the same balance.

## Not verified, needs a phone
Fingerprint or PIN approval and app lock, voice to text, spoken replies, the camera, calling the saved number, a real UPI app, placing the widget, speed and battery.

## Not built, and why
- Gemma and IndicConformer: need the test phone's specs. The reader is pattern based; voice uses the phone's own speech service.
- Munim sync, two-sided confirmation link: need a server account.
- Razorpay test mode: needs keys and internet, which the app does not have.
- Automatic replies, automatic payments, automatic call-recording import: Gaddi never sends or pays by itself.

## Known limits
- Handwritten parchi may be read badly or not at all. Gujarati script in photos is not read; typed or spoken Gujarati works.
- Turning a voice note into text needs Android 13 and a speech service that accepts files. On older phones the note can be played and typed.
- Bill photos and voice notes sit in private app storage but are not inside the encrypted database.
- "Called" means the dialler was opened. Gaddi cannot hear the call; the owner confirms the answer.
- One bill per purchase. Screens are in English with mandi words.
- GST rates and the split follow what the owner enters. Have an accountant check an invoice before real use.
- Screenshots of real data are blocked on purpose; practice data can be captured.

## Decisions for the team
- Practice rates, quality and bills are placeholders marked "illustrative test data".
- Supplier score weights (price 40, quality 40, regularity 20) are our choice; the Master Plan gives no split.
- Added safeguard: a purchase already covered by one bill puts a second bill on HOLD.
- The owner may allow a bill past their own weekly budget or cash limit, with a reason and their fingerprint. It clears nothing else.
- UPI test mode uses a payee that does not exist, so money cannot move.
- The launcher icon is a placeholder.
