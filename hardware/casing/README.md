# bunnyOS casing

This is a parametric visual and fit-study model, not a validated print-ready enclosure. Do not install a watch or give the printed parts to a child until the open measurements and fit checks below are completed.

## Model

Run `/Applications/Blender.app/Contents/MacOS/Blender -b -P hardware/casing/build_casing.py` from the repository root. The script creates `bunnyos_casing.blend`, four PNG views, and STL files in `exports/`. Blender scene coordinates use metres; the named parameters and STL exports use millimetres.

The independent top and base shells are fresh geometry. The supplied WatchPod OBJ files were inspected only for bounds: TOP 50 x 50 x 6.9 mm, BASE 50 x 50 x 7.8 mm, and crown extension 4.936 x 13.458 x 13.421 mm. Their object names and Windows MTL paths reveal no author, source, or licence. No mesh has been copied into this model.

The preview was iterated after inspection: the watch envelope was lowered into the shell instead of sitting proud, the base cavity was opened to leave a thinner floor under the watch, and an over-bright render-light pass was discarded.

## Dimensions and evidence

| Feature | Value used | Source or status |
|---|---:|---|
| Pixel Watch 2 case diameter | 41 mm | [Google Pixel Watch technical and device specifications](https://support.google.com/googlepixelwatch/answer/12651869) |
| Pixel Watch 2 case height | 12.3 mm | Google Pixel Watch technical and device specifications, same source |
| Watch cavity diameter | 41.4 mm | 41 mm nominal diameter plus the configured 0.2 mm radial clearance; verify on the actual watch |
| Display opening | 34 mm | Provisional visual parameter; not an official glass/display measurement |
| Pod footprint | 56 x 56 mm | Design parameter; not a watch measurement |
| Crown, button and audio port locations | Not established | Must be measured on the actual Pixel Watch 2 before machining final geometry |
| Charging cutout and contact alignment | Not established | Must be measured using the actual watch and original Pixel Watch 2 magnetic charging cable |

Google describes the Pixel Watch 2 charging interface as four back contacts aligned to four charger pins, with the crown facing the cable. The current model does not claim to preserve charging or align a speaker/microphone port. Confirm those positions before treating this as functional hardware.

## Assembly and print

The illustrative assembly puts the watch between the top and base shells, with four screw positions and separate crown, crown cap, and side button. Screw dimensions, bosses, thread engagement, tag pocket closure and final fastener selection are not validated. The tag pocket lid is illustrative and not exported as a finished part.

STLs are exported with a 1000x scale from metre scene units to millimetres. Orient the flat rear face of the base and the flat mating face of the top on the build plate. Start with a 0.4 mm nozzle, 0.2 mm layers, at least four perimeters and 25% infill in a non-functional prototype material. The dimensions, manifold state, clearances, support needs and strength are not certified by this script; inspect each STL in a slicer and test-fit before use.

## Open questions

- Measure the watch's crown axis, side-button centre and travel, case profile, speaker outlet, microphone inlet, rear charging contacts and charger approach on the actual device.
- Confirm the usable display aperture and clearance against the watch glass and bezel.
- Decide whether the optional Find My tag is an AirTag-size object or a thin card tag. Neither pocket nor lid is presently validated.
- Add the charging geometry and audio ports from direct measurements; verify operation with the original charger and audio recording/playback.
- Add and test real screw bosses and retainers; measure wall thickness and clearances from exported meshes.
- Check child-safe edges, lanyard retention and small-part hazards with the selected material and physical prototype.
- Confirm the chosen printer, material, fasteners and slicer profile before calling any files print-ready.
