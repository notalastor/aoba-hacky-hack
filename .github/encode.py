import glob, re, subprocess
times = {}
for m in re.finditer(r'PROBE T (s\d) (\d+) (\d+)', open('game.log', errors='replace').read()):
    times.setdefault(m[1], {})[int(m[2])] = int(m[3])
for s, t in times.items():
    lines = []
    for i in sorted(t):
        f = sorted(glob.glob(f'build/run/clientGameTest/screenshots/*{s}_{i:04d}.png'))
        if not f:
            continue
        d = max(t.get(i + 1, t[i] + 1) - t[i], 1) / 20
        lines += [f"file '../{f[-1]}'", f'duration {d}']
    lines.append(lines[-2])
    open(f'out/{s}.txt', 'w').write('\n'.join(lines))
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', f'out/{s}.txt',
                    '-vf', 'fps=30,format=yuv420p', '-c:v', 'libx264', '-crf', '21', '-preset', 'veryfast', f'out/{s}.mp4'])
