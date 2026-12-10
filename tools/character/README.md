# Companion v1 Blender source

Regenerate from the repository root:

```sh
/Applications/Blender.app/Contents/MacOS/Blender -b -P tools/character/build_companion.py
```

The script builds `companion.blend`, exports `companion.glb`, and renders the 450 × 450 previews in `previews/`. `design/companion/companion-v1-turnaround.svg` arranges the front, side, three-quarter and back renders with face and foot placement notes. `previews/turntable.png` is the desktop turntable still. Render samples are kept low for local iteration.

The model uses a closed UV-mapped pear-drop body, separate face components parented to the body, a small armature (`root`, `body_squash`, `foot.L`, `foot.R`, `crown_anchor`), and the eleven named shape keys in the approved spec. The pearl color ramp and finish are shader controls in the Blender material, not textures baked into wardrobe meshes. The proof items are separately modeled and attached to the rig's body space.

Previews use the task's requested 450 × 450 render size. Google's [Pixel Watch specifications](https://support.google.com/googlepixelwatch/answer/12651869?hl=en) list the Pixel Watch 2 display as a 320 ppi AMOLED panel but do not publish its pixel dimensions, so 450 × 450 is treated here as the target framebuffer size rather than a resolution confirmed by Google's spec. These renders judge facial readability at that size; they do not prove watch performance.

## Open questions

- Does the target Wear OS Filament version render this GLB's material, armature and morph targets as intended?
- What are the acceptable frame-time, memory, thermal and battery budgets on the physical watch?
- Are subtle iridescent thin-film highlights worth their GPU cost on-device, or should the watch use a simpler gradient?

No watch or ADB validation is included.
