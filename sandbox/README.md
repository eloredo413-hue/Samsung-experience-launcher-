# Stonewild

An open voxel wilderness for Android phones: dig, gather, build and explore a world that
generates as you walk. The game is written in WebGL2 and runs in a full-screen WebView,
so it also runs in any desktop browser (open `assets/index.html`).

## What makes it look real

* **Light**: shadows cast by the sun and the moon; sky light that fades into caves and
  under trees; warm, flickering torch light that spreads around corners; soft ambient
  occlusion in every corner and crevice; HDR lighting with filmic tone mapping.
* **Sky**: a day and night cycle of 20 minutes with sunrise and sunset colours, drifting
  clouds lit from the sun's side, stars and the moon, and distance haze.
* **Water**: moving waves with sky reflections, sun glints and Fresnel; murky blue fog
  under water.
* **Surfaces**: 128×128 textures painted from noise at start-up, each with a normal map
  so stone, bark, bricks and gravel catch the light. Grass and leaves turn drier in warm
  regions and lusher in wet ones. Leaves and grass sway in the wind.
* **Land**: oceans, beaches, rivers, plains with flowers, forests of oak and pine,
  deserts of sand over sandstone, snowy tundra, cliffs and snow-capped mountains, caves
  with coal and iron ore.

## What makes it act real

* Walking at 4.3 m/s, running, crouching (you will not walk off an edge while crouched),
  swimming with buoyancy, head bob and footsteps that sound like what you walk on.
* Falling more than about four blocks hurts; staying under water too long drowns you.
* Digging takes time and depends on the material: dirt is quick, stone takes a few
  seconds. Stone breaks into cobblestone, grass into dirt, glass shatters.
* Sand and gravel fall when nothing holds them up. Water flows into holes you dig,
  falls down shafts and spreads out over the ground.
* Survival by default: what you dig goes into your backpack. Simple making: logs into
  planks, coal and planks into torches, sand and coal into glass, and so on.
  Turn on **Creative mode** in the menu for every block, instant digging and flying.

The world, your position and your backpack are saved on the phone.

## Controls

| Phone | Keyboard and mouse |
|---|---|
| Left thumb: walk (push to the edge to run) | WASD, Ctrl or double-tap W to run |
| Drag on the right: look | Mouse |
| Tap: place the selected block | Right click |
| Hold: dig | Hold left click |
| Up arrow: jump, swim up (double-tap to fly in creative) | Space (double-tap to fly) |
| Down arrow: crouch | Shift |
| Bag button: backpack and making | E |

## Build

```bash
./build-app.sh sandbox Stonewild.apk   # -> out/Stonewild.apk
```

Settings in the menu let a slower phone trade render distance, resolution and shadows
for frame rate. On a Galaxy S24 the defaults are 6 chunks at 80% resolution with shadows.
