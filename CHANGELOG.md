# Easy Auto Reforger - Changelog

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
