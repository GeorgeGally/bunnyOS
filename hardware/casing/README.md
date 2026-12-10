# bunnyOS casing

This is a parametric visual and fit-study model, not a validated print-ready enclosure. Do not install a watch or give the printed parts to a child until the open measurements and fit checks below are completed.

## Model

Run `/Applications/Blender.app/Contents/MacOS/Blender -b -P hardware/casing/build_casing.py` from the repository root. The script creates `bunnyos_casing.blend`, isometric, front, side, and exploded PNG views, and STL files in `exports/`. Blender scene coordinates use metres; the named parameters and STL exports use millimetres.

The top and base shells are fresh geometry based on the supplied visual reference. The WatchPod crown-extension OBJ is included under `hardware/casing/watchpod/` and used directly as the rotational dial geometry. Its measured bounds are 4.936 x 13.458 x 13.421 mm. The mesh's coupling fit and rotation against a physical Pixel Watch 2 crown have not been verified.

The casing follows the supplied reference's rounded-square pod, recessed circular watch opening, top-edge grille ribs, front speaker perforations, four star-drive corner screws, three lower-left indicator dots, orange side-button, and orange dial gasket. The rear is closed. These renders show the empty watch recess rather than a watch screen.

## Dimensions and evidence

| Feature | Value used | Source or status |
|---|---:|---|
| Pixel Watch 2 case diameter | 41 mm | [Google Pixel Watch technical and device specifications](https://support.google.com/googlepixelwatch/answer/12651869) |
| Pixel Watch 2 case height | 12.3 mm | Google Pixel Watch technical and device specifications, same source |
| Watch cavity diameter | 41.4 mm | 41 mm nominal diameter plus the configured 0.2 mm radial clearance; verify on the actual watch |
| Display opening | 34 mm | Provisional visual parameter; not an official glass/display measurement |
| Pod footprint | 56 x 56 mm | Design parameter; not a watch measurement |
| Crown, button and audio port locations | Not established | Must be measured on the actual Pixel Watch 2 before machining final geometry |
| Rear | Closed | No charging aperture is modelled |

## Assembly and print

The illustrative assembly puts the watch between the top and base shells, with four screw positions and separate orange gasket, WatchPod crown dial, and side button. The rear wall closes the watch cavity. Screw dimensions, bosses, thread engagement, rotational retention, and final fastener selection are not validated. The tag pocket lid in the Blender scene is illustrative; a usable tag pocket and lid are not implemented or exported.

STLs are exported with a 1000x scale from metre scene units to millimetres. Orient the flat rear face of the base and the flat mating face of the top on the build plate. Start with a 0.4 mm nozzle, 0.2 mm layers, at least four perimeters and 25% infill in a non-functional prototype material. The dimensions, manifold state, clearances, support needs and strength are not certified by this script; inspect each STL in a slicer and test-fit before use.

## Open questions

- Measure the watch's crown axis, side-button centre and travel, case profile, speaker outlet, and microphone inlet on the actual device.
- Confirm the usable display aperture and clearance against the watch glass and bezel.
- Decide whether the optional Find My tag is an AirTag-size object or a thin card tag. Neither pocket nor lid is presently validated.
- Verify the crown coupling and rotational travel against the actual device; add speaker and microphone ports from direct measurements and test audio.
- Add and test real screw bosses and retainers; measure wall thickness and clearances from exported meshes.
- Check child-safe edges, lanyard retention and small-part hazards with the selected material and physical prototype.
- Confirm the chosen printer, material, fasteners and slicer profile before calling any files print-ready.
