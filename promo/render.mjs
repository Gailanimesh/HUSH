// Renders scene.html to out/hush-explainer.mp4 using the installed Chrome and ffmpeg.
//   node render.mjs                    full video with sound
//   node render.mjs --stills 2,8.5,14  only PNG stills at those seconds (for checking)
//   add --vertical for the 1080x1920 cut (Shorts, Reels)
import { spawn } from 'node:child_process';
import { fileURLToPath, pathToFileURL } from 'node:url';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const here = path.dirname(fileURLToPath(import.meta.url));
const out = path.join(here, 'out');
fs.mkdirSync(out, { recursive: true });
const CHROME = process.env.CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const PORT = 9333;
const sleep = ms => new Promise(r => setTimeout(r, ms));
const stillsArg = process.argv.indexOf('--stills');
const stills = stillsArg > 0 ? process.argv[stillsArg + 1].split(',').map(Number) : null;
const vertical = process.argv.includes('--vertical');
const [VW, VH] = vertical ? [1080, 1920] : [1920, 1080];
const name = vertical ? 'hush-explainer-vertical' : 'hush-explainer';

const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'hush-video-'));
const chrome = spawn(CHROME, ['--headless=new', `--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`,
  '--hide-scrollbars', '--force-device-scale-factor=1', `--window-size=${VW},${VH}`, 'about:blank'], { stdio: 'ignore' });

async function json(url) {
  for (let i = 0; i < 100; i++) { try { return await (await fetch(url)).json(); } catch { await sleep(200); } }
  throw new Error('Chrome did not start');
}
const page = (await json(`http://127.0.0.1:${PORT}/json/list`)).find(p => p.type === 'page');
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise(r => (ws.onopen = r));
let seq = 0; const pending = new Map();
ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); } };
const send = (method, params = {}) => new Promise(r => { const id = ++seq; pending.set(id, r); ws.send(JSON.stringify({ id, method, params })); });
const evaluate = async expr => {
  const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true });
  if (r.result?.exceptionDetails) throw new Error(JSON.stringify(r.result.exceptionDetails));
  return r.result.result.value;
};

await send('Emulation.setDeviceMetricsOverride', { width: VW, height: VH, deviceScaleFactor: 1, mobile: false });
await send('Page.navigate', { url: pathToFileURL(path.join(here, 'scene.html')).href + (vertical ? '?vertical' : '') });
while (!(await evaluate('window.READY === true').catch(() => false))) await sleep(100);
const { dur, fps, sfx, vo, caps } = JSON.parse(await evaluate('JSON.stringify({ dur: DURATION, fps: FPS, sfx: SFX, vo: VO, caps: CAPS })'));

// Narration from voice.py, if it has been generated. --no-voice leaves it out.
const voDir = path.join(out, 'vo');
const durFile = path.join(voDir, 'durations.json');
const useVoice = !process.argv.includes('--no-voice') && fs.existsSync(durFile);
const voLines = useVoice ? vo.map(v => ({ ...v, d: JSON.parse(fs.readFileSync(durFile, 'utf8')).durations[v.id] })) : [];
for (let i = 0; i < voLines.length; i++) {           // warn about overlaps before spending a render
  const v = voLines[i], next = voLines[i + 1];
  if (v.d == null) throw new Error(`no recording for "${v.id}": run voice.py`);
  if (next && v.t + v.d > next.t) console.warn(`! "${v.id}" runs into "${next.id}" by ${(v.t + v.d - next.t).toFixed(2)}s`);
  if (v.t + v.d > dur) console.warn(`! "${v.id}" runs past the end`);
}
const frame = async t => Buffer.from((await evaluate(`renderFrame(${t}); c.toDataURL('image/png')`)).split(',')[1], 'base64');

function run(args, input) {
  return new Promise((resolve, reject) => {
    const p = spawn('ffmpeg', args, { stdio: [input ? 'pipe' : 'ignore', 'ignore', 'pipe'] });
    let err = ''; p.stderr.on('data', d => (err += d));
    p.on('close', code => (code === 0 ? resolve() : reject(new Error(err.slice(-2000)))));
    if (input) input(p.stdin);
  });
}

const stamp = s => new Date(Math.max(0, s) * 1000).toISOString().slice(11, 23);

try {
  if (process.argv.includes('--vtt')) {          // captions file for the web player
    // the end card has no on-screen caption, so take its spoken line from the narration
    const endVo = vo.find(v => v.id === 'end');
    const endText = JSON.parse(fs.readFileSync(path.join(here, 'narration.json'), 'utf8')).lines.find(l => l.id === 'end')?.text;
    if (endVo && endText) caps.push([endVo.t, Math.min(dur, endVo.t + (voLines.find(v => v.id === 'end')?.d ?? 3.5) + 0.4), endText]);
    const cues = caps.map(([a, b, text], i) => `${i + 1}\n${stamp(a)} --> ${stamp(b)}\n${text}\n`);
    fs.writeFileSync(path.join(out, `${name}.vtt`), `WEBVTT\n\n${cues.join('\n')}`);
    console.log(`wrote out/${name}.vtt`);
  } else if (stills) {
    for (const t of stills) fs.writeFileSync(path.join(out, `${name}-still-${t}.png`), await frame(t));
    console.log(`wrote ${stills.length} stills`);
  } else {
    const silent = path.join(out, `${name}-silent.mp4`);
    const total = Math.round(dur * fps);
    await run(['-y', '-f', 'image2pipe', '-framerate', String(fps), '-c:v', 'png', '-i', '-',
      '-c:v', 'libx264', '-preset', 'slow', '-crf', '18', '-pix_fmt', 'yuv420p', silent], async stdin => {
      for (let i = 0; i < total; i++) {
        if (!stdin.write(await frame(i / fps))) await new Promise(r => stdin.once('drain', r));
        if (i % 150 === 0) console.log(`frame ${i}/${total}`);
      }
      stdin.end();
    });

    // Every sound is synthesised here, so there is nothing to license.
    const sound = {
      ring: '0.22*(sin(2*PI*1150*t)+sin(2*PI*1450*t))*gt(sin(2*PI*18*t),0)*lt(mod(t,0.75),0.5)',
      buzz: '0.45*sin(2*PI*165*t)*(0.6+0.4*sin(2*PI*30*t))*lt(mod(t,0.6),0.42)',
      chime: '0.22*(sin(2*PI*784*t)*exp(-3*t)+gte(t,0.18)*sin(2*PI*1175*t)*exp(-3*(t-0.18)))',
      alarm: '0.22*(sin(2*PI*988*t)+0.5*sin(2*PI*1976*t))*lt(mod(t,0.3),0.15)',
      end: '0.11*(sin(2*PI*523.25*t)+sin(2*PI*659.25*t)+sin(2*PI*783.99*t))*exp(-0.9*t)*min(t*30,1)'
    };
    const chains = sfx.map((s, i) => {
      const ms = Math.round(s.t * 1000);
      const src = s.k === 'bus'
        ? `anoisesrc=color=brown:amplitude=0.25:sample_rate=48000:duration=${s.d},lowpass=f=260,afade=t=in:d=1,afade=t=out:st=${s.d - 1.2}:d=1.2`
        : `aevalsrc=exprs='${sound[s.k]}':s=48000:d=${s.d}`;
      return `${src},adelay=${ms}:all=1[a${i}]`;
    });
    // A silent bed from 0 s keeps the audio track starting with the video.
    let graph = `anullsrc=r=48000:cl=mono,atrim=0:${dur}[bed];${chains.join(';')};[bed]${sfx.map((_, i) => `[a${i}]`).join('')}amix=inputs=${sfx.length + 1}:normalize=0:duration=first[fx]`;
    const inputs = ['-i', silent];
    if (voLines.length) {
      // Narration on its own bus; the sound effects duck underneath it while it speaks.
      voLines.forEach((v, i) => {
        inputs.push('-i', path.join(voDir, `${v.id}.wav`));
        graph += `;[${i + 1}:a]aresample=48000,aformat=channel_layouts=mono,adelay=${Math.round(v.t * 1000)}:all=1[v${i}]`;
      });
      graph += `;anullsrc=r=48000:cl=mono,atrim=0:${dur}[vbed];[vbed]${voLines.map((_, i) => `[v${i}]`).join('')}amix=inputs=${voLines.length + 1}:normalize=0:duration=first,asplit[vo][key]`;
      graph += `;[fx][key]sidechaincompress=threshold=0.015:ratio=8:attack=15:release=350[fxd];[fxd]volume=0.5[fxq];[vo][fxq]amix=inputs=2:normalize=0:duration=first[mix]`;
    } else graph += ';[fx]anull[mix]';
    graph += ';[mix]loudnorm=I=-14:TP=-1.5:LRA=11,aresample=48000[aout]';
    await run(['-y', ...inputs, '-filter_complex', graph, '-map', '0:v', '-map', '[aout]',
      '-c:v', 'copy', '-c:a', 'aac', '-b:a', '192k', '-ac', '2', '-movflags', '+faststart', '-shortest',
      path.join(out, `${name}.mp4`)]);
    fs.rmSync(silent);
    console.log(`wrote out/${name}.mp4`);
  }
} finally {
  ws.close(); chrome.kill();
}
