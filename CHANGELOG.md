# Easy Auto Reforger - Changelog

## v0.1.0 - Forge 1.20.1 port (Apotheosis 7.4+)

Same features as the NeoForge 1.21.1 proof of concept below, on Minecraft 1.20.1, Forge 47.x and Apotheosis 7.4.0 to 7.x:

- Reforging automation, item builder, affix library, min rolls, live odds and cost, alternative builds, match highlight
- Augmenting table automation (Apotheosis 7.4.0 added the table): 1 Sigil of Enhancement per reroll and no experience; every alternative affix is equally likely
- Builder sections follow Apotheosis 7's affix types (stat and ability; Mythic rolls up to 4 stat and 3 ability affixes and 3 sockets)
- Durability is Apotheosis 7's `durable` affix and is not offered in the builder
- Builds are not shared with the 1.21.1 branch: Apotheosis 7 uses different affix ids
- Forge build: Java 17, client mixin with a refmap, `mods.toml` with `displayTest="IGNORE_ALL_VERSION"`; on a dedicated server the mod loads and does nothing

## v0.1.0 - First proof of concept (NeoForge 1.21.1, Apotheosis 8.4+)

- Automates the Apotheosis Reforging Table: rerolls via the cheapest choice until one of the three choices matches your target build
- Item builder: the item laid out by its rarity's affix slots (stat / effect / ability / sockets), filled from the affixes that can roll there
- Affix library with effect, value range and appearance rate per affix; search by name or effect
- Min roll slider per affix showing the real value at that roll
- Live odds, expected rerolls and material cost, simulated with Apotheosis' own generator
- Alternative builds per item type and rarity; the run stops when any matches
- Checks before spending anything whether a build can roll on the item and rarity in the table
- Max rerolls limit and "match in" setting (any / affordable / cheapest choice)
- Stops on match, limit, missing materials/sigils/levels, table closed, server timeout, or preview mismatch; stopping mid-reroll finishes that reroll so the item stays in the table
- Matching choice is highlighted; chat summary shows rerolls and what was spent
- Fast: one network round trip per reroll (about 45 per second in singleplayer); a reroll the server refuses is undone and the item put back
- Augmenting table: reroll one affix until it becomes one you accept; editor with exact chances per reroll, min roll per wanted affix, and how many rerolls your sigils and XP pay for
- Client-side only
