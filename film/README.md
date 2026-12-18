# Gaddi film

The three-minute product film. The finished videos are in `../outputs`.

| File | What it is |
|---|---|
| `script.json` | The narration, line by line |
| `cut.py` | The edit: which app clip plays at which second |
| `index.html`, `assets/art.js` | Motion graphics and the drawn market |
| `audio.py` | Music, market sound, effects and the mix, all made here |
| `rec.py` | Records the real app from the emulator |
| `clips/` | The app recordings |
| `captions.srt` | Subtitles |

Everything on the phone is the real app running on its demo data. Long pauses are shortened and cuts are made between steps; nothing on the phone screen is drawn or faked, except one sample phone number that is covered.

Rebuild: `npm install`, then `python3 cut.py`, `audio.py` (needs kokoro-onnx, soundfile, scipy and the `KOKORO` model folder), then `npx hyperframes render . -o render/gaddi.mp4 -f 30` with `HYPERFRAMES_FFMPEG_PATH` and `HYPERFRAMES_FFPROBE_PATH` set. `python3 look.py out.jpg 4 10 60 120` shows single frames quickly.

Made with HyperFrames (Apache 2.0), FFmpeg, Kokoro voice (Apache 2.0), Whisper (MIT, used to check the narration) and the Manrope font (OFL). No stock footage or stock music.

## Script for a human narrator
| Start | Line |
|---|---|
| 0:02.4 | Six in the morning. APMC Vashi is already awake. |
| 0:07.2 | Trucks arrive. Traders negotiate. The phone never stops ringing. |
| 0:12.8 | For Rameshbhai, a grain trader, the day is a string of decisions. And every one of them is money. |
| 0:20.4 | Customer orders are buried in messages. Bills come on paper. Credit lives in his memory. |
| 0:27.6 | And one wrong payment can cost him real money. |
| 0:34.6 | Meet Gaddi. The whole business of a mandi trader, in one place. |
| 0:43.0 | One look, and he knows what he will get, what he must pay, and what needs him today. |
| 0:50.7 | A new order. He says it, or types it, just the way he talks. Gaddi fills in the deal slip: buyer, goods, quantity, rate and total. |
| 1:01.4 | But Shah Kirana already owes twenty seven thousand six hundred. This deal would cross the credit limit. So Gaddi warns him, before the goods leave. The decision stays his. |
| 1:16.0 | Now, a supplier's bill. He takes a photo. With no internet, Gaddi reads the supplier, bill number, dates, account and amount. |
| 1:26.6 | Then fixed rules check it. Is it new? Is the account right? Does it match the purchase? Everything agrees. Pay. |
| 1:36.4 | He approves with his PIN, and Gaddi hands over to his UPI app. Gaddi never moves money by itself. |
| 1:46.4 | The same bill comes again. Blocked. |
| 1:51.4 | Then, this one. Same supplier. Same goods. Everything looks right. |
| 1:57.9 | But the bank account has changed. Gaddi says, hold. |
| 2:04.6 | Call the number you already trust, before you pay. |
| 2:10.6 | And the rest of the day? He can compare suppliers on price and quality. Know what to buy today. Send a reminder to buyers who owe. |
| 2:20.4 | Track dalali, profit, and the full khata of every buyer. Each step is kept in a record that nobody can edit. |
| 2:29.8 | The munim can write entries, but can never approve a payment. |
| 2:35.4 | And it all works in English, Hindi, and Gujarati. |
| 2:42.2 | Less confusion. Safer decisions. And a trader who stays in control. |
| 2:51.6 | Gaddi. Business ka Bharosa, Ek Nazar Mein. |
