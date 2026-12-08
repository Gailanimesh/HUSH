# Hush explainer video

Animated 38-second explainer, built from code. Wide (1920×1080) and vertical (1080×1920) cuts.

| File | What it is |
|---|---|
| `scene.html` | The animation, captions, sound-effect and narration cue times |
| `narration.json` | The voice-over lines, voice and speed |
| `voice.py` | Speaks each line with the local Kokoro model into `out/vo/` |
| `render.mjs` | Renders frames with Chrome, mixes sound and voice with ffmpeg |

## One-time setup

```powershell
python -m venv .venv
.venv\Scripts\python -m pip install kokoro-onnx soundfile
mkdir models
curl.exe -L -o models\kokoro-v1.0.onnx https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/kokoro-v1.0.onnx
curl.exe -L -o models\voices-v1.0.bin https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/voices-v1.0.bin
```

Needs Node 22+, ffmpeg and Chrome.

## Make the videos

```powershell
.venv\Scripts\python voice.py      # after changing narration.json, or pass another voice: voice.py am_michael
node render.mjs                    # wide cut      -> out/hush-explainer.mp4
node render.mjs --vertical         # vertical cut  -> out/hush-explainer-vertical.mp4
```

`--no-voice` renders without narration. `--stills 2,14` writes single frames for checking.
render.mjs warns if a narration line runs into the next one; move its time in `VO` in scene.html.

Voice: Kokoro-82M (Apache 2.0). Sound effects are synthesised by ffmpeg. No third-party audio.
