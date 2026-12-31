# Measured on labelled bills

Written by `MeasureTest`, not by hand. Run `./gradlew :app:testDebugUnitTest --tests '*MeasureTest*'` to make it again. What this does and does not prove is in [DATA.md](DATA.md).

## First set, used to improve the reader (40 bills)

| Measure | Result |
|---|---|
| Fields read correctly without help | 320 of 320 |
| Fields the app stops and asks for | 0 of 320 |
| Fields it could not read, said so, and carried on without | 0 of 320 |
| Fields read wrongly without a warning | 0 of 320 |
| Bills where every field was read without help | 40 of 40 |
| Decisions that follow the written rules | 40 of 40 |
| Planted problems stopped | 26 of 26 |
| Planted problems stopped for the right reason | 25 of 26 |
| Good bills stopped by mistake | 0 of 14 |

| Field | Correct | Asked | Left empty | Wrong |
|---|---|---|---|---|
| supplier | 40 | 0 | 0 | 0 |
| bill number | 40 | 0 | 0 | 0 |
| amount | 40 | 0 | 0 | 0 |
| date | 40 | 0 | 0 | 0 |
| account | 40 | 0 | 0 | 0 |
| quantity | 40 | 0 | 0 | 0 |
| rate | 40 | 0 | 0 | 0 |
| goods | 40 | 0 | 0 | 0 |

### Every miss

- 38.txt: stopped without SIMILAR_BILL: [DUPLICATE_AMOUNT]

## Second set, new layouts. The first run, before any fixing, is in DATA.md (20 bills)

| Measure | Result |
|---|---|
| Fields read correctly without help | 140 of 160 |
| Fields the app stops and asks for | 5 of 160 |
| Fields it could not read, said so, and carried on without | 15 of 160 |
| Fields read wrongly without a warning | 0 of 160 |
| Bills where every field was read without help | 13 of 20 |
| Decisions that follow the written rules | 20 of 20 |
| Planted problems stopped | 12 of 12 |
| Planted problems stopped for the right reason | 12 of 12 |
| Good bills stopped by mistake | 0 of 8 |

| Field | Correct | Asked | Left empty | Wrong |
|---|---|---|---|---|
| supplier | 20 | 0 | 0 | 0 |
| bill number | 17 | 3 | 0 | 0 |
| amount | 20 | 0 | 0 | 0 |
| date | 20 | 0 | 0 | 0 |
| account | 18 | 2 | 0 | 0 |
| quantity | 15 | 0 | 5 | 0 |
| rate | 15 | 0 | 5 | 0 |
| goods | 15 | 0 | 5 | 0 |

### Every miss

- f02.txt: asked for the bill number
- f02.txt: could not read the quantity, and only said so
- f02.txt: could not read the rate, and only said so
- f02.txt: could not read the goods, and only said so
- f05.txt: asked for the account
- f08.txt: could not read the quantity, and only said so
- f08.txt: could not read the rate, and only said so
- f08.txt: could not read the goods, and only said so
- f12.txt: could not read the quantity, and only said so
- f12.txt: could not read the rate, and only said so
- f12.txt: could not read the goods, and only said so
- f13.txt: asked for the bill number
- f13.txt: could not read the quantity, and only said so
- f13.txt: could not read the rate, and only said so
- f13.txt: could not read the goods, and only said so
- f16.txt: asked for the account
- f20.txt: asked for the bill number
- f20.txt: could not read the quantity, and only said so
- f20.txt: could not read the rate, and only said so
- f20.txt: could not read the goods, and only said so
