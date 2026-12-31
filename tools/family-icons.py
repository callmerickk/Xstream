"""Writes the launcher aliases of the logo chooser (FamilyIcons.kt) into app/src/brand/phone/AndroidManifest.xml. Run after changing a list."""
CLASSIC = [('signal', 'IconSignalX', 'ic_launcher_signal'), ('forward', 'IconForwardX', 'ic_launcher_forward'), ('weave', 'IconRibbonWeave', 'ic_launcher_weave'), ('mono', 'IconSxMonogram', 'ic_launcher_mono'), ('screen', 'IconPlayScreen', 'ic_launcher_screen'), ('spark', 'IconSparkX', 'ic_launcher_spark'), ('red', 'IconRedGlow', 'ic_launcher_red'), ('ribbon', 'IconRibbonX', 'ic_launcher_ribbon'), ('halo', 'IconHaloPlay', 'ic_launcher_halo')]
NEW = [('reel', 'Icon3dReel', 'ic_art_reel'), ('clapper', 'Icon3dClapper', 'ic_art_clapper'), ('projector', 'Icon3dProjector', 'ic_art_projector'), ('popcorn', 'Icon3dPopcorn', 'ic_art_popcorn'), ('tv', 'Icon3dTv', 'ic_art_tv'), ('phones', 'Icon3dPhones', 'ic_art_phones'), ('vinyl', 'Icon3dVinyl', 'ic_art_vinyl'), ('chip', 'Icon3dChip', 'ic_art_chip'), ('bubble', 'Icon3dBubble', 'ic_art_bubble'), ('rocket', 'Icon3dRocket', 'ic_art_rocket'), ('gauge', 'Icon3dGauge', 'ic_art_gauge'), ('carousel', 'Icon3dCarousel', 'ic_art_carousel'), ('cards', 'Icon3dCards', 'ic_art_cards'), ('fan', 'Icon3dFan', 'ic_art_fan'), ('tickets', 'Icon3dTickets', 'ic_art_tickets'), ('curtain', 'Icon3dCurtain', 'ic_art_curtain'), ('cinema', 'Icon3dCinema', 'ic_art_cinema'), ('signal3d', 'Icon3dSignal3d', 'ic_art_signal3d'), ('videos', 'Icon3dVideos', 'ic_art_videos'), ('player', 'Icon3dPlayer', 'ic_art_player'), ('playx', 'Icon3dPlayx', 'ic_art_playx'), ('chatgold', 'Icon3dChatgold', 'ic_art_chatgold'), ('chatred', 'Icon3dChatred', 'ic_art_chatred'), ('chatblue', 'Icon3dChatblue', 'ic_art_chatblue'), ('chatsteel', 'Icon3dChatsteel', 'ic_art_chatsteel'), ('music', 'IconFamMusic', 'ic_music_x'), ('xpress', 'IconFamXpress', 'ic_xpress'), ('xconnect', 'IconFamXconnect', 'ic_xconnect')]
def alias(name, target, label, icon):
    rnd = icon if icon.startswith("ic_art_") else icon + "_round"
    return f"""        <activity-alias android:name="com.example.streamnest.{name}" android:targetActivity="com.example.streamnest.{target}" android:enabled="false"
            android:exported="true" android:label="{label}" android:icon="@mipmap/{icon}" android:roundIcon="@mipmap/{rnd}">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
        </activity-alias>
"""
import re
F = "app/src/brand/phone/AndroidManifest.xml"
A, B = "        <!-- FAMILY-ICONS start (tools/family-icons.py) -->\n", "        <!-- FAMILY-ICONS end -->\n"
s = open(F).read()
if A in s: s = s[:s.index(A)] + s[s.index(B) + len(B):]
# Each app's own logo is on the entry that was always there (IconSignalX, XpressLauncher, XconnectLauncher): no alias of its own.
OWN, XP, XC, MU = "carousel", "videos", "chatgold", "phones"
pic = {i: m for i, _, m in NEW}
out = f"""        <activity-alias android:name="com.example.streamnest.IconSignalX" android:targetActivity="com.example.streamnest.MainActivity"
            android:icon="@mipmap/{pic[OWN]}" android:roundIcon="@mipmap/{pic[OWN]}" tools:replace="android:icon,android:roundIcon" />
"""
out += alias("IconSignalOwn", "MainActivity", "@string/app_name", "ic_launcher_signal")
out += "".join(alias(n, "MainActivity", "@string/app_name", m) for i, n, m in NEW if i != OWN)
out += "".join(alias("Xp" + n, "XpressActivity", "Xpress", m) for i, n, m in CLASSIC + NEW if i != XP)
out += "".join(alias("Xc" + n, "XconnectActivity", "Xconnect", m) for i, n, m in CLASSIC + NEW if i != XC)
out += "".join(alias("Mu" + n, "MusicActivity", "${brandName} Music", m) for i, n, m in CLASSIC + NEW if i != MU)
for own, i in (("XpressLauncher", XP), ("XconnectLauncher", XC), ("MusicLauncher", MU)):
    a = s.index("streamnest." + own); b = s.index(">", a)
    s = s[:a] + re.sub(r'(android:(?:icon|roundIcon)=")@mipmap/\w+', lambda k: k.group(1) + "@mipmap/" + pic[i], s[a:b]) + s[b:]
i = s.index("    </application>")
open(F, "w").write(s[:i] + A + out + B + s[i:])
