# e4mc (FerikHelix's fork)

Open a LAN server to anyone, anywhere, anytime.

> **This is an unofficial, maintained fork of [e4mc](https://github.com/vgskye/e4mc-minecraft-architectury) by [vgskye](https://github.com/vgskye).**
> The mod, its relays and its peer-to-peer mode are their work. This fork still uses the original e4mc relays.
> Please don't report problems with this version to the original project.

## What this fork does

I maintain a version of e4mc with bug fixes and performance work, and publish my own builds of it.

## What we fixed

Compared to e4mc 6.2.3:

**Sharing a world**

- Stopping e4mc or closing the world while it was still connecting could leave the world public. It now really stops.
- `/e4mc restart` did nothing while the world was being shared. It now restarts and gives the world a new domain.
- Failure messages of `/e4mc` commands were never shown.
- Longer messages from the relay broke the connection to it.
- Losing the connection to the relay went unnoticed. The host is now told.

**Peer-to-peer connections (Dialtone)**

- A player with a slow connection could cause lag for everyone else. Sending to one player no longer holds up the others.
- Connection details could be requested from a domain that doesn't belong to the server. Those are now rejected.
- A failed peer-to-peer join could affect the next connection.
- Connections weren't always closed cleanly.
- Peer-to-peer hosting failing to start made working relay hosting look failed too.

**Everything else**

- Unresponsive services could make e4mc hang. It now gives up after 10 seconds.
- The project couldn't be built without private publishing tokens.
- The Fabric sources jar contained compiled classes instead of source code.
- There were no automated tests. The core logic now has them.

See the [changelog](CHANGELOG.md) for each version.

## Install

Download the jar for your mod loader from [this fork's releases](https://github.com/FerikHelix/e4mc-minecraft-fork/releases), and put it in your `mods` folder.

| Mod loader | Minecraft | File |
|---|---|---|
| Fabric, Quilt | 1.18 to 1.21.11 | `e4mc-fabric-<version>.jar` |
| Fabric, Quilt | 26.1 to 26.3 | `e4mc-fabric-<version>-modern.jar` |
| Forge | 1.18.2 to 1.20.4 | `e4mc-forge-<version>.jar` |
| NeoForge | 1.20.2 to 26.3 | `e4mc-neoforge-<version>.jar` |

On Fabric and Quilt you also need [Fabric API](https://modrinth.com/mod/fabric-api).

The e4mc pages on [Modrinth](https://modrinth.com/project/qANg5Jrr) and [CurseForge](https://curseforge.com/minecraft/mc-mods/e4mc), and the `link.e4mc` packages on [Gayven](https://maven.is-quite.gay), are the **original** e4mc and don't contain this fork's changes. Install only one of the two.

## Usage

Open your world to LAN as normal. e4mc shows a domain in chat: click it to copy it, and send it to your friends. They join it like any other server, and don't need the mod. If they do have it, they can connect to you directly, without going through the relay.

| Command | What it does |
|---|---|
| `/e4mc stop` | Stops sharing the world |
| `/e4mc restart` | Shares it again under a new domain. Players connected through the relay are disconnected |
| `/e4mc doctor` | Creates a report for troubleshooting |
| `/e4mc conninfo <player>` | Shows how a player is connected |

Only the host can use these. On a dedicated server they require permission level 4. Settings are in `config/e4mc/e4mc.toml`.

## Building

You need JDK 21.

```sh
bash ./gradlew build :fabric:modernRemapJar      # Linux and macOS
.\gradlew.bat build :fabric:modernRemapJar       # Windows
```

The jars end up in `fabric/build/libs`, `forge/build/libs` and `neoforge/build/libs`.

## Contributing

[Pull requests](https://github.com/FerikHelix/e4mc-minecraft-fork/pulls) are welcome, for fixes as well as for describing a problem.

### Related repositories

These belong to the original e4mc:

- [e4mc-minecraft-architectury](https://github.com/vgskye/e4mc-minecraft-architectury) is the original mod
- [e4mc-quiclime](https://github.com/vgskye/e4mc-quiclime) is the relay-side code
- vgskye's fork of [netty-incubator-codec-quic](https://github.com/vgskye/netty-incubator-codec-quic)
- [iroh-java](https://github.com/vgskye/iroh-java) is used for Dialtone

## License

[MIT](LICENSE). Original work by vgskye.
