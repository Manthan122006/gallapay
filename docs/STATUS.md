# Status of 0.7.0, 20 Dec 2026

"Emulator" means BlueStacks, Android 13. Nothing has been checked on a physical phone yet.

| Master Plan module | In the app | Evidence |
|---|---|---|
| M1 Inbox | Messages, photos, PDFs and voice notes shared in, several at once | Emulator; voice-note sound decoding has a device test |
| M2 Orders and demand | Orders, "Aaj kya kharidna hai" | Rule and database tests, emulator |
| M3 Smart replies | Stock check, lower/keep/raise, 4 languages, text or voice | Tests, emulator. Voice output **not verified** |
| M4 Prices | Supplier lists, own rates, rate per type of buyer | Tests, emulator |
| M5 Deals and slips | Live slip, several goods on one slip, hamali and freight, margin, credit, PDF + QR, buyer reply attached by owner | Tests, emulator, QR scanned in a device test |
| M6 Buying and quality | Supplier score, poor-quality warning | Tests, emulator |
| M7 Stock and delivery | Stock from deals, delivery steps, returns, complaints | Tests, emulator |
| M8 Khata and credit | Limits, scorecard | Tests, emulator |
| M9 Collections | Day 0/3/7/15 reminders, owner sends each one | Tests, emulator; morning notification has a device test |
| M10 Safe payments | PAY/HOLD/BLOCK, account check, weekly budget and cash warnings | Tests, emulator; photo to HOLD repeated on the release APK offline |
| M11 Brokerage | Percent, per bag or per quintal, a different rate for each side, dalali bill with GST | Tests, emulator |
| M12 Billing | Invoice with many lines, HSN, its own GST rate per line, amount in words, bank details, printing | Tests; the no-tax invoice in the emulator |
| M13 Munim mode | On the same phone, or on their own phone with no server: locked files go between the two phones by WhatsApp. Cannot approve or change accounts and limits | Tests on every blocked action; the two-phone round trip and a tampered phone in a device test |
| M14 Reports, record, widget | Profit, today, cash ahead, record PDF, widget | Emulator; the widget's layout has a device test |

## What 0.7.0 added: straight to the person's WhatsApp
Deal slips, invoices, statements, dalali bills, replies, rates, reminders (text or voice) and the goods photo open that person's own chat, ready to send. The owner presses send in WhatsApp; Gaddi never does. A sauda has one button for the buyer and one for the seller. The number is shown under each button, and "Send another way" still offers every app.
- No mobile number saved, or a demo number: Gaddi asks once and keeps it. Landlines and doubtful numbers never open a chat. Replacing a saved number, or adding a supplier's, needs the owner, because that number also proves a bank account change.
- WhatsApp and WhatsApp Business both work. If both are on the phone Gaddi asks once; Settings can change it.
- Text uses WhatsApp's documented `wa.me` link. Files use the undocumented `jid` extra: if an update stops reading it, WhatsApp shows its own contact list with the file attached.

Proof: tests, and in the emulator a stand-in app that showed the right number and opened the slip, invoice and statement PDFs. **Not tried with the real WhatsApp, and the voice note was not tried end to end** (the emulator has neither).

## What 0.6.1 added: scan the bill and pay
The QR on sale slips, invoices and dalali bills is now a UPI payment code (`upi://pay`) with the owner's UPI ID, name, bill number and what is still owed on that bill. Any UPI app opens it. A paid bill goes back to the plain details code. Above 1 lakh rupees the amount is left for the buyer to type. The party page shows the same for the whole balance. Changing the UPI ID always needs the owner's PIN.
Proof: the link is decoded back from the drawn slip and invoice in a device test; amounts after part payments, GST and returns have tests. **No real payment has been made, and no UPI app has scanned it yet.** Gaddi cannot see that money arrived; the owner writes it down.

## What 0.6.0 added: ready for every day
| Need | Now | Proof |
|---|---|---|
| A lost phone meant a lost khata | One locked backup file with records and photos, kept wherever the owner likes. Restores on any phone with the same PIN | Device test and by hand in the emulator: made, khata changed, restored |
| One kind of goods per deal | Up to 30 on one slip, with hamali, freight or packing. One khata line, one bill, one invoice | Repo tests, emulator |
| Dalali only in percent | Percent, per bag or per quintal; buyer and seller may differ | Repo tests, emulator |
| Trader or broker, never both | "I do both" at sign-up or in Settings | Repo test, emulator |
| Munim only on the owner's phone | Their own phone, linked by a file and a code read out by phone | Device test of the whole round trip |
| Munim's entries were not pointed out | "What the munim wrote" on the home page, money that lowers a due is marked | Test, emulator |
| Typing a supplier's goods again | Goods lines are read from the bill. A line is taken only if quantity x rate makes the printed amount, and a person confirms | Rule tests, a drawn bill through the camera reader |
| The shop's computer | Excel file of the khata, printing to any printer the phone reaches, old parties and balances brought in from Excel or CSV | Tests; the Excel file opened in a second program |

**How the files are locked.** AES-256-GCM in numbered pieces, key from the password by PBKDF2 (310,000 rounds) with a new salt each time. Cut, changed or reordered files are refused. The munim's copy has no owner PIN in it, and from their entries the owner's phone drops limits, approvals, verified accounts and settings.

Not done: live sync between phones (needs a paid server), direct export to Tally, credit notes, e-way bills and e-invoices, dalali slabs, a paid plan inside the app.

## What 0.5.0 added: Trader or Broker
Sign-up now asks "What do you do in the mandi?". The choice can be changed in Settings; saved deals stay as they are. The two demo khatas can be switched from the demo bar.

| | Trader | Broker |
|---|---|---|
| A deal | A sale or a purchase with one party | A sauda (SD-0001) with a buyer and a seller |
| In the khata | The price of the goods | Only the dalali, from the buyer, the seller or both |
| Home | To get and to pay, bills, what to buy | Dalali to collect, earned this month, buyers ready to match, late payments |
| Own tools | Stock, supplier bills and PAY/HOLD/BLOCK, own rates, margin, invoices | Match buyers with sellers, payments to follow, dalali by buyer, seller and goods |
| Both | Speaking a deal, messages, photos, khata, WhatsApp slips and reminders, languages, munim, record | Same |

Before this, a broker's deal put the whole price of the goods in the khata as money owed to the broker.
A munim of a broker writes saude and follows payments but cannot see the dalali earned.

## What 0.4.2 fixed
On one printed bill the camera read "Twenty" as "Tventy". The amount in words then said 7,450, and Gaddi believed it over the printed 27,450 without asking. Now a printed line or sum that agrees with the total always wins, a number next to an unreadable word is ignored, and words alone can only suggest an amount for the owner to check. A test garbles every word of seven amounts and allows no wrong total to look certain.

## What 0.4.1 fixed: reading bills without help
A real designed bill showed only a wrong amount. Now the supplier (even one not saved yet), bill number, date, pay-by date, account and amount are filled in.
- The camera reads ₹ as 7, so ₹1,32,300 became ₹71,32,300. The stray digit is removed only when the bill's own sums or its amount in words prove it.
- Dates with month names, "No. :" with a space, headings above their values, payment terms in days, and old balances (always shown for a look).
- A new supplier is saved when the checks run. The phone on the bill is never saved, because it must not be able to prove its own bank account.
- The customer on the bill, or a saved supplier with a similar name, is never taken for the sender.

## What 0.4.0 fixed (audit of 18 Dec 2026)
| Found | Now |
|---|---|
| Khata reopened without a PIN after Android closed the app | The PIN is always asked; only turning the phone does not ask |
| A bill with GST, freight or rounding could never be paid | The owner may accept that exact difference with a reason and PIN. Repeat bills, changed accounts, quantity and rate differences still stop it |
| Credit ignored an advance | The advance is counted first |
| Misread totals looked certain | Counts such as "Total Bags" are not money; a photo's total is certain only when the bill's own sums agree; tilted and sideways bills are straightened |
| A wrong deal could not be undone | The owner can cancel it with a reason. It leaves the khata, stock and reports, and stays in the record |
| The chosen buyer vanished when speaking | Kept, unless someone else is named, which is shown for a look |
| Huge numbers crashed the app | A message instead |
| "2760 ka bhav" was not understood | Understood; Gaddi then asks "per what?" |

Scanner, 14 damaged test invoices: 11 read fully (was 8), none wrong without asking (was 2).

## What 0.3.0 fixed
| Reported | Cause found | Proof of the fix |
|---|---|---|
| Slide to approve hangs | Each finger movement started its own animation; the last one cancelled the approval. A quick slide registered 0 of 15 times in the emulator | 60 of 60, with real touch events, including an instant lift. One action per slide; cancel, wrong PIN and turning the phone all recover |
| Hindi and Gujarati "not downloaded" | Gaddi insisted on offline-only recognition | Online-capable service first, then each other service by itself, then the phone's voice window, then typing. A silent service is dropped after 6 seconds |
| No login | None existed | Number and PIN per account, hashed, slowed after 5 wrong tries, own encrypted file. Logout, switching, munim |

Tests: 191 on the computer, 22 in the emulator, all passing. Lint has no errors.
Upgrade: a khata made in the 0.5.0 release opened in the 0.6.0 release, offline, with the same balance. Printing reached Android's print screen, but the emulator has no print app, so no page has been printed.

## Not verified, needs a phone
Fingerprint, **real speech recognition** (the emulator has no speech service, so stand-in services returned the text), resetting a forgotten PIN, spoken replies, the camera, printing, a UPI app scanning the payment QR, files going over WhatsApp between two real phones, opening a person's chat in the real WhatsApp, calling the saved number, a real UPI app, placing the widget, speed and battery.

## Not built, and why
- Gemma and IndicConformer: need the test phone's specs. The reader is pattern based; voice uses the phone's own speech service.
- SMS codes (OTP): the screens and steps are ready, but no SMS service is set up, so Gaddi says the number is not verified. Needs a Firebase project on the paid Blaze plan; see `Otp` in `Accounts.kt`.
- Live sync between two phones, two-sided confirmation link: need a server account.
- Razorpay test mode: needs keys and internet, which the app does not have.
- Automatic replies, automatic payments, automatic call-recording import: Gaddi never sends or pays by itself.

## Known limits
- Handwritten parchi may be read badly or not at all. Gujarati script in photos is not read; typed or spoken Gujarati works.
- Turning a voice note into text needs Android 13 and a speech service that accepts files. On older phones the note can be played and typed.
- Bill photos and voice notes sit in private app storage but are not inside the encrypted database.
- "Called" means the dialler was opened. Gaddi cannot hear the call; the owner confirms the answer.
- The owner must make the backup; Gaddi has no internet, so it can only remind (home page and Monday mornings). A forgotten backup password cannot be recovered.
- The Excel file is not locked. A munim removed from the app still has the last copy on their own phone.
- If the owner and the munim write the same deal on both phones, both are kept; Gaddi cannot tell. A cancelled deal with a bill or invoice needs that settled first.
- One bill per purchase. Hindi and Gujarati screens were written by Gaddi's makers and need a native speaker's review. Slips, invoices and the record stay in English.
- GST rates and the split follow what the owner enters. Have an accountant check an invoice before real use.
- Screenshots of real data are blocked on purpose; practice data can be captured.

## Decisions for the team
- Practice rates, quality and bills are placeholders marked "illustrative test data".
- Supplier score weights (price 40, quality 40, regularity 20) are our choice; the Master Plan gives no split.
- Added safeguard: a purchase already covered by one bill puts a second bill on HOLD.
- The owner may allow a bill past their own weekly budget or cash limit, with a reason and their fingerprint. It clears nothing else.
- UPI test mode uses a payee that does not exist, so money cannot move.
- A PIN reset with the phone's lock holds payments for 24 hours if a munim also uses that phone. Fingerprint approval is off there too.
- The launcher icon is a placeholder.
