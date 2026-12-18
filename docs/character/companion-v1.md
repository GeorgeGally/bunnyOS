# Companion character — approved visual direction v1

**Status:** approved direction, concept art not production model  
**Date:** 2026-12-10  
**Tagline:** *A little friend that listens.*  
**Platform:** bunnyOS on Pixel Watch 2 / Wear OS

## The decision

The companion is **not a literal bunny** and is **not a shapeless blob**. bunnyOS is the platform name; the child can name the individual companion.

The visual anchor is the user's pastel pearlescent creature reference: a stable pear-drop / soft dumpling silhouette with a slightly wider lower body, tiny integrated feet, high-set face, glossy dark bead eyes, a tiny smile, optional subtle blush, and no visible arms in the resting state. The body feels soft, tactically present, slightly magical and quietly alive. Avoid kawaii over-decoration, obvious rabbit ears, humanoid limbs, plastic gloss, incessant movement and a generic mascot look.

**Do not reinterpret this into a conventional rabbit.** Previous attempts to make it more rabbit-like or more amorphous were rejected. Start from the approved reference rather than generating a new species every iteration.

## Approved concept variants

- **01 — Core / neutral:** the canonical rounded, slightly tapered creature, two tiny feet, high face, pearlescent cyan → lavender → pink gradient, no permanent appendages, quiet smile. This is the **default** and source of truth for proportions.
- **02 — Listening:** identical underlying mesh and identity, with gentle lean/lift and *temporary* soft signal/sprout-like forms or a delicate glow above the crown. The listening state must not turn it into a rabbit.
- **03 — Dress-up:** same creature with optional thin round glasses, a star clip and other separately attachable accessories. No accessory changes the base character's recognizable shape.

Generated concept art approved in conversation 2026-12-10: three images corresponding to these variants. Source image is the pink-frame device illustration supplied by the owner; only the creature design is reference, not the enclosing pink hardware or yellow buttons. **The repo's vector sheet below is an implementation guide, not a pixel-perfect copy of those original renders.**

## Proportions / model sheet for 3D artist

All measurements below are **provisional ratios** to the base creature height and must be visually checked against the actual reference before lock.

- One compact, continuous organic torso; widest near lower third, gently narrows to rounded crown.
- Two very shallow integrated foot lobes, separated by a shallow central notch. They are not shoes or legs.
- Eyes high on the upper half, nearly symmetrical, small and glossy; mouth narrow and understated. Face reads clearly at tiny round-watch resolution.
- No visible neck, shoulders, elbows, hands or tail. No permanent ears.
- Symmetric neutral pose for mesh and wardrobe; animation can be asymmetrical.
- Material: softly shaded, controlled iridescent gradient, low-amplitude microtexture, subtle subsurface-like softness. Optimize for an OLED display; no expensive physical translucency requirement.
- Avoid eye proportions so large they read as an existing commercial toy IP.

## 3D implementation

**Authoring:** Blender → GLB/glTF 2.0; build a *minimal rig + morph targets + procedural transform* design.

1. **Base mesh:** one closed watertight, low-poly, smooth shaded creature with stable UVs, neutral pose, material mask/gradient coordinates.
2. **Rig:** root / body squash / left-right foot influence and optional crown anchor as needed. Avoid humanoid skeleton. A small rig is a means to controlled posing, not character anatomy.
3. **Morph targets:** idle_puff, squash, stretch, tilt_l, tilt_r, blink_l, blink_r, happy, sleepy, surprised, listening. Add only after each is visually validated.
4. **Procedural animation:** breathing, weight shift, small buoyant bounce, head/eye target, voice energy response, touch recoil, musical beat response, sleep settling. Mostly driven by blend weights and simple transforms; cap amplitude to preserve silhouette.
5. **Attachment anchors:** crown/headwear, eyes/glasses, side accessories, back/wings, lower-body/outfits, optional prop anchors. Outfit deformation should follow shared rig where needed; static clips can use rigid attachment transforms.
6. **Face system:** eyes, mouth and cheek components may be separate mesh/decal or texture layers for control, but must not visibly slide on morphs.
7. **Rendering:** evaluate Filament on the Pixel Watch 2 first, with GLB skeletal/morph support and watch-specific profiling. Fallback: pre-render common idle sequences if real-time 3D violates performance/battery budgets. No inference model drives raw vertices.
8. **Performance:** scene remains responsive during speech and model load; collect physical-watch FPS, CPU/GPU load, memory, temperature and battery; never assume a renderer or visual effect meets budget without measuring.

## Behaviour / mood

| State | Appearance | Motion | Trigger |
|---|---|---|---|
| Idle | neutral soft glow | subtle breath, quiet eye movement | default |
| Listening | small attentive lift; temporary crown signal allowed | lean, eyes focus, audio energy ripple | explicit tap-to-talk |
| Thinking | gentle contraction, eye movement | short pause, restrained breathing | pending action/response |
| Happy | small smile, warmth | tiny bounce, squash recovery | positive play feedback |
| Curious | slightly taller, attentive eyes | lean toward discovery | world event |
| Sleepy | heavy rounded silhouette, lowered eyelids | slow settling | ambient / bedtime |
| Music | colour subtly shifts; no face replacement | beat-linked micro-bounce | media |
| Dress-up | same body, fitted selected items | little pose/spin | customization |

Do not animate every interaction. Animation must communicate system state, meaning, or emotion. Prefer subtle motion under 300 ms for ordinary transitions and slower ambient breathing when the screen is active. Respect reduce-motion and ambient power mode.

## Customization is a first-class feature

The child loves dressing characters. The wardrobe is an essential pillar, not cosmetic polish.

**Independent slots:** skin palette/gradient, material finish, eyes, cheeks, headwear, glasses, outfit/coat, foot accessories, back/wings, small prop, aura/effect.

**Wardrobe rules:**
- Parts may be mixed and matched; not just fixed 'costumes'.
- Accessories attach to canonical anchors and are tested across default poses/morphs.
- Clothes compatible with the minimal body shape, with intentional silhouette preservation.
- Avoid shape-dependent clipping through compatible variants and rigged clothing rather than runtime cloth simulation.
- Same appearance follows the companion across home, music, games and voice states.
- All customization must work **offline** and save locally.
- No monetization, rarity pressure, manipulative daily rewards, or social sharing by default.

**First three proofs:** bare character, round glasses + star clip, and one full outfit (e.g. raincoat); more items only after rig + clipping test. Retain ability to choose her own name.

Example save format:

```json
{
  "characterId": "companion-v1",
  "name": null,
  "palette": "pearl-cyan-lavender-pink",
  "expressionStyle": "bead-eyes",
  "wardrobe": {
    "glasses": "round-rose",
    "headwear": "star-clip",
    "outfit": null,
    "back": null
  },
  "effect": "soft-sparkle"
}
```

## Character as interface

The companion is the front door to everything. Tap it to talk, swipe/crown to enter a world, tilt to play, or use voice to request a safe typed action. A model may interpret a command such as “give me star glasses,” but only the validated wardrobe subsystem changes assets. The creature does not require a network or an LLM to breathe, blink, respond to touch or let the child dress it.

**Personality:** curious, calm, playful, supportive, lightly whimsical, not needy or falsely human. The character must not pressure the child to return, express dependency on them, or ask for secrecy. Preserve “A little friend that listens” as the product promise and prioritise explicitly activated listening, visible microphone state and local-first memory.

**Playing along is not being falsely human.** Each Friend is a cute cartoon character with a made-up life of its own: an age, a home in the watch world, a best friend, favourite things, a silly fear, a dream and a few little stories (the sheets are in `companion/bunnyvoice/characters.mjs`). When the child asks it about itself ("how fast can you run?", "how old are you?", "where do you sleep?") it answers in character, cheerfully, and asks a playful question back. It never gives a flat answer such as "I do not run" or "I am an AI". What it must not do is claim to be a human or a real person, claim to see or know things it cannot, or ask the child's age, name, home or school in return. Asked sincerely whether it is real, it says "I am your friend who lives in your watch!".

## Acceptance gate — before character rig is called done

- Neutral shape instantly recognizable from original reference in a 2D silhouette test.
- Same identity in neutral, listening and dressed states; no accidental rabbit.
- Good facial readability when downscaled to actual Pixel Watch 2 screen.
- Working GLB shown at three-quarter angle and front view, with blink, happy, listening, idle and squash motion.
- Dressing room can attach/remove at least glasses, hair clip and one body outfit with no obvious clipping across supported morphs.
- Gradients are controllable through parameters, not baked into every outfit.
- Frame-time and battery proof on physical watch before promising real-time rendering.
- Approve one canonical model; do not proliferate new species or redesign without design review.

## Immediate work

1. Create a turnaround/model sheet from the approved base concept: front, side, three-quarter, back; include annotated eye/foot/mouth positions.
2. Build low-poly Blender mesh + GLB with neutral material, face, minimal rig and ~5 key morphs.
3. Build desktop preview/dressing room to test variations and attachment anchors.
4. Test Filament rendering and animation on Pixel Watch 2 once ADB is ready.
5. Add voice-state integration only after character pipeline is stable.

**Related:** [product implementation plan](../plans/2026-12-10-bunnyos-product-and-implementation.md), GitHub Issues #2 (visual OS), #3 (voice + LLM), #4 (games/character/customization).
