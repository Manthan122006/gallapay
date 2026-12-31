# Status of 1.0.0, 28 Dec 2026

"Test" means an automatic test on a computer. "Walk" means a test that opens the real app screens and presses the real buttons, with stand-ins for the camera's text reading and the encrypted database. The release app also ran on Android 13 in a clean emulator on 28 Dec 2026: all six days, a Hindi bill from the gallery, three languages, the munim's view and the PDF export, with the real text reader and the real encrypted database. The team reports voice working on their own phone.

| Module | State | Proof |
|---|---|---|
| Dashboard | Works | Walk |
| Taking in a bill | Photo, gallery, PDF, shared file, speech, by hand | Reading rules: tests. Photo reading: emulator. Live camera: **not verified here** |
| Matching with the purchase | Goods, quantity, rate, returns, charges | Tests, walk |
| Duplicate protection | Same number or same document BLOCK, look-alikes HOLD | Tests, walk |
| Bank account change | HOLD, old and new side by side, call on the saved number, owner decides | Tests, walk |
| Weekly budget and wages | HOLD with the shortfall and a split | Tests, walk |
| Owner approval | Approve, correct the amount, split, hold, reject, ask the munim | Tests, walk |
| Munim limits | Refused where records are written | Tests, walk |
| Simulated payment | Success, failed, pending, receipt, history | Tests; success also in the walk |
| Record | Search, filter, PDF | Search screen in the walk; the PDF reached the share screen |
| Hindi and Marathi | Main screens | A walk fails on leftover English. **Needs a native reader** |

228 tests pass: core rules and app together.

## Check on a real phone before the demo
1. Install, open the demo, play all six days. The app draws each bill and really reads it, so this also tests the camera's text reading.
2. Photograph a printed bill.
3. Ask a question by voice in Hindi, Marathi and English.
4. Approve with a fingerprint in a real account, not the demo.
5. Send a PDF bill to GallaPay from WhatsApp.

## Known limits
- Handwritten bills may be read badly or not at all.
- One bill is matched to one purchase, with one kind of goods.
- The available cash is what the owner typed. No bank is connected.
- The owner's and munim's phones do not sync by themselves.
- Voice needs a speech service on the phone. Some phones send speech to that service's maker.
- Bill photos are in the app's private storage but outside the encrypted database.
- Upgrading a Gaddi database to version 7 has no test. GallaPay installs as a separate app, so this matters only for a restored Gaddi backup.
- The APK uses a debug key. A store release needs a real one.
