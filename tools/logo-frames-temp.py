# Temporary: turn the opening recordings into frame sheets and print them (and the screenshots) as base64 JPEG in the log.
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
    print(mp4, 'frames:', len(frames), 'ffmpeg rc', r.returncode, Image.open(frames[0]).size if frames else '')
    if not frames: continue
    tw, th, cols, per = 180, 400, 6, 36
    for s in range(0, len(frames), per):
        part = frames[s:s + per]; rows = (len(part) + cols - 1) // cols
        sheet = Image.new('RGB', (cols * tw, rows * th), 'white')
        for i, f in enumerate(part):
            im = Image.open(f).convert('RGB').resize((tw - 4, th - 4))
            sheet.paste(im, ((i % cols) * tw + 2, (i // cols) * th + 2))
        emit('%s-sheet-%02d-frames-%03d-%03d' % (os.path.basename(mp4), s // per, s + 1, s + len(part)), sheet, w=1080, q=60)
    # full-size frames of the opening itself: from the first frame that is not black, 22 frames, every other one
    from PIL import ImageStat
    def splash(f):
        m = ImageStat.Stat(Image.open(f).convert('RGB').crop((0, 300, 1080, 2100))).mean
        return m[0] > 25 and m[0] > m[1] + 12  # the red / purple opening background, not the launcher
    start = next((i for i, f in enumerate(frames) if splash(f)), None)
    print('opening starts at frame', start)
    if start is not None:
        for i in range(start, min(start + 26, len(frames)), 2):
            emit('%s-full-%03d' % (os.path.basename(mp4), i + 1), Image.open(frames[i]), w=1080, q=90)
for p in sorted(glob.glob(os.path.join(d, '*.png'))):
    emit(os.path.basename(p), Image.open(p), w=540)
