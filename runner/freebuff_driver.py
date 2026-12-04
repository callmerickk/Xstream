#!/usr/bin/env python3
import os, sys, json, time, re, struct, fcntl, termios, select, signal, shutil
_SHARED = '/var/lib/xrun/homes/shared/freebuff_driver.py'
if os.path.exists(_SHARED) and os.path.abspath(__file__) != _SHARED:
    try:
        os.execv(sys.executable, [sys.executable, _SHARED])
    except OSError:
        pass
from pathlib import Path
import pyte

HOME = Path(os.environ["HOME"])
PID_FILE = HOME / "driver.pid"
JOBS_DIR = HOME / "jobs"
RESULTS_DIR = HOME / "results"
STATUS_FILE = HOME / "status.json"
WORK_DIR = HOME / "work"

def write_status(state, hours=None, url=None):
    STATUS_FILE.write_text(json.dumps({
        "state": state, "hours": hours, "url": url, "at": int(time.time())
    }))

def write_result(job_id, data):
    tmp = RESULTS_DIR / f"{job_id}.json.tmp"
    tmp.write_text(json.dumps(data))
    os.replace(tmp, RESULTS_DIR / f"{job_id}.json")

def find_login_url(raw_bytes):
    text = re.sub(r"\x1b\[[0-9;?]*[A-Za-z]", "", raw_bytes.decode(errors="ignore"))
    m = re.search(r"https://freebuff\.com/login\?auth_code=[\w-]+&cli_flow=[\w-]+", text)
    return m.group(0) if m else None

class Freebuff:
    def __init__(self):
        self.pid = self.fd = None
        self.screen = pyte.Screen(160, 200)
        self.stream = pyte.ByteStream(self.screen)
        self.raw_buf = bytearray()
        self.started = False

    def start(self):
        self.pid, self.fd = os.forkpty()
        if self.pid == 0:
            work = WORK_DIR / str(int(time.time() * 1000))
            work.mkdir(parents=True)
            os.chdir(work)
            os.execve("/usr/bin/freebuff", ["freebuff"], {
                "PATH": "/usr/bin:/bin", "HOME": str(HOME),
                "TERM": "xterm-256color", "COLUMNS": "160", "LINES": "200"
            })
        winsize = struct.pack("HHHH", 200, 160, 0, 0)
        fcntl.ioctl(self.fd, termios.TIOCSWINSZ, winsize)
        self.started = True

    def pump(self, seconds):
        deadline = time.time() + seconds
        while time.time() < deadline:
            r, _, _ = select.select([self.fd], [], [], 0.2)
            if not r:
                continue
            try:
                data = os.read(self.fd, 65536)
            except OSError:
                return False
            if not data:
                return False
            self.stream.feed(data)
            self.raw_buf.extend(data)
            if len(self.raw_buf) > 200_000:
                self.raw_buf = self.raw_buf[-200_000:]
        return True

    def screen_text(self):
        return "\n".join(line.rstrip() for line in self.screen.display)

    def write(self, data: bytes):
        os.write(self.fd, data)

    def kill(self):
        if self.pid:
            try:
                os.kill(self.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            self.pid = None

def extract_hours(screen_text):
    m = re.search(r"(\d+)/5 hours remaining", screen_text, re.I)
    return f"{m.group(1)}/5" if m else None

def wait_ready(fb):
    deadline = time.time() + 60
    while time.time() < deadline:
        if not fb.pump(0.5):
            return "crash"
        txt = fb.screen_text()
        if "Enter a coding task" in txt:
            return "ready"
        if "Press ENTER to login" in txt:
            fb.write(b"\r")
        url = find_login_url(fb.raw_buf)
        if url and "Open this URL in your browser to login" in txt:
            write_status("login", url=url)
            # keep pumping until ready
    return "timeout"

def send_job(fb, prompt, first_job):
    if not first_job:
        fb.write(b"/new\r")
        if not fb.pump(4):
            return None, "crash"
    fb.write(b"\x1b[200~" + prompt.encode() + b"\x1b[201~")
    if not fb.pump(1):
        return None, "crash"
    fb.write(b"\r")
    stable_start = time.time() + 8
    last_text = ""
    unchanged_since = 0
    deadline = time.time() + 600
    while time.time() < deadline:
        if not fb.pump(2):
            return None, "crash"
        txt = fb.screen_text()
        if txt == last_text:
            if time.time() >= stable_start and unchanged_since >= 10:
                break
            unchanged_since += 2
        else:
            unchanged_since = 0
            last_text = txt
    # limit check
    if any(kw in txt.lower() for kw in ["0/5 hours", "out of hours", "come back", "no hours remaining"]):
        return None, "limit"
    return extract_answer(txt, prompt), None

def extract_answer(screen_text, prompt):
    lines = screen_text.splitlines()
    first_line = prompt.splitlines()[0].strip()[:30]
    for i in range(len(lines) - 1, -1, -1):
        if first_line in lines[i]:
            ans = lines[i+1:]
            break
    else:
        # fallback: after last "   [" timestamp line
        for i in range(len(lines) - 1, -1, -1):
            if lines[i].startswith("   ["):
                ans = lines[i+2:]
                break
        else:
            ans = []
    out = []
    for ln in ans:
        s = ln.strip()
        if not s: continue
        if re.match(r"^[╭╰├┤─│△▽⎘\s]+$", s): continue
        if s == "⎘": continue
        if re.match(r"⎘ • \d+", s): break
        if "△▽" in s: break
        if s.startswith("╭"): break
        out.append(s.rstrip(" ⎘"))
    return "\n".join(out).strip()

def main():
    # single instance
    if PID_FILE.exists():
        try:
            old = int(PID_FILE.read_text().strip())
            os.kill(old, 0)
            sys.exit(0)
        except (ValueError, ProcessLookupError, OSError):
            PID_FILE.unlink(missing_ok=True)
    PID_FILE.write_text(str(os.getpid()))
    JOBS_DIR.mkdir(exist_ok=True)
    RESULTS_DIR.mkdir(exist_ok=True)
    WORK_DIR.mkdir(exist_ok=True)

    fb = Freebuff()
    write_status("starting")
    try:
        fb.start()
        state = wait_ready(fb)
        if state != "ready":
            write_status("stopped")
            if state == "crash":
                sys.exit(0)

        first_job = True
        last_job_time = time.time()
        while True:
            # idle timeout - 50 minutes = 3000 seconds
            if time.time() - last_job_time > 3000:
                fb.kill()
                write_status("stopped")
                break

            # pump to keep screen updated and detect crash
            if not fb.pump(1):
                write_status("stopped")
                break

            hours = extract_hours(fb.screen_text())
            write_status("busy" if not first_job and not (hasattr(fb, '_last_job_running') and fb._last_job_running) else "ready", hours=hours)

            jobs = sorted(JOBS_DIR.glob("*.json"), key=lambda p: p.stat().st_mtime)
            if not jobs:
                continue

            job_file = jobs[0]
            job_id = job_file.stem
            try:
                job = json.loads(job_file.read_text())
            except Exception:
                job_file.unlink(missing_ok=True)
                continue
            job_file.unlink(missing_ok=True)

            write_status("busy", hours=hours)
            last_job_time = time.time()
            ans, err = send_job(fb, job["prompt"], first_job)
            first_job = False

            if err:
                write_result(job_id, {"ok": False, "error": err, "detail": fb.screen_text()[-1500:]})
            elif not ans:
                write_result(job_id, {"ok": False, "error": "empty", "detail": fb.screen_text()[-1500:]})
            else:
                write_result(job_id, {"ok": True, "text": ans, "secs": int(time.time() - last_job_time)})
    finally:
        fb.kill()
        PID_FILE.unlink(missing_ok=True)

if __name__ == "__main__":
    main()
