#!/usr/bin/env python3
"""Drives Xstream on the emulator from a JSON plan: taps by visible text, swipes, screenshots, UI dumps.
Only for the screenshots / screen recording workflow (screens.yml); the app's code is not touched."""
import json, os, re, subprocess, sys, time, xml.etree.ElementTree as ET

PKG = "com.example.xstream"
OUT = sys.argv[2] if len(sys.argv) > 2 else "out"
SHOTS = os.path.join(OUT, "screenshots"); DUMPS = os.path.join(OUT, "dumps")
os.makedirs(SHOTS, exist_ok=True); os.makedirs(DUMPS, exist_ok=True)
LOG = open(os.path.join(OUT, "walk.log"), "a")
n = [0]; W = [1080]; H = [2400]

def log(*a):
    s = " ".join(str(x) for x in a); print(s, flush=True); LOG.write(s + "\n"); LOG.flush()

def adb(*a, timeout=60, binary=False):
    try:
        r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
        return r.stdout if binary else r.stdout.decode(errors="replace")
    except subprocess.TimeoutExpired:
        log("  adb timeout:", a); return b"" if binary else ""

def size():
    m = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    if m: W[0], H[0] = int(m.group(1)), int(m.group(2))

def dump():
    for i in range(4):
        out = adb("shell", "uiautomator", "dump", "/sdcard/u.xml", timeout=40)
        if "dumped" in out:
            x = adb("shell", "cat", "/sdcard/u.xml")
            try: return ET.fromstring(x)
            except Exception: pass
        time.sleep(1.5)
    log("  ui dump failed")
    return None

def nodes(root):
    res = []
    if root is None: return res
    for e in root.iter("node"):
        t = (e.get("text") or "").strip(); d = (e.get("content-desc") or "").strip()
        b = re.findall(r"\d+", e.get("bounds") or "")
        if len(b) == 4 and (t or d):
            x1, y1, x2, y2 = map(int, b)
            if x2 > x1 and y2 > y1: res.append((t, d, (x1 + x2) // 2, (y1 + y2) // 2, e.get("clickable") == "true"))
    return res

def tip_on(labs):
    return ("✕" in labs or "Got it" in labs) and "Skip" in labs and ("Next" in labs or "Got it" in labs)

def shot(name, with_dump=True, _tip=True):
    if _tip and with_dump:
        labs = labels_now()
        if tip_on(labs):
            shot(name + " (tip)", True, False); tap("Skip", True, wait=2.5)
    n[0] += 1
    fn = f"{n[0]:02d}_{re.sub(r'[^A-Za-z0-9]+', '_', name).strip('_')}"
    png = adb("exec-out", "screencap", "-p", binary=True, timeout=60)
    open(os.path.join(SHOTS, fn + ".png"), "wb").write(png)
    if with_dump:
        root = dump()
        if root is not None:
            ET.ElementTree(root).write(os.path.join(DUMPS, fn + ".xml"))
            labels = [t or d for t, d, *_ in nodes(root)]
            log(f"[{fn}] labels: " + " | ".join(labels[:80]))
    log(f"shot {fn} ({len(png)} bytes)")

def find(label, exact=False, nth=0):
    root = dump(); hits = []
    for t, d, x, y, c in nodes(root):
        for s in (t, d):
            if s and ((s.lower() == label.lower()) if exact else (label.lower() in s.lower())):
                hits.append((x, y, s)); break
    return hits[nth] if len(hits) > nth else None

def tap(label, exact=False, nth=0, wait=2.5):
    h = find(label, exact, nth)
    if not h: log(f"  not found: {label!r}"); return False
    adb("shell", "input", "tap", str(h[0]), str(h[1])); log(f"  tap {label!r} -> {h[2]!r} at {h[0]},{h[1]}")
    time.sleep(wait); return True

def swipe(d, dur=450):
    cx, cy = W[0] // 2, H[0] // 2
    v = {"up": (cx, int(H[0]*.75), cx, int(H[0]*.3)), "down": (cx, int(H[0]*.3), cx, int(H[0]*.75)),
         "left": (int(W[0]*.85), cy, int(W[0]*.15), cy), "right": (int(W[0]*.15), cy, int(W[0]*.85), cy)}[d]
    adb("shell", "input", "swipe", *map(str, v), str(dur)); time.sleep(1.8)

GATE = ["Skip for now", "Continue with Regular", "Got it", "Not now", "Maybe later", "Later", "Skip", "Close", "Dismiss", "Don't allow", "No thanks"]

def gates(rounds=10):
    for _ in range(rounds):
        done = False
        for g in GATE:
            if tap(g, wait=3):
                shot("after " + g); done = True; break
        if not done: return

def labels_now():
    return [t or d for t, d, *_ in nodes(dump())]

def has(labs, x, exact=False):
    return any((l.lower() == x.lower()) if exact else (x.lower() in l.lower()) for l in labs)

def onboard(rounds=30):
    """Walks the first-run screens (tour cards, taste, languages, title picks, app tour) until Home shows."""
    last = None; same = 0
    for i in range(rounds):
        labs = labels_now()
        if not labs: time.sleep(3); continue
        title = next((l for l in labs if len(l) > 3 and l not in ("Xstream", "Skip", "✕")), "screen")[:40]
        if has(labs, "Home", True) and has(labs, "Search", True) and not has(labs, "Skip", True) and not has(labs, "Next", True):
            log("  onboarding done"); return
        if has(labs, "Exit Xstream"): tap("Stay", True); continue
        sig = "|".join(labs[:8])
        same = same + 1 if sig == last else 0
        if same == 0: shot("first run " + title, True, False)
        last = sig
        if same >= 4: log("  onboarding stuck"); return
        if same >= 2 and has(labs, "Skip", True): tap("Skip", True, wait=3); continue
        if has(labs, "What do you like to watch"):
            tap("Movies", True, wait=1); tap("Series", True, wait=1); shot("taste picked"); tap("Next", True, wait=3); continue
        if has(labs, "Your languages"):
            if not has(labs, "1", True): tap("English", wait=1)
            shot("languages picked"); tap("Done", True, wait=3); continue
        if has(labs, "what do you love watching"):
            try:
                k = labs.index("Romance"); picks = [l for l in labs[k+1:k+12] if len(l) > 2][:3]
            except ValueError: picks = []
            for pk in picks: tap(pk, True, wait=1.2)
            shot("titles picked"); tap("Continue", True, wait=5); continue
        if has(labs, "watching?") and has(labs, "Who"):
            adb("shell", "input", "tap", str(W[0] // 2), str(int(H[0] * .42))); time.sleep(6); continue
        for b in ["Next ▸", "Next", "Use this", "Continue", "Done", "Got it", "Let's go", "Start", "Finish", "Skip"]:
            if has(labs, b, True) or (b == "Next ▸" and has(labs, b)):
                tap(b, b != "Next ▸", wait=3); break
        else:
            log("  onboarding: nothing to press"); time.sleep(3)
            if same >= 1: return

DENY = ["sign", "delete", "clear", "reset", "exit", "update", "report", "send", "request", "log out", "remove", "restore",
        "backup", "publish", "erase", "uninstall", "install", "buy", "pay", "premium", "donate", "close", "back", "cancel", "done"]

def explore(maxn=14, title="", top=0.1, bottom=0.88, scrolls=1):
    """Opens each entry of the current list page once (one screenshot each, plus a scrolled one), then goes back."""
    seen = set(); opened = 0
    for page in range(scrolls + 1):
        root = dump(); here = [t or d for t, d, *_ in nodes(root)]
        for t, d, x, y, c in nodes(root):
            lab = (t or d).strip()
            if opened >= maxn: return
            if lab in seen or not (3 <= len(lab) <= 28) or any(w in lab.lower() for w in DENY): continue
            if not (H[0] * top < y < H[0] * bottom): continue
            seen.add(lab)
            adb("shell", "input", "tap", str(x), str(y)); time.sleep(3.5)
            after = labels_now()
            if after[:6] == here[:6]: continue          # nothing opened (a switch or a plain label)
            opened += 1; shot(f"{title} {lab}")
            swipe("up"); shot(f"{title} {lab} scrolled", True, False)
            adb("shell", "input", "keyevent", "4"); time.sleep(3)
            if has(labels_now(), "Exit Xstream"): tap("Stay", True); return
        if page < scrolls: swipe("up"); swipe("up")

def anr():
    """Android's own "isn't responding" box (seen from Pixel Launcher on a slow emulator) hides the app: close it."""
    labs = labels_now()
    if any("isn't responding" in l or "isn’t responding" in l for l in labs):
        log("  system dialog:", labs[:3])
        if any("Xstream" in l for l in labs[:2]): tap("Wait", True)
        else: tap("Close app", True) or tap("Wait", True)
        return True
    return False

def ensure_app():
    for i in range(12):
        anr()
        focus = [l for l in adb("shell", "dumpsys", "window").splitlines() if "mCurrentFocus" in l]
        log("  focus:", focus[:1])
        if focus and PKG in focus[0]: return
        log("  app not in front, starting it"); adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1"); time.sleep(10)

def to_main(tab_x=None):
    """Back out (system hints, player, pages) until the bottom bar shows; then tap a tab if given.
    On Home the bar hides while the list is scrolled down, so there it scrolls back up instead of pressing Back."""
    for i in range(8):
        labs = labels_now()
        if has(labs, "Exit Xstream"):
            tap("Stay", True); swipe("down"); swipe("down"); swipe("down"); swipe("down"); continue
        if has(labs, "Viewing full screen") or has(labs, "Tap anywhere to continue"):
            tap("Got it", True, wait=2) or adb("shell", "input", "tap", str(W[0] // 2), str(H[0] // 2)); time.sleep(1); continue
        if tip_on(labs): tap("Skip", True, wait=2); continue
        if has(labs, "Home", True) and has(labs, "Search", True) and has(labs, "Library", True): break
        if has(labs, "Popular Movies") or has(labs, "Pick up where you left off") or has(labs, "Popular Series"):
            for _ in range(5): swipe("down")
            continue
        adb("shell", "input", "keyevent", "4"); time.sleep(3)
    if tab_x is not None:
        if isinstance(tab_x, str):   # a tab by its label in the bottom bar (My Space shows the profile letter)
            for t, d, x, y, c in nodes(dump()):
                if H[0] * 0.86 < y < H[0] * 0.96 and (t or d) == tab_x:
                    adb("shell", "input", "tap", str(x), str(y)); time.sleep(4); return
            log("  tab not found:", tab_x)
        else:
            adb("shell", "input", "tap", str(int(W[0] * tab_x)), str(int(H[0] * 0.9175))); time.sleep(4)

def run(plan):
    if W[0] == 1080 and H[0] == 2400: size()
    for st in plan:
        k = next(iter(st)); v = st[k]
        log(f"> {st}")
        if k not in ("wait",): anr()
        if k == "ensure": ensure_app(); continue
        try:
            if k == "shot": shot(v, st.get("dump", True))
            elif k == "tap":
                ok = tap(v, st.get("exact", False), st.get("nth", 0), st.get("wait", 2.5))
                if ok and st.get("as"): shot(st["as"])
            elif k == "tapxy":
                adb("shell", "input", "tap", str(int(W[0]*v[0])), str(int(H[0]*v[1]))); time.sleep(st.get("wait", 2.5))
                if st.get("as"): shot(st["as"])
            elif k == "swipe":
                for _ in range(st.get("times", 1)): swipe(v, st.get("dur", 450))
                if st.get("as"): shot(st["as"])
            elif k == "back":
                adb("shell", "input", "keyevent", "4"); time.sleep(st.get("wait", 2))
                if st.get("as"): shot(st["as"])
            elif k == "type":   # one key at a time (a fast burst loses letters in the app's search field)
                for ch in v: adb("shell", "input", "text", "%s" if ch == " " else ch); time.sleep(0.25)
                time.sleep(1.5)
            elif k == "open":   # open a page by its label, picture it (and scrolled), open sub-pages, go back
                if tap(v, st.get("exact", True), wait=st.get("wait", 4)):
                    shot(st.get("as", v)); swipe("up"); shot(st.get("as", v) + " scrolled", True, False)
                    if st.get("inner"):
                        swipe("down"); swipe("down")
                        for sub in st["inner"]:
                            if tap(sub, True, wait=4):
                                shot(f"{st.get('as', v)} › {sub}"); swipe("up"); shot(f"{st.get('as', v)} › {sub} scrolled", True, False)
                                adb("shell", "input", "keyevent", "4"); time.sleep(3)
                    adb("shell", "input", "keyevent", "4"); time.sleep(3)
                    if has(labels_now(), "Exit Xstream"): tap("Stay", True)
            elif k == "enter": adb("shell", "input", "keyevent", "66"); time.sleep(2.5)
            elif k == "wait": time.sleep(v)
            elif k == "gates": gates()
            elif k == "onboard": onboard()
            elif k == "main":
                to_main(v if not isinstance(v, bool) else None)
                if st.get("as"): shot(st["as"])
            elif k == "explore": explore(st.get("max", 14), v, st.get("top", 0.1), st.get("bottom", 0.88), st.get("scrolls", 1))
            elif k == "field":    # tap the first text field
                for e in (dump() or ET.Element("x")).iter("node"):
                    if "EditText" in (e.get("class") or ""):
                        b = list(map(int, re.findall(r"\d+", e.get("bounds")))); adb("shell", "input", "tap", str((b[0]+b[2])//2), str((b[1]+b[3])//2)); time.sleep(1.5); break
            elif k == "navbar":   # tap every labelled item along the bottom bar, one screenshot each
                root = dump(); seen = []
                for t, d, x, y, c in nodes(root):
                    lab = t or d
                    if y > H[0] * 0.86 and lab not in seen: seen.append((lab, x, y))
                log("  navbar:", seen)
                for lab, x, y in seen:
                    adb("shell", "input", "tap", str(x), str(y)); time.sleep(4); shot("tab " + lab)
            elif k == "if":       # run the sub-steps only when a label is on screen
                if find(v, st.get("exact", False)): run(st["then"])
            elif k == "url":   # open an app link / addon link
                adb("shell", "am", "start", "-a", "android.intent.action.VIEW", "-d", v); time.sleep(4)
        except Exception as e:
            log("  step error:", e)

if __name__ == "__main__":
    run(json.load(open(sys.argv[1])))
