"""Speak every line in narration.json with the local Kokoro model.

Writes out/vo/<id>.wav (trimmed of leading/trailing silence) and
out/vo/durations.json, which scene.html reads to time captions and scenes.

    .venv/Scripts/python voice.py            # all lines, voice from narration.json
    .venv/Scripts/python voice.py am_michael # try another voice
"""
import json
import sys
from pathlib import Path

import numpy as np
import soundfile as sf
from kokoro_onnx import Kokoro

here = Path(__file__).parent
cfg = json.loads((here / "narration.json").read_text(encoding="utf-8"))
voice = sys.argv[1] if len(sys.argv) > 1 else cfg["voice"]
out = here / "out" / "vo"
out.mkdir(parents=True, exist_ok=True)

kokoro = Kokoro(str(here / "models" / "kokoro-v1.0.onnx"), str(here / "models" / "voices-v1.0.bin"))
durations = {}
for line in cfg["lines"]:
    samples, rate = kokoro.create(line["text"], voice=voice, speed=cfg["speed"], lang="en-us")
    loud = np.flatnonzero(np.abs(samples) > 0.01)
    if loud.size:  # trim silence, keep a few ms so words don't clip
        pad = int(rate * 0.03)
        samples = samples[max(0, loud[0] - pad): loud[-1] + pad]
    sf.write(out / f"{line['id']}.wav", samples, rate)
    durations[line["id"]] = round(len(samples) / rate, 3)
    print(f"{line['id']:8} {durations[line['id']]:5.2f}s  {line['text']}")

(out / "durations.json").write_text(json.dumps({"voice": voice, "durations": durations}, indent=2))
