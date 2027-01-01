# Bedrock Bridge

Lets Bedrock players into a NeoForge 1.21.1 world with mods. `../bedrock-bridge-neoforge-1.21.1.jar` goes into the mods folder. Then **Open to Bedrock** is in the pause menu, and the world is in the worlds list of Bedrock players on the same network. Opening a world to the network in another way does the same. With an empty file `bedrock/always-open` in the folder of the game, every world opens by itself.

The first time it gets Geyser and ViaProxy from their makers, about 100 MB. Both run inside the game. ViaProxy translates between the newest Minecraft, which Geyser speaks, and 1.21.1.

What Bedrock players get of a mod:

- Creatures with their own shape, picture, one animation for standing and one for walking, and all sounds. Music over 1 MB ends early, as players get everything before they join
- Items with their own pictures and names
- Blocks: whole cubes, plants and those made of boxes with their own shape and pictures. Stairs, slabs, doors, trapdoors, walls and fences get the mod's pictures on a block that worlds hardly have, such as weathered copper stairs, which then look the same
- All its dimensions, with the fog of their biomes, and the sun and clouds of the mod
- Pictures over the whole screen and the bars of bosses of The Broken Script, for as long as the game itself shows them
- Not its menus, effects on the picture, particles, or text that the game draws by itself

Tried on a PC with The Broken Script 2.0.5 and a Bedrock test player. `build.sh` builds it.

Extensions of Geyser in the mods folder are loaded too, such as PoseLink, and can speak to mods like Vivecraft.
