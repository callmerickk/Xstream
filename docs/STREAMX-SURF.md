# StreamX: Surf UI in one update (plan, waits for the owner's word)

Written 31 Dec 2026. Nothing of this is in StreamX. Do it only when the owner says so.

StreamX is built from this repo's code (`tools/sync-to-streamx.sh`), so everything of Surf UI is already there and only switched off.

## What is ready
- All of Surf UI: Home, film page, Search, Me and its pages, Settings, profiles, Music, Xpress, Xconnect, Aiden and June, guide film.
- StreamX's own opening: `SurfStreamX.kt`. The logo is the popcorn. The corn pops, pieces of it become the films you saw last, they fall back in and the name comes out.
- The name: `SurfOwnName` writes StreamX with the ruby X at the end. Logos on its pages: popcorn, gold vinyl for StreamX Music.
- The rehearsal: `tools/streamx-rehearsal.py` turns a copy of this tree into StreamX with Surf UI on. Run it on a test branch, build, look. It never publishes.
- Rehearsed on 31 Dec 2026 on an Android emulator: it builds and runs, the popcorn opening, StreamX on Home and on Who's watching, StreamX Music with the vinyl. Not rehearsed: the real StreamX manifest, its Firebase shelf and an update over the old StreamX.

## The one update
1. `Feature.STABLE`: add `liquid25`, `surf`, `motion31`, `wtSplit`, `smallSync`, `connect32`, `xconnect`, `xcCalls`, `xpress`.
2. `tools/sync-to-streamx.sh <StreamX tree>`.
3. StreamX's manifest needs what is in `app/src/brand/phone/AndroidManifest.xml` here: the Music, Xpress and Xconnect activities and launcher entries, and the icon aliases (`tools/family-icons.py`). Then open `AppIcons.family` for StreamX with OWN = "popcorn".
4. Firebase: the rules for `shared/appLook/homePublic`, `social` and calls must hold for the `shared` shelf (Xstream uses `xshared`).
5. The hub's friend doors check the sign-in of the same Firebase project, so StreamX's accounts work. Aiden's two keys are then shared by both apps.
6. Version, changelog, guide film (`GuideFilms.all` with StreamX's version code), and minimum version.
7. TV: not part of this. Every Surf UI check has `!BuildConfig.IS_TV`.

## Ask the owner before it
- Does everyone get Surf UI at once (`Surf.EVERYONE`), or do they choose it?
- Do Xpress and Xconnect come to StreamX too, or first only the look?

## Check before it goes out
- Update over the old StreamX: profiles, my list, downloads and the chosen icon stay; exactly one icon on the home screen.
- Signed out, an old phone with little memory, a profile with a PIN, a child's profile.
- No "Xstream" anywhere in StreamX.
