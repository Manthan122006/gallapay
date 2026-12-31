# GallaPay demo film
4:42, narrated in Hinglish like the Gaddi film, English captions burned in. The finished film is `../outputs/GallaPay_Demo.mp4`.

| File | What it is |
|---|---|
| `script.py` | Every spoken line, its caption, voice and the pause before it |
| `vo.py`, `check_vo.py` | Make the voices (needs internet); check them with Whisper |
| `rec.py` | Records the real app from the emulator |
| `cut.py` | The edit: which clip plays on which line. Also writes the captions |
| `index.html`, `film.js`, `assets/art.js` | The pictures and their motion, built with HyperFrames |
| `audio.py` | Voice, music, market sound and effects |
| `look.py` | Fast preview: `python3 look.py out.jpg 4 10 60 120` |
| `STORYBOARD.md`, `SCRIPT.md` | The plan |
| `VERIFICATION.md`, `ASSETS.md` | What is proven, and licences |

## Change something
1. **Words:** edit `script.py`, run `vo.py`.
2. **A person's voice:** record each line in `SCRIPT.md` as `audio/vo/<id>.wav`, then update the lengths with `python3 vo.py --lengths`.
3. Then `cut.py`, `audio.py` and render. Pictures, captions and effects follow the voice.

```
export FFMPEG=/path/to/ffmpeg HYPERFRAMES_FFMPEG_PATH=/path/to/ffmpeg HYPERFRAMES_FFPROBE_PATH=/path/to/ffprobe
pip install edge-tts soundfile scipy faster-whisper pillow playwright
python3 vo.py && python3 cut.py && python3 audio.py
npx hyperframes render . -o render/film.mp4 -f 30
```
1920 x 1080, 30 fps, H.264 and AAC stereo, about 4 minutes to render on an M4.

Recordings, sound and video files are too large for Git and stay on this Mac.
