# Bedrock Bridge

Lets Bedrock players into a NeoForge 1.21.1 world with mods. `../bedrock-bridge-neoforge-1.21.1.jar` goes into the mods folder. Then **Open to Bedrock** is in the pause menu, and the world is in the worlds list of Bedrock players on the same network. Opening a world to the network in another way does the same. With an empty file `bedrock/always-open` in the folder of the game, every world opens by itself.

The first time it gets Geyser and ViaProxy from their makers, about 100 MB. Both run inside the game. ViaProxy translates between the newest Minecraft, which Geyser speaks, and 1.21.1.

What Bedrock players get of a mod:

- Creatures with their own shape, picture, one animation for standing and one for walking, and all sounds
- Blocks that are a whole cube or a plant with their own pictures. Others, such as stairs, and items as the most similar ones of Minecraft
- All its dimensions
- Not its screens, effects on the picture, or particles

Tried on a PC with The Broken Script 2.0.5 and a Bedrock test player. `build.sh` builds it.

Extensions of Geyser in the mods folder are loaded too, such as PoseLink, and can speak to mods like Vivecraft.
