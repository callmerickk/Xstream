Aiden and June, the 3D AI friends, as they are in the app since 0.9.78 (`res/drawable-nodpi/friend_*`).
Rendered with Blender (bpy 5.0.1, Python 3.11). The base head is MakeHuman's base mesh and shape data, released as CC0; hair, eyes, clothes and light are made by these scripts.
Put MakeHuman's `makehuman/data` at `mh/makehuman/data`, then: `python c2.py w=a|j e=smile|blink|grin|ah|eh|oh|listen|think x=640 s=44 q=.9 d=8.8 cy=6.95 o=out.png`.
`box=.2,.8,.28,.86` renders only the face; those frames lie on top of the smile picture.
`ferry.py` and `scene.py` make the made-up film pictures of the preview.
The first, simpler faces (with the beard) are in git history: branch `xs-0978`.
