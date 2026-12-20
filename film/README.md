# Gaddi film

The product film, 3:12, narrated in Hinglish with English captions. The finished videos are in `../outputs`.

| File | What it is |
|---|---|
| `script.json` | The narration, line by line |
| `cut.py` | The edit: which app clip plays at which second |
| `index.html`, `assets/art.js` | Motion graphics and the drawn market |
| `audio.py` | Cuts the music, makes market sound and effects, and mixes everything |
| `rec.py` | Records the real app from the emulator |
| `clips/` | The app recordings |
| `captions.srt` | Subtitles |

Everything on the phone is the real app running on its demo data. Long pauses are shortened and cuts are made between steps; nothing on the phone screen is drawn or faked, except one sample phone number that is covered. The emulator has no speech engine or WhatsApp, so the reminder uses a ready-made voice saying the words Gaddi wrote, and the WhatsApp chats are drawn and labelled as illustrations.

Rebuild: `npm install`, then `python3 cut.py`, `audio.py` (needs kokoro-onnx, soundfile, scipy and the `KOKORO` model folder), then `npx hyperframes render . -o render/gaddi.mp4 -f 30` with `HYPERFRAMES_FFMPEG_PATH` and `HYPERFRAMES_FFPROBE_PATH` set. `python3 look.py out.jpg 4 10 60 120` shows single frames quickly.

Made with HyperFrames (Apache 2.0), FFmpeg, Kokoro voice (Apache 2.0), Whisper (MIT, used to check the narration) and the Manrope font (OFL). No stock footage.

Music: "Vadodora" and "Vadodora Chill Mix" by Kevin MacLeod (incompetech.com), licensed under Creative Commons: By Attribution 4.0, https://creativecommons.org/licenses/by/4.0/. Edited and sped up by 8%. Keep the credit on the end card, and add it to the description when uploading. Put both MP3s in `audio/music/` to rebuild.

## Script for a human narrator
| Start | Hinglish | English caption |
|---|---|---|
| 0:01.2 | सुबह के छह बजे। वाशी मार्केट जाग चुका है। | Six in the morning. Vashi market is already awake. |
| 0:05.3 | ट्रक आ रहे हैं, सौदे हो रहे हैं, और फ़ोन रुकता ही नहीं। | Trucks arrive, deals are made, and the phone never stops. |
| 0:10.3 | ऑर्डर मैसेज में। बिल काग़ज़ पर। और उधार, सिर्फ़ याद में। | Orders in messages. Bills on paper. And credit, only in his memory. |
| 0:15.2 | बस एक ग़लत पेमेंट, और पैसे गए। | One wrong payment, and the money is gone. |
| 0:20.5 | मिलिए गद्दी से। मंडी का पूरा कारोबार, एक ही जगह। | Meet Gaddi. The whole mandi business, in one place. |
| 0:24.6 | आप ट्रेडर हैं, या ब्रोकर? गद्दी आपके काम के हिसाब से ढल जाती है। | Are you a trader, or a broker? Gaddi fits itself to your work. |
| 0:32.0 | एक नज़र में देखिए, कितना लेना है, कितना देना है, और पहले क्या करना है। | See at a glance what to collect, what to pay, and what to do first. |
| 0:38.6 | नया ऑर्डर? बस बोलिए, या लिख दीजिए। गद्दी पूरी डील स्लिप भर देती है। | A new order? Just say it, or type it. Gaddi fills in the whole deal slip. |
| 0:45.2 | शाह किराना का उधार लिमिट से ऊपर जा रहा है। गद्दी माल देने से पहले ही बता देती है। | Shah Kirana is going over the credit limit. Gaddi warns him before the goods leave. |
| 0:53.2 | स्लिप तैयार है। अब इसे सीधे वॉट्सऐप पर भेज दीजिए। | The slip is ready. Now send it straight to WhatsApp. |
| 0:59.6 | सप्लायर का बिल आया? फ़ोटो लीजिए। गद्दी बिना इंटरनेट के पूरा बिल पढ़ लेती है। | A supplier's bill? Take a photo. Gaddi reads the whole bill, with no internet. |
| 1:06.8 | बिल नया है। खाता सही है। सौदा भी मिलता है। मतलब, पेमेंट कर सकते हैं। | The bill is new. The account is right. The deal matches. So it is safe to pay. |
| 1:13.2 | मंज़ूरी सिर्फ़ मालिक देता है। गद्दी अपने आप कभी पैसे नहीं भेजती। | Only the owner approves. Gaddi never sends money by itself. |
| 1:20.2 | वही बिल फिर से आया? ब्लॉक। | The same bill again? Blocked. |
| 1:24.5 | अब यह बिल देखिए। वही सप्लायर, वही माल। सब सही लग रहा है। | Now look at this one. Same supplier, same goods. It all looks right. |
| 1:30.2 | लेकिन बैंक खाता बदल गया है। गद्दी कहती है, रुकिए। | But the bank account has changed. Gaddi says, stop. |
| 1:36.6 | पहले उस नंबर पर फ़ोन कीजिए, जो आपने खुद सेव किया था। | First call the number you saved yourself. |
| 1:43.1 | किसी के पैसे बाकी हैं? अब गद्दी खुद बोलकर याद दिलाती है। | Someone owes you money? Now Gaddi speaks the reminder for you. |
| 1:55.4 | यही आवाज़ सीधे वॉट्सऐप पर भेजिए। हिंदी, गुजराती, मराठी, या इंग्लिश में। | Send that voice straight to WhatsApp. In Hindi, Gujarati, Marathi or English. |
| 2:02.5 | डील स्लिप, इनवॉइस, आज का भाव। सब कुछ वॉट्सऐप पर शेयर कीजिए। | Deal slips, invoices, today's rates. Share it all on WhatsApp. |
| 2:09.1 | और पैसे लेने हैं? बिल का क्यूआर दिखाइए। रकम पहले से भरी है। ग्राहक अपने यूपीआई ऐप से स्कैन करे। और पैसे आते ही, खाते में लिख लीजिए। | Time to get paid? Show the QR on the bill. The amount is already in it, so the buyer scans it with their UPI app. When the money arrives, write it in the khata. |
| 2:22.3 | और अगर आप ब्रोकर हैं? एक सौदे में दोनों तरफ़, और दलाली का हिसाब अपने आप। | And if you are a broker? Both sides in one sauda, and the dalali worked out by itself. |
| 2:29.0 | किसको माल चाहिए, और किसके पास है, गद्दी मिलान दिखाती है। | Who wants goods, and who has them: Gaddi shows the match. |
| 2:34.4 | और खरीदार ने पैसे नहीं दिए, तो याद भी दिलाती है। | And if the buyer has not paid, it helps you remind them. |
| 2:40.1 | एक पर्ची में कई माल। मुनाफ़ा, और हर ग्राहक का पूरा खाता। फ़ोन खो जाए, तो बैकअप तैयार। और कंप्यूटर के लिए, एक्सेल भी। | Several goods on one slip. Profit, and every buyer's khata. Lost your phone? The backup is ready. And Excel, for the computer. |
| 2:50.3 | मुनीम अपने फ़ोन से भी एंट्री कर सकता है, लेकिन पेमेंट की मंज़ूरी नहीं दे सकता। | The munim can make entries from their own phone too, but cannot approve a payment. |
| 2:57.6 | कम उलझन। सुरक्षित फ़ैसले। और पूरा कंट्रोल, आपके हाथ में। | Less confusion. Safer decisions. And full control, in your hands. |
| 3:05.0 | गद्दी। बिज़नेस का भरोसा, एक नज़र में। | Gaddi. Business ka Bharosa, Ek Nazar Mein. |
