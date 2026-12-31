# What the film claims, and what stands behind it
Checked on 28 Dec 2026 by running the release app on Android 13. "Phone" means the team reported it working on their own phone; it was not seen here.

| Claim in the film | State | How it was checked |
|---|---|---|
| Reads a bill photo on the phone, no internet | Implemented and tested | Real text recognition on six demo bills and one Hindi bill. The app has no internet permission |
| Reads a Hindi bill | Implemented and tested | One clean printed sample from the gallery, all six fields. Handwriting not tested |
| Marks every word it used; asks when unsure | Implemented and tested | Seen on screen; Saturday's bill really was misread and really was questioned |
| Matching with the deal and returns | Implemented and tested | Monday |
| Duplicate BLOCK | Implemented and tested | Tuesday |
| Changed bank account HOLD, order in the bill ignored | Implemented and tested | Wednesday |
| Call to the supplier, and the answer | **Simulated**, said aloud and on screen | Wednesday |
| Payment and receipt | **Simulated**, said aloud and on screen | Thursday |
| Weekly budget, wage reserve, split | Implemented and tested | Friday, Saturday |
| Decide by voice, ask by voice | Implemented. Typed or tapped in the film, and the decision scenes say so | The emulator has no speech service. Phone |
| PIN approval | Implemented and tested | Seen. Fingerprint: Phone |
| Munim cannot approve | Implemented and tested | Seen, and refused where records are written (tests) |
| Record cannot be edited, PDF export | Implemented and tested | The database refuses edits (tests); the PDF reached Android's share screen |
| Hindi, Marathi, English | Implemented | Seen. Needs a native reader |
| 12 of 12, 0 of 8 | Measured | First run on 20 made-up **text** bills, `../data/DATA.md`. On screen: 125 of 160 fields read, 3 misread |
| Deal slips, credit limit, reminders, broker's deal, matching | Implemented in **Gaddi**, not in GallaPay's menus. Said aloud and on screen | Gaddi's own recordings |
| Licensed payments, account-name checks, APMC pilot | **Planned**, labelled so | Not built |

Not claimed: real payments, checking who owns an account, WhatsApp automation, accuracy on photos, users, money saved, certification.

## Found and fixed while filming
- The first screen still showed the old name in Hindi.
- "30/12I2026", "62, 000" and "48.000", all misread by the camera, now read correctly or are questioned.
