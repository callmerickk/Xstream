#!/usr/bin/env python3
"""Rehearsal only: turns THIS copy of the tree into StreamX with Surf UI on, to build and look at. Never on main, never published."""
import re
g = 'app/build.gradle.kts'; s = open(g).read()
for k, v in {"BRAND_NAME": "StreamX", "UPDATE_REPO": "callmerickk/StreamNest", "SHARED_ROOT": "shared", "INVITE_SCHEME": "streamx", "INVITE_HOST": "streamx-watch.pages.dev", "INVITE_PATH": "/join", "APK_PHONE": "StreamX-phone.apk"}.items():
    s, n = re.subn(r'("%s" to )"[^"]*"' % k, r'\1"%s"' % v, s); assert n, k
s, n = re.subn('val brandBeta = true', 'val brandBeta = false', s); assert n
open(g, 'w').write(s)
f = 'app/src/main/java/com/example/streamnest/Feature.kt'; s = open(f).read()
s, n = re.subn(r'(STABLE: Set<String> = setOf\()', r'\1"liquid25", "surf", "motion31", "wtSplit", "smallSync", "connect32", "xconnect", "xcCalls", "xpress", ', s); assert n == 1
open(f, 'w').write(s); print('StreamX rehearsal ready')
