# The test bills

60 made-up bills with the right answer written beside each one. No real shop, supplier, phone or account is in them.

| Set | Bills | Labels | Problems planted |
|---|---|---|---|
| First | `bills/01.txt` to `40.txt` | `labels.csv` | 26 |
| Second, other layouts | `bills/f01.txt` to `f20.txt` | `labels-fresh.csv` | 12 |

Languages: English, Hindi, Marathi and Hinglish. Problems: returned goods, higher rate, extra quantity, paid twice, new bank account, orders hidden in the bill, budget, wages, extra charges, a near-copy of a paid bill, no purchase on record, different goods.

Each label row holds what the bill says, the shop's own record, and the expected decision and rule.

## Results
[results.md](results.md) is written by a test each time it runs.

The first set is not a fair score for the reader: we saw its misses and improved the reader. So we made the second set in new layouts and ran it once before touching anything:

| Second set, first run | Result |
|---|---|
| Fields read correctly without help | 125 of 160 |
| Fields the app stopped and asked for | 17 of 160 |
| Fields it could not read, said so, and carried on without | 15 of 160 |
| Fields read wrongly without a warning | 3 of 160 |
| Decisions that follow the written rules | 19 of 20 |
| Planted problems stopped | 12 of 12 |
| Good bills stopped by mistake | 0 of 8 |

The 3 wrong fields were bill numbers read short, such as 267 for INV267. One of them turned a BLOCK into a HOLD. We fixed that afterwards, so the newer figures for this set are not a fair first try either. **Quote the table above.**

## What this does not prove
- The bills are **text, not photos**. This measures finding the fields and applying the rules, not the camera.
- The same team wrote the bills, the labels and the rules.
- When the app asks for a field, the test types the right answer. A tired person may not.
- 60 bills is a small number.

## Still to measure: the same job by hand
Not done, so no number is given. Give a person the same 20 bills and the shop's records on paper, without the app. Write down the problems they catch and the minutes they take. Do it with at least three people who have not seen the labels.
