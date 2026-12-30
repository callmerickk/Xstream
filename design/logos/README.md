# XHub family logos (owner's final choice, 30 Dec 2026)

| App | Logo | id in the chooser |
|---|---|---|
| Xstream | poster carousel, dark red background | `carousel` |
| StreamX | popcorn | `popcorn` |
| Xpress | video stack | `videos` |
| Xconnect | black and gold chat | `chatgold` |
| Xstream Live | TV | `tv` |
| Xstream Music | headphones | `phones` |
| StreamX Music | gold vinyl | `vinyl` |
| Xcoder AI | chip | `chip` |

- `<app>-<logo>.webp`: what the launcher shows (square, no rounded corners: the launcher cuts them).
- `...-layer108.webp`: full 108 dp adaptive-icon layer.
- `overview.png`: all of them together. `render.py`: the Blender scenes (`python3 render.py 864 72 wide S2`).

After changing the logo lists in `AppIcons.kt`, change `tools/family-icons.py` too and run it: it writes the launcher aliases.

## Inside the app: use the cut-outs

`app/src/main/res/drawable-nodpi/logo_<id>.webp` (tv, carousel, popcorn, videos, chatgold, phones, vinyl, chip): the object alone, no background, filling the picture. Use these on the opening screen, in headers, About and cards. `art_<id>` has the dark icon background and is a hard square: only for launcher icons and the logo chooser. Made with `python3 render.py 720 64 cut <scene>`, then cropped.
