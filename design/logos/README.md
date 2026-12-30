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
