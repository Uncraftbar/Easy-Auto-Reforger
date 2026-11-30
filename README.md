# Easy Auto Reforger

> **Branch: `forge-1.20.1`**: Forge 1.20.1 with [Apotheosis](https://www.curseforge.com/minecraft/mc-mods/apotheosis) 7.4 or newer (7.x).

A client-side Minecraft mod that automates the Apotheosis **Reforging Table**. Build the item you want out of the affixes that can actually roll on it, press a key, and the mod keeps reforging until one of the three reforge choices matches. Built on the same idea as [Easy Auto Cycler](https://github.com/Uncraftbar/Easy-Auto-Cycler).

## Features

- **Item builder:** opened from the table, it lays out your item the way its rarity rolls it (for example Mythic: up to 4 stat and 3 ability affixes, plus up to 3 sockets), and you fill the slots
- **Affix library per slot:** only affixes that can roll on that item at that rarity, each with its effect, its `[min - max]` range and how often it shows up; search by name or effect ("attack speed")
- **Min roll per affix:** a slider shows the actual value at that roll (for example "At a 80% roll: +41% Attack Speed [25% - 45%]")
- **Live odds and cost:** chance per reforge choice, expected rerolls and the materials they cost, from a simulation of Apotheosis' own reforge roll
- **Alternative builds:** several builds for the same item; the run stops when any of them matches
- **Exact previews:** the three choices in the table are the real results, so matches are never guesses
- **Safe stopping:** stops on a match, at the reroll limit, when materials, sigils or levels run out, when the table closes, or if the server ever disagrees with the preview
- **Match highlight:** the matching choice gets a green frame; take it yourself
- **Augmenting table too:** reroll one affix until it becomes one you want, with the exact odds per reroll
- **Client-side only:** no server install needed

## Augmenting table

The same idea works on the Apotheosis **Augmenting Table** (Apotheosis 7.4+), which rerolls one affix into a random other affix of the same type:

1. Put the item into the augmenting table, with Sigils of Enhancement
2. Click **⚙** (bottom left of the table), click the affix you want to reroll, and pick the affixes you would accept instead (each with a min roll). The list shows only what that affix can actually turn into, with the exact chance per reroll (on Apotheosis 7 every alternative is equally likely)
3. Press **R** or click **▶**; it rerolls until the affix becomes one you accept

On Apotheosis 7 a reroll costs 1 Sigil of Enhancement and no experience; the editor shows how many rerolls your sigils pay for. It stops on a match, at the reroll limit, when you run out of sigils, or if the server refuses a reroll.

## Requirements

- **Minecraft:** 1.20.1
- **Mod loader:** [Forge](https://files.minecraftforge.net/) 47.x
- **[Apotheosis](https://www.curseforge.com/minecraft/mc-mods/apotheosis)** 7.4.0 or newer (7.x), with its Adventure module enabled (the default). Apotheosis itself is on client and server; this mod only goes on your client

## Usage

1. Open a Reforging Table and put in the item, a rarity material and Sigils of Rebirth (as Apotheosis needs for that rarity)
2. Click **⚙** (top-right corner of the table) to open the builder
3. Click **+ Add Stat affix** (or Ability), pick affixes from the library, and set a min roll for each; set a socket minimum if you want one
4. Click **Save**, then press **R** or click **▶** to start; press again or click **■** to stop
5. When it stops on a match, click the highlighted choice to take it

Each reroll takes the cheapest choice (1× materials, sigils and the level requirement, like doing it by hand) and puts the result back, which makes Apotheosis roll three new choices. Both clicks go out together and the next decision is made the moment the server's answer arrives, so a reroll costs one network round trip: about 45 rerolls per second in singleplayer (at ~50 FPS), and roughly 1000 / ping per second on a server. That is the limit for a client-side mod, because it has to see the server's new choices before deciding to reroll again. Every answer is checked against what was expected, so the mod only ever acts on what the server really holds.

Builds are saved per item type and rarity (for example *Sword @ Mythic*), so a sword build is not used for armor.

### Run settings

| Setting | Description |
|---------|-------------|
| Max rerolls | Stop after this many paid rerolls even without a match (5 to 1000, or no limit) |
| Match in | Any choice / only choices you can afford right now / only the cheapest choice |
| 1 2 + × | Switch between alternative builds, add one, or delete the current one |

Builds and settings are saved to `config/easyautoreforger.json`. Button position (`TOP_RIGHT`, `TOP_LEFT`, `NONE`) and offsets are in `config/easyautoreforger-client.json`. The keybind to open the builder overview is unbound by default.

### Apotheosis 7 compared with the 1.21.1 branch

- Affix types are **stat** and **ability** (all mob-effect affixes are abilities); there is no separate effect type
- Affixes are picked with equal chance among those that fit the item and rarity: no world tiers, luck or affixes that exclude each other
- Durability is the `apotheosis:durable` affix, which the builder does not offer
- Affix ids differ from Apotheosis 8, so builds saved on 1.21.1 do not carry over

## Building

```bash
./gradlew build
```

Needs JDK 17 (set `JAVA_HOME` if your default Java is newer than Gradle 8.8 supports). The reobfuscated jar is in `build/libs/`.

### Dev self test

`./gradlew runClient -PdevTest=all` starts a dev client that creates a flat test world, sets up a reforging table in survival mode, and runs the real automation through several scenarios (impossible build refused, reroll limit, stopping mid-run, materials changing mid-run, finding a match, running out of materials, a reroll the server refuses, a timed 50-reroll speed run, closing the table mid-run, and the same for the augmenting table). Every evaluation is checked against the integrated server's own choices. Results are written to `runs/client/devtest-result.txt` and screenshots of every builder view to `runs/client/screenshots/`. The test code is excluded from the release jar.

## Other versions

Every Minecraft version is a separate branch in this repository, like Easy Auto Cycler (`neoforge-1.21.1` is the first). See [PORTING.md](PORTING.md) for what differs between Apotheosis versions.
