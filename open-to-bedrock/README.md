# Open to Bedrock

A Fabric mod for Minecraft: Java Edition 26.4.1. It lets Bedrock players on your network (console, phone or PC) join your singleplayer world from their normal worlds list. They install nothing, and you need no server: your game hosts the world while you play.

## Install

Put these in the `mods` folder of the Java player who hosts:

- Open to Bedrock
- [Fabric API](https://modrinth.com/mod/fabric-api)
- [Geyser](https://modrinth.com/mod/geyser) for Fabric
- [Floodgate](https://modrinth.com/mod/floodgate) for Fabric, so Bedrock players need no Java account

## Use

1. Open your world, press Esc and choose **Open to Bedrock** in the top right corner.
2. On the Bedrock device, on the same network, the world shows up with the other worlds on the network.
3. Choose **Close to Bedrock** to stop. Players who joined are disconnected.

Opening the world also opens it to Java players on your network.

## If it does not work

- Allow Java through the firewall for private networks. Bedrock searches on UDP port 7551.
- Both devices must be on the same network. Guest Wi-Fi often keeps devices apart.
- Close Bedrock Edition on the hosting computer. It uses the same port.
- You need internet when you open the world, to check Xbox logins.
- After a Bedrock update, wait for a Geyser update.

## How it works

Geyser translates between Java and Bedrock, but it only accepts players who type in an address, which consoles cannot do. This mod starts the local network part of Geyser's network library, which Geyser leaves unused, and adds what Bedrock 26.70 changed about joining (see `ReliableMessages`).

Geyser normally refuses a connection that does not carry the player's identity, which Bedrock may leave out on a local network. This mod lets those through to the login, from local addresses only. Microsoft's signature on the login is still checked. The difference: someone on your network who got hold of a copy of another player's login could use it.

The mod uses Geyser's internal classes, so a Geyser update can break it. It was built against 2.13.0-b1360.

## Build

Needs Java 25. The mod ends up in `build/libs`.

```bash
./gradlew build
```
