# Fabric mods for Bedrock players

[Hydraulic](https://github.com/GeyserMC/Hydraulic) by GeyserMC (MIT) turns the blocks, items, creatures, sounds and biomes of a mod into a pack that Bedrock players download as they join. It is at an early stage.

`hydraulic-fabric-144-voxyquest.jar` is its build 144 for Minecraft 26.4.1 with `hydraulic.patch`:

- Creatures are also read from the running game. Hydraulic looks for them in a mod's code, and found none in Horrors Beyond the Void and Mutant Monsters. Those not animated by GeckoLib stand still while they move.
- A mod that registers a creature twice no longer loses the creatures after it.

`build.sh` makes it from GeyserMC's own build and source.

## Use

Put it in the mods folder beside Geyser, Floodgate, Fabric API and Open to Bedrock. Opening a world takes longer with it, as the packs are made then.

## Limits

- A mod that changes Minecraft's own blocks, such as Mielon's The Sift, gets its blocks mixed up for Bedrock players.
- Own screens, shaders and effects of a mod are not shown on Bedrock.

## Open to Bedrock 1.0.1

`open-to-bedrock-1.0.1.jar` replaces 1.0.0 in the mods folder of Fabric 26.4.1. Its source is in `open-to-bedrock/`.
A join message of a console with its identity is longer than the 2048 bytes that were read of each message, so it was lost without a word. Now all of it is read.
