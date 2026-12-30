# Temporary: turn the opening recordings into frame strips and print them (and the screenshots) as base64 JPEG in the log.
import sys, os, io, base64, subprocess, glob
from PIL import Image
d = sys.argv[1]
def emit(name, im, w=540, q=70):
    im = im.convert('RGB'); im.thumbnail((w, 4000))
    b = io.BytesIO(); im.save(b, 'JPEG', quality=q)
    print('=====BEGIN ' + name); print(base64.b64encode(b.getvalue()).decode()); print('=====END ' + name)
for mp4 in sorted(glob.glob(os.path.join(d, 'open-*.mp4'))):
    out = mp4[:-4] + '-f'; os.makedirs(out, exist_ok=True)
    r = subprocess.run(['ffmpeg', '-loglevel', 'error', '-i', mp4, '-vf', 'fps=12', os.path.join(out, '%03d.png')])
    frames = sorted(glob.glob(os.path.join(out, '*.png')))
    print(mp4, 'frames:', len(frames), 'ffmpeg rc', r.returncode)
    if not frames: continue
    W, H = Image.open(frames[0]).size
    # middle band where the logo, X, word and LIVE badge are
    box = (0, int(H * 0.36), W, int(H * 0.60))
    cw, ch = 360, int(360 * (box[3] - box[1]) / W)
    per = 30
    for s in range(0, len(frames), per):
        part = frames[s:s + per]; cols = 3; rows = (len(part) + cols - 1) // cols
        sheet = Image.new('RGB', (cols * cw, rows * ch), 'white')
        for i, f in enumerate(part):
            im = Image.open(f).crop(box).convert('RGB').resize((cw, ch))
            sheet.paste(im, ((i % cols) * cw, (i // cols) * ch))
        emit('%s-sheet-%02d (frames %d-%d)' % (os.path.basename(mp4), s // per, s + 1, s + len(part)), sheet, w=1080, q=60)
    # full frames for the owner's screenshot: the ones around the badge pop-in
    for i in range(len(frames)):
        if 20 <= i <= 40 and i % 2 == 0:
            emit('%s-full-%03d' % (os.path.basename(mp4), i + 1), Image.open(frames[i]), w=720, q=85)
for p in sorted(glob.glob(os.path.join(d, '*.png'))):
    emit(os.path.basename(p), Image.open(p), w=540)
