# Easy Auto Reforger

> **Branch: `neoforge-26.1.2`**: NeoForge 26.1.2 with [Apotheosis](https://www.curseforge.com/minecraft/mc-mods/apotheosis) 9.0 or newer.

A client-side Minecraft mod that automates the Apotheosis **Reforging Table**. Build the item you want out of the affixes that can actually roll on it, press a key, and the mod keeps reforging until one of the three reforge choices matches. Built on the same idea as [Easy Auto Cycler](https://github.com/Uncraftbar/Easy-Auto-Cycler).

## Features

- **Item builder:** opened from the table, it lays out your item the way its rarity rolls it (for example Mythic: 4 stat, 2 effect and 1 ability affix, plus sockets), and you fill the slots
- **Affix library per slot:** only affixes that can roll on that item at that rarity, each with its effect, its `[min - max]` range and how often it shows up; search by name or effect ("attack speed")
- **Min roll per affix:** a slider shows the actual value at that roll (for example "At a 80% roll: +22% Attack Damage [10% - 25%]")
- **Live odds and cost:** chance per reforge choice, expected rerolls and the materials they cost, from a simulation of Apotheosis' own reforge roll
- **Alternative builds:** several builds for the same item; the run stops when any of them matches
- **Exact previews:** the three choices in the table are the real results, so matches are never guesses
- **Safe stopping:** stops on a match, at the reroll limit, when materials, sigils or levels run out, when the table closes, or if the server ever disagrees with the preview
- **Match highlight:** the matching choice gets a green frame; take it yourself
- **Augmenting table too:** reroll one affix until it becomes one you want, with the exact odds per reroll
- **Client-side only:** no server install needed

## Augmenting table

The same idea works on the Apotheosis **Augmenting Table**, which rerolls one affix into a random other affix of the same type:

1. Put the item into the augmenting table, with Sigils of Enhancement
2. Click **⚙** (bottom left of the table), click the affix you want to reroll, and pick the affixes you would accept instead (each with a min roll). The list shows only what that affix can actually turn into, with the exact chance per reroll
3. Press **R** or click **▶**; it rerolls until the affix becomes one you accept

The editor shows how many rerolls your sigils and XP pay for (Apotheosis' default is 1 Sigil of Enhancement and the XP of 175 levels per reroll, and you must be level 175+). It stops on a match, at the reroll limit, when you can't pay for the next reroll, or if the server refuses one.

## Requirements

- **Minecraft:** 26.1.2
- **Mod loader:** [NeoForge](https://neoforged.net/) 26.1.2.x
- **[Apotheosis](https://www.curseforge.com/minecraft/mc-mods/apotheosis)** 9.0 or newer (9.x). Apotheosis itself is on client and server; this mod only goes on your client

## Usage

1. Open a Reforging Table and put in the item, a rarity material and Sigils of Rebirth (as Apotheosis needs for that rarity)
2. Click **⚙** (top-right corner of the table) to open the builder
3. Click **+ Add Stat affix** (or Effect / Ability), pick affixes from the library, and set a min roll for each; set a socket minimum if you want one
4. Click **Save**, then press **R** or click **▶** to start; press again or click **■** to stop
5. When it stops on a match, click the highlighted choice to take it

Each reroll takes the cheapest choice (1× materials, sigils and the level requirement, like doing it by hand) and puts the result back, which makes Apotheosis roll three new choices. Both clicks go out together and the next decision is made the moment the server's answer arrives, so a reroll costs one network round trip: about 20 rerolls per second in singleplayer (measured in the software-rendered test client), and roughly 1000 / ping per second on a server. That is the limit for a client-side mod, because it has to see the server's new choices before deciding to reroll again. Every answer is checked against what was expected, so the mod only ever acts on what the server really holds.

Builds are saved per item type and rarity (for example *Melee Weapon @ Mythic*), so a sword build is not used for armor.

### Run settings

| Setting | Description |
|---------|-------------|
| Max rerolls | Stop after this many paid rerolls even without a match (5 to 1000, or no limit) |
| Match in | Any choice / only choices you can afford right now / only the cheapest choice |
| 1 2 + × | Switch between alternative builds, add one, or delete the current one |

Builds and settings are saved to `config/easyautoreforger.json`. Button position (`TOP_RIGHT`, `TOP_LEFT`, `NONE`) and offsets are in `config/easyautoreforger-client.json`. The keybind to open the builder overview is unbound by default.

## Building

```bash
./gradlew build
```

Gradle 9.3 runs on JDK 17 to 25 (set `JAVA_HOME` if your default Java is newer). The mod itself is compiled for Java 25: if no JDK 25 is installed, Gradle downloads one. The jar is in `build/libs/`.

### Dev self test

`./gradlew runClient -PdevTest=all` starts a dev client that creates a flat test world, sets up a reforging table in survival mode, and runs the real automation through several scenarios (impossible build refused, reroll limit, stopping mid-run, materials changing mid-run, finding a match, running out of materials, a reroll the server refuses, a timed 50-reroll speed run, closing the table mid-run). Every evaluation is checked against the integrated server's own choices. Results are written to `runs/client/devtest-result.txt` and screenshots of every builder view to `runs/client/screenshots/`. The test code is excluded from the release jar.

## Other versions

Other Minecraft versions are separate branches in this repository, like Easy Auto Cycler: `neoforge-1.21.1` (Apotheosis 8.x) and `neoforge-26.1.2` (Apotheosis 9.x). See [PORTING.md](PORTING.md) for what differs between Apotheosis versions.
