# Emberbore

A VR adventure that runs in a web page. You live in Cinderwell, a lantern-lit village at the bottom of a cavern. Dig into the Deepface, find the Ember Auger, wake a beetle machine called Pebble, and dock it into any of the big hulks to fight what is breaking in.

It is an original game: its own world, story, characters and machines.

<img src="docs/village-day.jpg" width="49%"> <img src="docs/village-night.jpg" width="49%">
<img src="docs/combine.jpg" width="49%"> <img src="docs/grindmaw.jpg" width="49%">

## Play

`index.html` is the whole game in one file. On a computer or phone, open it. For VR it has to come from an `https` address (WebXR requires it): open that address in the Meta Quest Browser and press **Enter VR**.

| | Quest | Keyboard and mouse |
|---|---|---|
| Move / turn | left stick / right stick | WASD, Shift to run / mouse |
| Drill, punch | triggers (each hand drives an arm) | hold click |
| Use, combine | A | E |
| Climb out, eject | B | Q |
| Outside view | Y | V |
| Corona Bore (full ember bar) | both grips | G |
| Day or night | X | T |

## How it stays fast on a headset

- One shared material, and characters with a single draw call each: about 70 to 140 draw calls per view.
- Lamp light and lamp shadows are worked out once while loading. Only the sun and moon use a live shadow map, refreshed every third frame in VR.
- Small details are skipped at a distance, and foveated rendering is on.
- The diggable rock is rebuilt in small pieces.

## Change it

```bash
npm install
```

```bash
npm run build
```

The source is in `src/`; the build writes `index.html`.
