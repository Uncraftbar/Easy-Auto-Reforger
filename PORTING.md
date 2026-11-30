# Porting notes: Easy Auto Reforger across Minecraft / Apotheosis versions

Research date: 2026-11-30. Baseline: the proof of concept on **NeoForge 1.21.1 + Apotheosis 8.x**.
Compared against **Forge 1.20.1 + Apotheosis 7.x** and **NeoForge 26.1.2 + Apotheosis 9.x**.
Scope: everything the planned client-only mod touches: the reforging menu and screen, the affix API, cost sync,
the container-click protocol, the client mixin target, and build/metadata.

## Sources and how each claim was checked

| Tag | What | Exact revision |
|---|---|---|
| `A20` | Apotheosis `origin/1.20` (package root `dev/shadowsoffire/apotheosis/adventure/`) | `785d26e1` = 7.4.8 |
| `A21` | Apotheosis `origin/1.21` (package root `dev/shadowsoffire/apotheosis/`) | `84e27e70` = 8.9.0 + 3 unreleased commits |
| `A26` | Apotheosis `origin/26.1` (package root `dev/shadowsoffire/apotheosis/`) | `f2e76862` = 9.1.0 |
| `P20` / `P21` / `P26` | Placebo `origin/1.20` / `origin/1.21` / `origin/26.1` (`dev/shadowsoffire/placebo/`) | `a42aae0` = 8.6.3 / `c3646b6` = 9.9.4 / `8fcfa1e` = 10.0.2 |
| `MC1.21.1` | Decompiled NeoForge-patched sources (NeoForge 21.1.250, Parchment names): `build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/unzipSources/unpacked/` in this project | source |
| `MC26.1.2 (bc)` | `javap -c -l` on `~/.local/share/PrismLauncher/libraries/net/neoforged/minecraft-client-patched/26.1.2.109/minecraft-client-patched-26.1.2.109.jar` (unobfuscated). Line numbers come from the class files' LineNumberTable. **No decompiled 26.1.2 source is on disk.** | bytecode |
| `MC1.20.1 (bc)` | `javap -c -l` on `~/.local/share/PrismLauncher/libraries/net/minecraftforge/forge/1.20.1-47.4.23/forge-1.20.1-47.4.23-client.jar` (SRG names, translated with `mcp_config-1.20.1-20230612.114412-mappings-merged.txt` + `client-1.20.1-20230612.114412-mappings.txt`). **No decompiled 1.20.1 source is on disk.** | bytecode |
| `MC26.3` | `~/Projects/bedrock-bridge/build/moddev/artifacts/minecraft-patched-26.3.0.98-sources.jar` (forward check only; Apotheosis has no 26.3 build) | source |
| `EAC` | Easy-Auto-Cycler branches `neoforge-1.21.1`, `neoforge-26.1.2`, `forge-1.20.1` | git |
| Maven | `https://maven.shadowsoffire.dev/releases/dev/shadowsoffire/<artifact>/maven-metadata.xml`, read 2026-11-30 | web |

Paths below such as `A21:affix/reforging/ReforgingMenu.java:45-61` are relative to that tag's package root.

---

## Summary table

"Same" means the planned code works unchanged, apart from imports/packages. "Changed" means code or build work is needed.

| Topic | Forge 1.20.1 · Apotheosis 7.4.8 | NeoForge 1.21.1 · Apotheosis 8.0–8.9 (PoC) | NeoForge 26.1.2 · Apotheosis 9.1.0 |
|---|---|---|---|
| Menu slot layout (0 input, 1 rarity mat, 2 sigil, 3-5 choices, 6-41 player) | same | baseline | same |
| Choice generation (server seed in player persistent data, client recomputes with its own seed) | same (no `GenContext`) | baseline | same |
| Cost DataSlots + `getMatCost/getSigilCost/getLevelCost(slot)` | same | baseline | same; **the only cost source on the client** |
| `mayPickup` / `onTake` / seed reroll on take | same | baseline | same on the server; **client `mayPickup` always false** |
| Client knows reforging recipes | yes (vanilla recipe sync) | yes (vanilla recipe sync) | **changed: not synced by Apotheosis 9.1.0** |
| Slot-change hook that recomputes choices | same (`setChanged`) | baseline | changed hook (`setStackCopy`), same effect |
| Screen size, slot coordinates, cost tooltip on left | same (176×266) | baseline | same layout; **render API rewritten** (`extract*`) |
| Affix storage | **changed: NBT `affix_data`** | data components | same as 1.21.1 |
| `AffixHelper.getAffixes(stack)` | changed key type `DynamicHolder<? extends Affix>`, package `adventure.affix` | `Map<DynamicHolder<Affix>, AffixInstance>` | same; `DynamicHolder` moved to `placebo.dynreg` |
| `AffixInstance` | changed component order; `level()` same | baseline | same |
| Affix IDs available | **changed: only 41 of 81 IDs also exist in 1.21** | 99 IDs | same 99 IDs |
| Rarity from material | same API; extra table max-rarity rule | baseline (recipe `tables` filter) | same |
| Socket count | same API (`SocketHelper.getSockets`), NBT | baseline | same |
| Durability bonus | **changed: it is the `apotheosis:durable` affix** | `apotheosis:durability_bonus` component | same as 1.21.1 |
| Click packet constructor | same shape as 1.21.1 (SRG names) | `ClickType`, `ItemStack` carried, `Int2ObjectMap<ItemStack>` | **changed: record, `ContainerInput`, `HashedStack`, short/byte** |
| stateId mismatch → `broadcastFullState()` | same | baseline | same (also still in 26.3) |
| stateId = -1 accepted | same (VarInt) | baseline | same |
| PICKUP + button 2 is a no-op | same | baseline | same |
| Ack mixin `ClientPacketListener.handleContainerContent` | **changed: SRG `m_6837_` + refmap** | Mojmap, no refmap | same name; packet uses record accessors |
| Build | **changed: ForgeGradle 6 + MixinGradle, Java 17, reobf** | NeoGradle 7.0.x (this repo) or ModDevGradle 2, Java 21 | changed: NeoGradle 7.1.x / MDG 2, **Java 25**, no Parchment |
| Metadata / client-only declaration | **changed: `mods.toml`, `mandatory`, `displayTest`, manifest `MixinConfigs`** | `neoforge.mods.toml`, `type`, `[[mixins]]`, `@Mod(dist=CLIENT)` | same as 1.21.1 |
| GUI / input / keybind APIs | changed (1.20 `GuiGraphics`, texture `ImageButton`, Forge events) | baseline | **changed** (`GuiGraphicsExtractor`, `MouseButtonEvent`/`KeyEvent`, `KeyMapping.Category`, `Identifier`) |
| Other MC versions | Apotheosis has **no** 1.21.11, 26.2 or 26.3 branch or maven artifact. Fabric 1.20.1 exists only as the third-party port Zenith / Zenith Renewed. | | |

---

## 1. ReforgingMenu

### Slot layout: identical in all three versions
- `A20:affix/reforging/ReforgingMenu.java:45-61`, `A21:affix/reforging/ReforgingMenu.java:45-61`, `A26:affix/reforging/ReforgingMenu.java:45-61`:
  - slot 0: input (`itemInv`, 81,62, max stack 1)
  - slot 1: rarity material (`tile.inv[0]`, 39,40)
  - slot 2: Sigil of Rebirth (`tile.inv[1]`, 123,86)
  - slots 3/4/5: `ReforgingResultSlot` over `choicesInv[0..2]` at (27,135), (81,135), (135,135)
  - `addPlayerSlots(inv, 8, 184)`: 27 inventory slots plus 9 hotbar slots = menu slots 6-41, 42 slots in total (`P20:menu/PlaceboContainerMenu.java:33`, `P21:…:39-51`, `P26:…:41-49`).
- Slots 1 and 2 are the **block entity's shared inventory**. Two players at the same table share them; see risk 2.

### Seed and choice generation: same everywhere
- The seed lives in `player.getPersistentData()` under `apoth_reforge_seed` (`A20:…/ReforgingMenu.java:81-88`, `A21:…:81-88`, `A26:…:81-88`; 26.1 uses `getIntOr`).
- Persistent data is only saved and loaded with entity NBT and is never synced (`MC1.21.1 net/minecraft/world/entity/Entity.java:1797,1882,3710-3716`). The client therefore invents its own seed and computes **wrong** previews. This confirms the plan's premise.
- `slotsChanged` runs on **both sides** and regenerates all 3 choices with `seed ^ itemKey.hashCode() + slot`:
  - 1.20: `LootController.createLootItem(input.copy(), rarity, rand)` (`A20:…:117-144`, line 133-134)
  - 1.21+: `GenContext.forPlayer(rand, player)` (`A21:…:119-147`, line 135-137; `A26:…:119-147`). `GenContext` adds world tier, luck, dimension, biome and game stages (`A21:tiers/GenContext.java:29,34-44`).
- What you see is what you get on the server: taking slot N hands out exactly the stack stored in `choicesInv[N-3]`. It is not regenerated.

### Costs: same everywhere
- Three DataSlots `DataSlot.shared(costs, 0..2)` (`A20:…:69-72`, `A21:…:69-72`, `A26:…:69-72`).
- `getSigilCost(i) = costs[0]*(i+1)`, `getMatCost(i) = costs[1]*(i+1)`, `getLevelCost(i) = costs[2]*(i+1)` (`A20:…:105-115`, `A21:…:107-117`, `A26:…:107-117`). Slot 3 (index 0) is the cheapest at 1×.
- `costs[]` is only written when a recipe is found (`A21:…:121-129`). The values go **stale** (not reset) when slot 1 is emptied. Gate on `menu.getRarity() != null`.
- XP actually charged is `ApothMiscUtil.getExpCostForSlot(levelCost, slot)`, a bit less than one level for slot 0 (`A21:util/ApothMiscUtil.java:53-59`; identical in `A20:util/ApothMiscUtil.java:22-28`).

### `mayPickup` / `onTake`: same semantics
- `mayPickup` requires a recipe for the rarity, a non-empty input, and enough sigils, materials and levels (creative skips the cost check) (`A20:…:157-174`, `A21:…:160-181`, `A26:…:160-181`).
- `onTake`, server side only:
  - clears slot 0
  - charges materials, sigils and XP
  - rerolls the seed with `putInt(REFORGE_SEED, random)` + `updateSeed()` (`A20:…:176-195`, `A21:…:183-200`, `A26:…:183-204`)
- The new seed takes effect at the next `slotsChanged`, which is when the item is put back into slot 0. On the client `onTake` only plays a sound, and with no local prediction the player hears nothing.
- 26.1 differences:
  - `onTake` writes materials and sigils back with `getSlot(1).set(mat)` / `getSlot(2).set(sigil)` (`A26:…:191-196`), because slots now return copies.
  - `ReforgingResultSlot` extends NeoForge `ResourceHandlerSlot` instead of `SlotItemHandler` (`A26:…:149-153`).
- `isValidRarityMat` (slot 1 filter) differs per version:
  - 1.20: also requires the table's max rarity (`A20:…/ReforgingTableTile.java:56-59`)
  - 1.21+: the recipe's `tables` HolderSet must contain the block (`A21:…/ReforgingTableTile.java:53-67`, `A26:…:57-80`)

### Slot set → choice recomputation on the client (affects the plan, see section 5)
- 1.20 / 1.21: `UpdatingSlot.setChanged()` → `slotsChanged(null)` (`P20:menu/PlaceboContainerMenu.java:124-135`, `P21:…:150-161`). `SlotItemHandler.set` calls `setChanged` (`neoforge-21.1.235-sources.jar net/neoforged/neoforge/items/SlotItemHandler.java:39-42`; Forge 47.4.23 `SlotItemHandler.m_5852_` bytecode).
- 26.1: `UpdatingSlot.setStackCopy()` → `slotsChanged(null)` (`P26:menu/PlaceboContainerMenu.java:132-143`). NeoForge `StackCopySlot.set()` → `setStackCopy()` (javap of `neoforge-26.1.2.109-universal.jar`, `net/neoforged/neoforge/world/inventory/StackCopySlot`).
- Result-slot `set` (slots 3-5) never triggers a recomputation in any version.

---

## 2. ReforgingScreen

| | 1.20 | 1.21 | 26.1 |
|---|---|---|---|
| Size | 176×266 (`imageHeight = 266`, `A20:…/ReforgingScreen.java:43-46`) | same (`A21:…/ReforgingScreen.java:43-46`) | same, passed to ctor `super(menu, inv, title, 176, 266)` because `imageWidth/Height` are now `final` (`A26:…/ReforgingScreen.java:41-43`; `MC26.1.2 (bc)` AbstractContainerScreen fields) |
| Main render | `render(GuiGraphics,…)`, calls `renderBackground` itself (`A20:…:49-89`) | `render(GuiGraphics,…)` (`A21:…:49-90`) | `extractRenderState(GuiGraphicsExtractor,…)` (`A26:…:45-85`) |
| Background | `renderBg` (`A20:…:92-137`) | `renderBg` (`A21:…:92-140`) | `extractBackground` (`A26:…:87-136`) |
| Slot render | `renderSlot` | `renderSlot` (`A21:…:192-207`) | `extractSlot(gfx, slot, mx, my)` (`A26:…:188-199`) |
| Mouse | `mouseClicked(double,double,int)` | same (`A21:…:159-174`) | `mouseClicked(MouseButtonEvent, boolean)` (`A26:…:155-170`) |
| GUI origin getters | Forge-added `getGuiLeft/getGuiTop/getXSize/getYSize` (javap of Forge 47.4.23 `AbstractContainerScreen`) | same (`MC1.21.1 …/AbstractContainerScreen.java:752-755`) | `getLeftPos/getTopPos`, and NeoForge still has `getGuiLeft/getGuiTop/getXSize/getYSize` (`MC26.1.2 (bc)`) |

**What the screen draws:**
- The background texture `reforge.png` (256×384). The GUI part is the top-left 176×266. The 1.20 and 1.21+ textures differ in bytes but have the same layout.
- An animated overlay at GUI-relative (26,15), size 127×112 (`A21:…:114-118`).
- "Affordable" highlights at (20+46·i, 129), size 46×35 (`A21:…:100-104`).
- **On the left of the GUI**, while a choice is hovered: the cost tooltip via `drawOnLeft(gfx, tooltips, topPos + 45)`. It is placed at `x = leftPos - 16 - textWidth` and wraps to the window edge (`A21:…:86`, `P21:util/DrawsOnLeft.java:26-43`; `A20:…:85` + `A20:util/DrawsOnLeft.java:17-45`; `A26:…:81` + `P26:util/DrawsOnLeft.java:29-69`).

**Side effects that affect the auto loop (all versions):**
- Every time slot 0 goes from empty to filled, `renderBg` plays `REFORGE_ITEM_PLACED` and restarts an 8-tick animation that hides the choice slots (`A21:…:106-112`, `192-197`). The take/place cycle therefore re-triggers sound and animation on every reroll. This is cosmetic.
- `mouseClicked` contains a leftover enchanting-table loop over GUI-relative (60..168, 14..71). It calls `menu.clickMenuButton`, which `ReforgingMenu` does not override, so it always returns false and falls through (`A21:…:159-174`). Widgets added through `ScreenEvent.Init.Post` still get clicks first.

**Free space for 2 small buttons.** I measured the texture's pixel variance; the GUI border is 8 px.
- **Inside, top-right strip** at GUI-relative x 154..167, y 8..~128. It is plain background, clear of the animated overlay (which ends at x 152), all slot circles and highlights. Two 12×12 buttons at (155,9) and (155,23) fit.
- Inside, left strip at x 8..19, y 8..~170. Also plain, but only 12 px wide.
- Outside left: occupied by Apotheosis' cost tooltip from `topPos + 45` downward, and by JEI bookmarks.
- Outside right: JEI/EMI's ingredient list overlaps unless an optional JEI plugin registers extra GUI areas.
- The GUI is 266 px tall. On small windows or high GUI scale, `topPos` can be near 0, so keep the buttons inside the GUI or make the offset configurable, as EAC does.

---

## 3. Affix data model and API

| | 1.20 (`A20`) | 1.21 (`A21`) | 26.1 (`A26`) |
|---|---|---|---|
| Storage | NBT `affix_data.{affixes:{id: float}, rarity, sockets, name}` (`affix/AffixHelper.java:35-38`) | components `apotheosis:affixes`, `rarity`, `affix_name`, `sockets`, `socketed_gems`, `durability_bonus`, all `networkSynchronized` (`Apoth.java:175-189`) | same (`Apoth.java:181-195`) |
| `AffixHelper.getAffixes(ItemStack)` | `Map<DynamicHolder<? extends Affix>, AffixInstance>` (`affix/AffixHelper.java:83-105`) | `Map<DynamicHolder<Affix>, AffixInstance>` (`affix/AffixHelper.java:133-161`) | same signature (`affix/AffixHelper.java:136`); `DynamicHolder` is now `dev.shadowsoffire.placebo.dynreg.DynamicHolder` (was `…placebo.reload.…`) |
| Empty-map cases | registry empty, or no `affix_data` | registry empty, or rarity unbound; affixes failing `canApplyTo` are dropped | same as 1.21 |
| `AffixInstance` | `record(affix, stack, rarity, float level)` (`affix/AffixInstance.java:38`) | `record(affix, float level, rarity, stack)` (`affix/AffixInstance.java:45`) | same as 1.21 |
| Level range | reforge rolls `rand.nextFloat()` ∈ [0,1) (`loot/LootController.java:72`) | rolls `nextFloat()` (`loot/LootRule.java:102`). `Affix.MAX_LEVEL = 2.0`, `STANDARD_MAX_LEVEL = 1.0` (`affix/Affix.java:49-50`) since 8.3.0 (Sigil of Malice); Supremacy raises to 1.5. Neither applies to reforge outputs: `createLootItem` resets `AFFIXES` and removes `TOUCHED_BY_MALICE` (`loot/LootController.java:54,78`) | same |
| Affix registry | `AffixRegistry` synced (`affix/AffixRegistry.java:39`, `synced=true`) | synced, world-tiered (`affix/AffixRegistry.java:38`) | synced (`RegistrySerializer.subtypedSynced("affixes")`, `affix/AffixRegistry.java:38,65`). Datapack folder moved to `data/<ns>/apotheosis/affixes/` |
| Registry API for autocomplete | `getKeys()/getValues()/holder(id)` on `placebo.reload.DynamicRegistry` (`P20:reload/DynamicRegistry.java:184-256`) | same names (`P21:reload/DynamicRegistry.java:212-285`) | same names, `Identifier` instead of `ResourceLocation`, package `placebo.dynreg` (`P26:dynreg/DynamicRegistry.java:232-307`) |
| Affix IDs | 81 files. **Only 41 also exist in 1.21** (e.g. `durable`, `heavy_weapon/attribute/annihilating`, `breaker/special/radial` are gone) | 99 | the same 99 IDs |
| Display names | `affix.<id>` / `affix.<id>.suffix` / `.desc` (`affix/Affix.java:79-90`) | same (`affix/Affix.java:77-90`) | same |
| Rarity lookup | `RarityRegistry.getMaterialRarity(Item)` (`loot/RarityRegistry.java:60-62`, synced `:42`); `menu.getRarity()` | same (`loot/RarityRegistry.java:48-50`, synced `:30`) | same (`:49-51`, synced `:31`) |
| `LootRarity` | class with `ordinal()` | record with `sortIndex()` | record |
| `LootCategory.forItem(stack)` | static, fixed set | static, registry-backed | same as 1.21 |
| Sockets | `SocketHelper.getSockets(stack)` reads NBT and fires `GetItemSocketsEvent` (`socket/SocketHelper.java:45-51`). Reforge never lowers sockets (`loot/LootController.java:67`) | same name, reads the `SOCKETS` component (`socket/SocketHelper.java:46-51`). `SocketLootRule` never lowers (`loot/LootRule.java:112-133`) | same |
| Durability bonus | the `apotheosis:durable` affix; its "level" is the bonus fraction (rule value ± 0.07), not a [0,1) roll (`loot/LootController.java:85-87`) | separate float component `DURABILITY_BONUS` (`loot/LootRule.java:140-157`) | same as 1.21 |
| World-tier tutorial | n/a | hides names and modifiers client-side only; data is still present (`affix/AffixHelper.java:369-378`) | same |
| Module toggle | the Adventure module can be disabled (`Apotheosis.java:78,91,109`); then there is no table and no affixes | always on | always on |

**Augmenting table on 1.20 (Apotheosis 7.4.0+, `A20:affix/augmenting/AugmentingMenu.java`):** same slots (0 item, 1 Sigils of
Enhancement) and button encoding (`REROLL | index << 1`, index into `computeItemAffixes`, sorted by id, `durable` excluded). A reroll
costs `REROLL_COST = 1` sigil and **no experience**, and picks uniformly among `LootController.getAvailableAffixes` (same type, not on
the item yet, `canApplyTo`). Apotheosis 7 affixes have no weights, world tiers or exclusive sets; all mob-effect affixes are
`ABILITY` (the `POTION` and `ANCIENT` types exist but no built-in affix uses them).

Consequences for the plan:
- Filters keyed by affix ID **do not carry over** between the 1.20 and 1.21 branches.
- A durability filter needs version-specific code.
- Autocomplete must read the synced registry at runtime. It is empty in the main menu and differs per server or datapack, so cache it or fall back gracefully.
- The API surface the mod uses is unchanged from 8.0.0 to 8.9.0. I checked `ReforgingMenu` getters, `getAffixes`, the `AffixInstance` order, `SocketHelper.getSockets` and `getMaterialRarity` at the `8.0.0` and `8.3.0` commits. `Affix.MAX_LEVEL` only exists from 8.3.0, but it is a compile-time constant and gets inlined.

---

## 4. Client knowledge of recipes and costs

- **1.20.1 and 1.21.1:** vanilla syncs every recipe whose serializer has a network codec.
  - Reforging recipes have one: `A20:affix/reforging/ReforgingRecipe.java:51,59` (`toNetwork`/`fromNetwork`); `A21:affix/reforging/ReforgingRecipe.java:36-41,64-65` (`STREAM_CODEC`).
  - So on the client, `tile.getRecipeFor`, `isValidRarityMat` and `mayPickup` all work.
- **26.1.2:** vanilla `ClientboundUpdateRecipesPacket` only carries `itemSets` and `stonecutterRecipes` (`MC26.1.2 (bc)`). NeoForge adds opt-in `OnDatapackSyncEvent.sendRecipes(RecipeType...)` and `RecipesReceivedEvent` (javap of `neoforge-26.1.2.109-universal.jar`).
  - Apotheosis 9.1.0 keeps a client cache `ReforgingRecipeCache` (`A26:affix/reforging/ReforgingRecipeCache.java:14-31`). It is filled in `AdventureModuleClient.recipesReceived` (`A26:client/AdventureModuleClient.java:333-343`).
  - **But the server only requests `SALVAGING, GEM_CUTTING`** (`A26:AdventureEvents.java:394-399`, line 397).
  - Unless another server-side mod requests the reforging type (unverified), `ReforgingRecipeCache.all()` stays empty on clients, including singleplayer. Then `getRecipeFor` returns null on the client (`A26:affix/reforging/ReforgingTableTile.java:62-80`), which means:
    - client `isValidRarityMat` is false, so slot-1 prediction fails and the server corrects it
    - client `mayPickup` on slots 3-5 is false
    - client `slotsChanged` never writes `costs[]`
  - **Costs on the 26.1 client come only from the 3 DataSlots.** The plan already uses those, which is correct. Never call `mayPickup` / `isValidRarityMat` / `getRecipeFor` client-side for an "affordable" check. Compute from the DataSlot costs, `getMatCount/getSigilCount` and `player.experienceLevel`, and let the server's reply be the final answer.
  - Sending raw click packets (no local prediction) is actually necessary on 26.1. Vanilla client prediction would refuse to pick up from slots 3-5.

---

## 5. Container-click protocol

### Packet constructors
| Version | Constructor / wire format | Where |
|---|---|---|
| 1.20.1 | `new ServerboundContainerClickPacket(int containerId, int stateId, int slotNum, int buttonNum, ClickType, ItemStack carried, Int2ObjectMap<ItemStack> changed)`. Wire: byte containerId, **VarInt stateId**, short slot, byte button, enum, map (≤128), item | `MC1.20.1 (bc)` ctor and `m_5779_` write; client sender `MultiPlayerGameMode.m_171799_` (= `handleInventoryMouseClick`, line 422ff) |
| 1.21.1 | same ctor shape; `writeVarInt(stateId)` | `MC1.21.1 …/ServerboundContainerClickPacket.java:42,65-66`; sender `MultiPlayerGameMode.java:455,481` |
| 26.1.2 | **record** `(int containerId, int stateId, short slotNum, byte buttonNum, ContainerInput containerInput, Int2ObjectMap<HashedStack> changedSlots, HashedStack carriedItem)`. `ClickType` was renamed to `ContainerInput`. Codec: `CONTAINER_ID`, **`VAR_INT` stateId**, `SHORT`, `BYTE`, `ContainerInput.STREAM_CODEC`, map(≤128), `HashedStack`. Use `HashedStack.EMPTY` for the carried item and an empty map | `MC26.1.2 (bc)` packet `<clinit>`; sender renamed to `MultiPlayerGameMode.handleContainerInput(int,int,int,ContainerInput,Player)` (lines 479-489) |
| 26.3 | same as 26.1.2 | `MC26.3 …/ServerboundContainerClickPacket.java:14-43` |

### Server handling: the stateId = -1 trick holds in every version
- `handleContainerClick` does the following:
  1. checks `containerId == containerMenu.containerId`, spectator, `stillValid` and `isValidSlotIndex`
  2. computes `boolean mismatch = packet.stateId != menu.getStateId()`
  3. calls `suppressRemoteUpdates()`, then `clicked(...)`
  4. applies the client's claimed slots (none) and carried item
  5. calls `resumeRemoteUpdates()`
  6. if `mismatch`, calls **`broadcastFullState()`**; otherwise `broadcastChanges()`
- Where:
  - 1.20.1: `ServerGamePacketListenerImpl.m_5914_` lines 1540-1571, `m_182423_` (= broadcastFullState) at 1563 (`MC1.20.1 (bc)`)
  - 1.21.1: `MC1.21.1 …/ServerGamePacketListenerImpl.java:1701-1733` (flag 1716, full state 1727)
  - 26.1.2: lines 1953-1988, full state at 1981 (`MC26.1.2 (bc)`)
  - 26.3: `MC26.3 …:2042-2078`. It adds an `isDeadOrDying()` → `sendAllDataToRemote()` path.
- The server stateId is always masked: `incrementStateId(): stateId = stateId + 1 & 32767` (1.20.1 `m_182425_` 817-818; `MC1.21.1 …/AbstractContainerMenu.java:825-826`; 26.1.2 834-835; `MC26.3 …:844-847`). **-1 can never match.** Nothing on the decode path validates the range.
- `broadcastFullState()` → `sendAllDataToRemote()` → `ContainerSynchronizer.sendInitialData()` sends, in this order:
  1. **one `ClientboundContainerSetContentPacket(containerId, newStateId, all 42 slots, carried)`**
  2. one data packet per DataSlot: vanilla `ClientboundContainerSetDataPacket` on Forge 1.20.1 (value is a short, which is fine for costs); NeoForge's `AdvancedContainerSetDataPayload` when the channel exists
  - Where: `MC1.21.1 …/ServerPlayer.java:239-241,265`; 1.20.1 `ServerPlayer$1.m_142589_`; 26.1.2 `ServerPlayer$1.sendInitialData` lines 301-307; `MC26.3 …/ServerPlayer.java:300-330`
  - **So at the TAIL of the SetContent handler the cost DataSlots have not been updated yet for that reply.** They arrive in later packets. NeoForge's payload is turned back into the vanilla packet (`ClientPayloadHandler.java:153-155` in `neoforge-21.1.235-sources.jar`). Costs only change when the rarity material changes.
- **No reply at all** comes back if the containerId does not match, `stillValid` fails, or the slot index is invalid. The ack waiter needs a timeout.
- **PICKUP + button 2 is a no-op in every version.** The PICKUP/QUICK_MOVE branch requires button 0 or 1; SWAP/CLONE/THROW/PICKUP_ALL do not match PICKUP. The only side effect is `resetQuickCraft()` if a drag is in progress.
  - 1.20.1: `m_150430_` line 377 (bytecode)
  - 1.21.1: `MC1.21.1 …/AbstractContainerMenu.java:380`
  - 26.1.2: line 403 (bytecode)
  - 26.3: `isContainerClickButton` `MC26.3 …:405,563-565`
  - Use slot -999 or 0. `isValidSlotIndex` accepts `-1`, `-999` and anything `< slots.size()` (1.20.1 line 101; `MC1.21.1 …:98-99`; 26.1.2 line 121). Because the no-op skips `slot.setChanged()`, it does not recompute choices. It is a pure resync "ping".
- Take and place use the vanilla PICKUP branch (`MC1.21.1 …/AbstractContainerMenu.java:380-450`; `MC26.3 …:432-472`):
  - **Take:** carried is empty and slot 3 is filled → `mayPickup` → `tryRemove` → `setCarried` → `onTake`.
  - **Place:** slot 0 is empty and the cursor is filled → `safeInsert` → `set` → `slotsChanged` with the new seed.
  - **If the take is refused** (cannot afford, no recipe) nothing changes. Clicking slot 0 next with an empty cursor would then **lift the input item into the cursor**. Validate the state after every reply:
    - after take: slot 0 empty, cursor filled
    - after place: slot 0 filled, cursor empty
  - Also require an empty cursor before starting. With a non-empty cursor the take click does nothing.

### Client side: why reading slots 3-5 works, and when it does not
- `handleContainerContent` → `menu.initializeContents(stateId, items, carried)`. This calls `getSlot(i).set(items[i])` for i = 0..41 **in ascending order**, then sets carried and stateId.
  - 1.20.1: `ClientPacketListener.m_6837_` lines 1158-1166 → `m_182410_` 585-591
  - 1.21.1: `MC1.21.1 …/ClientPacketListener.java:1342-1350` → `AbstractContainerMenu.java:609-611`
  - 26.1.2: 1454-1461 → 634-640
  - 26.3: `MC26.3 …:1464-1473`, `…:644-651`
- Setting slots 0, 1 and 2 re-runs the client `slotsChanged`, which **overwrites 3-5 with client-seed garbage**. Slots 3-5 are then set from the packet. **At TAIL, slots 3-5 hold the server previews in all versions.**
- **Any later `set` on slots 0-2 recomputes 3-5 again.** The server will not correct this, because its own 3-5 did not change. Examples:
  - `ClientboundContainerSetSlotPacket` for slot 1 or 2 when another player edits the shared table inventory
  - the user's own predicted clicks
  - So: snapshot the previews inside the TAIL handler only. Invalidate the snapshot on `handleContainerSetSlot` for slots 0-2 (1.20.1 `m_5735_` line 1122; `MC1.21.1 …:1305`; 26.1.2 line 1405) and re-ping. Also ping once before the first evaluation, because the previews on screen may still be client-predicted.
- Each handler has a single `return` (checked in bytecode for 1.20.1 and 26.1.2), so `@At("TAIL")` runs after `initializeContents` for every SetContent. That includes container 0 and SetContents unrelated to our clicks: filter by `containerId` and by an outstanding-click counter. `ensureRunningOnSameThread` throws on the netty thread, so TAIL only runs on the main thread (`MC26.3 …/PacketUtils.java:21-26`; same pattern earlier).
- Carried-item updates outside the full-state path use `ClientboundSetCursorItemPacket` on 26.1.2/26.3 (`MC26.3 …/ServerPlayer.java:316`). On 1.20.1/1.21.1 they use `SetSlot(-1, -1)`. This does not matter while every click uses stateId -1.

---

## 6. Client mixin targets and mappings

| | 1.20.1 Forge | 1.21.1 NeoForge | 26.1.2 NeoForge |
|---|---|---|---|
| Runtime names | **SRG** | Mojmap | Mojmap (unobfuscated) |
| `handleContainerContent(ClientboundContainerSetContentPacket)` | `m_6837_`, needs a **refmap** from the Mixin annotation processor | `handleContainerContent` | `handleContainerContent` |
| `handleContainerSetSlot` | `m_5735_` | `handleContainerSetSlot` | `handleContainerSetSlot` (+ `handleSetCursorItem`) |
| Packet accessors | `getContainerId()/getStateId()/getItems()/getCarriedItem()` (`m_131954_/m_182709_/m_131957_/m_182708_`) | same getters | **record**: `containerId()/stateId()/items()/carriedItem()` |
| Mixin library | `org.spongepowered:mixin:0.8.5` (Forge 47.4.23 installer). MixinExtras not in the loader libraries (unverified whether available) | `net.fabricmc:sponge-mixin:0.15.2+mixin.0.8.7` | `0.17.3+mixin.0.8.7` |
| Config declaration | jar manifest `MixinConfigs` (Apotheosis `A20 build.gradle:236`; EAC `forge-1.20.1` `build.gradle:113`). Forge 47.4.23 fmlloader has no `[[mixins]]` parser | `[[mixins]]` in `neoforge.mods.toml` (FML 4 `ModFileParser`; EAC 1.21.1) | same |

EAC already uses this pattern: a TAIL inject on `ClientPacketListener.handleMerchantOffers` as an ack, unchanged on `neoforge-1.21.1` and `neoforge-26.1.2`. On `forge-1.20.1` it adds a `refmap` and `compatibilityLevel: JAVA_17`. Use plain `@Inject` only, so the same mixin compiles on every branch.

---

## 7. Build, tooling, coordinates, metadata

| | Forge 1.20.1 | NeoForge 1.21.1 | NeoForge 26.1.2 |
|---|---|---|---|
| Java | 17 (`A20 gradle.properties javaVersion=17`) | 21 | **25** (`A26 gradle.properties`; EAC 26.1.2 `build.gradle:30`) |
| Gradle plugin (Apotheosis) | `net.neoforged.gradle` [6.0.18,6.2) (NeoForged's ForgeGradle 6 fork) + `org.spongepowered.mixin` 0.7-SNAPSHOT + Parchment librarian (`A20 build.gradle:1-10`); Gradle 8.5 | `net.neoforged.moddev` 2.0.141 (`A21 build.gradle:4`); Gradle 9.4.1 | same plugin; Gradle 9.4.1 |
| Gradle plugin (EAC / this repo) | EAC `forge-1.20.1`: `net.minecraftforge.gradle` [6.0,6.2) + mixingradle 0.7-SNAPSHOT + `org.spongepowered:mixin:0.8.5:processor`, refmap, `reobfJar`, Gradle 8.8, Forge 47.4.0 (`build.gradle:6,14,17,26,77-84,113,117`) | this repo: `net.neoforged.gradle.userdev` 7.0.170, Java 21, Gradle 8.12.1, NeoForge 21.1.250 (`build.gradle:6,47`) | EAC: `net.neoforged.gradle.userdev` 7.1.22, Gradle 9.3.0, NeoForge 26.1.2.11-beta |
| Loader artifact | `net.minecraftforge:forge:1.20.1-47.x` (EAC) or `net.neoforged:forge:1.20.1-47.1.106` (Apotheosis) | `net.neoforged:neoforge:21.1.x` (Apotheosis 8.9.0 requires ≥ 21.1.235) | `net.neoforged:neoforge:26.1.2.x` (Apotheosis built on 26.1.2.76) |
| Mappings | official + Parchment 2023.07.16; dependencies need `fg.deobf(...)`; jar is reobfuscated to SRG | Parchment 2024.11.17-1.21.1 (optional) | none (unobfuscated); no Parchment in `A26 build.gradle` |
| Maven | `https://maven.shadowsoffire.dev/releases` (group `dev.shadowsoffire`); Patchouli/JEI: `https://maven.blamejared.com`; Curios: `https://maven.theillusivec4.top` | same | same |
| Apotheosis | `dev.shadowsoffire:Apotheosis:1.20.1-7.4.8` (7.0.0–7.4.8 on maven) | `dev.shadowsoffire:Apotheosis:1.21.1-8.9.0` (8.0.0–8.9.0) | `dev.shadowsoffire:Apotheosis:26.1.2-9.1.0` (9.0.0–9.1.0) |
| Placebo | `dev.shadowsoffire:Placebo:1.20.1-8.6.2` (Apotheosis build; latest 8.6.3) | `…:1.21.1-9.9.4` | `…:26.1.2-10.0.2` |
| Apothic Attributes | `dev.shadowsoffire:ApothicAttributes:1.20.1-1.3.5` (latest 1.3.7), **modid `attributeslib`** | `…:1.21.1-2.10.0` (latest 2.11.0, used by this repo), modid `apothic_attributes` | `…:26.1.2-3.0.1` (latest 3.1.0) |
| Other Apotheosis deps | GatewaysToEternity optional; Patchouli guarded | ApothicEnchanting `1.21.1-1.6.2`, ApothicSpawners `1.21.1-1.4.0`: **optional** in `neoforge.mods.toml` but listed as required on CurseForge; Patchouli guarded by `ModList.isLoaded` (`A21 Apotheosis.java:128`) | ApothicEnchanting/Spawners `26.1.2-2.0.0` (optional); Patchouli `vazkii.patchouli:patchouli-neoforge:26.1-94` (optional) |
| Apotheosis `mods.toml` requires | `placebo [8.6.2,)`, `attributeslib [1.3.5,)` (`A20 …/META-INF/mods.toml:19-38`) | `neoforge [21.1.235,)`, `placebo [9.9.4,)`, `apothic_attributes [2.10.0,)` at branch HEAD (`A21 src/generated/resources/META-INF/neoforge.mods.toml:26-52`). The 8.9.0 release commit `7dd7cec2` used Placebo 9.9.2 and the same NeoForge floor | `neoforge [26.1.0.1-beta,)`, `placebo [10.0.2,)`, `apothic_attributes [3.0.1,)` |
| Our metadata file | `META-INF/mods.toml`; deps use `mandatory=true/false` | `META-INF/neoforge.mods.toml`; deps use `type="required"/"optional"` | same as 1.21.1 |
| Client-only declaration | `displayTest="IGNORE_ALL_VERSION"` under `[[mods]]` (EAC `forge-1.20.1` mods.toml line 11; values `MATCH_VERSION/IGNORE_SERVER_VERSION/IGNORE_ALL_VERSION/NONE` from fmlcore 47.4.23 `ModContainer`). `@Mod` has no `dist`, so guard client code with `FMLEnvironment.dist`/`DistExecutor`; put mixins under `"client"` | `@Mod(value = MODID, dist = Dist.CLIENT)` (`Mod.dist()` checked in FML loader 4.0.44; NeoForge 21.1.235 pins 4.0.42); **no `displayTest`**: the string is absent from FML loader 4.0.44 and 11.0.15 and from the NeoForge 21.1.235 and 26.1.2.109 universal jars; mixins under `"client"`; dependency on `apotheosis` with `side="CLIENT"`; register no payloads | `@Mod(value, dist, depends)` (FML 11.0.15); otherwise as 1.21.1 |
| Event bus / config screen | `FMLJavaModLoadingContext.get().getModEventBus()`, `MinecraftForge.EVENT_BUS`, `ConfigScreenHandler.ConfigScreenFactory` | constructor-injected `IEventBus`, `NeoForge.EVENT_BUS`, `IConfigScreenFactory` | same as 1.21.1 |

---

## 8. Other things that break or behave differently

1. **26.1 GUI/input churn.** This is the largest code diff; EAC already went through it (`EAC` diff `CustomImageButton`, `ClientEventHandler`, `Keybindings`, `InputHandler`):
   - `GuiGraphics` → `GuiGraphicsExtractor`
   - `renderWidget` → `extractContents`
   - `renderTooltip` → `setTooltipForNextFrame`
   - `blit(RenderPipelines.GUI_TEXTURED, …)`
   - `onPress()` → `onPress(InputWithModifiers)`
   - `mouseClicked(MouseButtonEvent, boolean)`
   - `KeyMapping.matches(KeyEvent)`
   - `KeyMapping.Category.register(Identifier)` instead of a category string
   - `ResourceLocation` → `Identifier`
   - Further ahead, 26.3 replaces `Minecraft.screen` with `minecraft.gui.screen()` (`MC26.3 ClientPacketListener`). 26.1.2 still has the `screen` field.
2. **1.20.1 API differences:**
   - packages `dev.shadowsoffire.apotheosis.adventure.{affix,loot,socket}.*`
   - Forge 1.20.1 `ImageButton` takes texture offsets, not `WidgetSprites`
   - `new ResourceLocation(ns, path)`
   - NBT instead of components; only matters if you bypass the API
3. **Multiplayer shared table.** Slots 1 and 2 belong to the block entity. Another player editing them sends SetSlot 1/2 to us, which breaks the client previews. Our **server-side** menu does not recompute its choices for someone else's edit; that is a pre-existing Apotheosis quirk. Stop or re-ping when that happens.
4. **Concurrent clicks** from the user or from inventory mods (Mouse Tweaks, IPN) during the loop. Block screen clicks while running except on our buttons (`ScreenEvent.MouseButtonPressed.Pre` exists on all three loaders) and validate the state after every ack.
5. **XP sync lag.** The XP charge reaches the client through the experience packet on the next server tick, not in the SetContent. A client "can afford" check right after an ack may be one tick stale. Treat the server's reply as the final answer.
6. **Defensive menu check.** Require `menu instanceof ReforgingMenu`, `slots.size() == 42` and `getSlot(3) instanceof ReforgingMenu.ReforgingResultSlot`. Addons or forks could change the layout (unverified).
7. **Hybrid servers and anti-cheat.** Mohist/Arclight/Youer, or server-side anti-cheat mods, may treat stateId -1 or rapid clicks differently (unverified). Vanilla has no click-rate limit.
8. **Fabric.** Zenith (Fabric port for 1.20.1, by Safro, later maintained by TheWinABagel) and its successor Zenith Renewed (needs FakerLib and Zenith Attributes Renewed) exist on Modrinth. Packages, mappings (Loom/intermediary) and possibly menu internals differ. Not researched (unverified).

---

## Top porting risks (ranked)

1. **Trusting slots 3-5 outside the ack moment** (all versions). Previews are only valid inside the TAIL of `handleContainerContent`. Any later client-side `set` on slots 0-2 silently replaces them with client-seed results the server never corrects. Snapshot in the TAIL, invalidate on SetSlot 0-2, and ping (PICKUP/button 2/stateId -1) before the first evaluation.
2. **Ack state machine robustness** (all versions):
   - no reply when the menu is invalid or closed → timeout
   - an unrelated SetContent can arrive → count outstanding clicks and filter by `containerId`
   - a refused take followed by "place" would lift the input into the cursor → validate the slot-0 and cursor state after each ack
   - costs DataSlots arrive *after* the SetContent
3. **26.1.2 code churn.** New GUI/input/keybind APIs; the click packet is a record with `ContainerInput` and `HashedStack`; the SetContent packet uses record accessors; `placebo.dynreg.DynamicHolder`; `Identifier`; Java 25.
4. **Forge 1.20.1 build and runtime differences.** SRG runtime means refmap, `reobfJar` and `fg.deobf` deps. Also:
   - mixins are declared in the manifest, not `[[mixins]]`
   - `displayTest` is needed
   - no `@Mod(dist)`
   - Apotheosis 7 API: different packages, wildcard map key, different `AffixInstance` order, Adventure-module toggle, `attributeslib` mod id
5. **26.1 client has no reforging recipes** (Apotheosis 9.1.0, `A26:AdventureEvents.java:397`). Client `mayPickup`, `isValidRarityMat` and `getRecipeFor` are unusable; compute affordability from the DataSlots only. This could change in a later 9.x, so do not depend on either behaviour.
6. **Filter data is not portable 1.20 ↔ 1.21+.** Only 41 of 81 affix IDs survive, and durability is an affix in 1.20 but a component in 1.21+. Autocomplete must come from the synced runtime registry, which is empty outside a world.
7. **Shared-table and concurrency effects in multiplayer.** See section 8, items 3-5.
8. **No upstream for 1.21.11 / 26.2 / 26.3.** Apotheosis has no branch and no maven artifact for them (remote heads: 1.12…1.19, 1.20, 1.21, 26.1, `dev/121-schema-docs`). EAC ships those versions, but this mod cannot until Apotheosis does.
9. **Cosmetic.** Place-sound and animation fire on every reroll; no reforge sound for the player because there is no local prediction.

## Recommended branch naming plan

Mirror Easy-Auto-Cycler (`<loader>-<mc>`, tags `<loader>-v<mc>-<modversion>`, jar `${mod_id}-${mod_loader}-${minecraft_version}`):

| Branch | Target | Apotheosis range | Notes |
|---|---|---|---|
| `neoforge-1.21.1` | PoC baseline; `main` can track it at first, like EAC did | `[8.0.0,9)` | API verified unchanged 8.0.0–8.9.0 |
| `neoforge-26.1.2` | port 2 | `[9.0.0,10)` | same loader family. Copy the GUI/input changes from EAC `neoforge-26.1.2`; swap the click-packet and accessor code |
| `forge-1.20.1` | port 3 (done) | `[7.4.0,8)`: the augmenting table, `Affix.getAugmentingText` and `adventure.socket.SocketHelper` only exist from 7.4.0; every signature the port uses is identical in 7.4.0 and 7.4.8 (javap) | start from EAC `forge-1.20.1` build files (FG6 + MixinGradle + refmap). Also test on NeoForge 47.1.x, which Apotheosis 7 supports (unverified for this mod) |
| `fabric-1.20.1` | only on demand | Zenith / Zenith Renewed | separate research needed |

Keep the core state machine (ack counting, validation, filter evaluation) loader-neutral. Put one small per-branch adapter behind it for:
- packet construction
- mixin accessors
- the Apotheosis reads: choices, costs, rarity, `(affixId, level)` pairs, socket count, durability

## Unverified items
- 26.1.2 and 1.20.1 vanilla behaviour was checked from bytecode (javap), not decompiled source. Their line numbers come from LineNumberTables.
- Whether any common server-side mod (e.g. a recipe viewer) requests the reforging recipe type on 26.1, which would fill `ReforgingRecipeCache`.
- MixinExtras availability on Forge 1.20.1.
- Behaviour on hybrid servers and anti-cheat mods.
- Zenith internals.
- Forge-1.20.1 jar running on NeoForge 47.1.x.
- Apotheosis 7.0–7.3.x: not supported (no augmenting table, older socket package). 7.4.0–7.4.8 have the same API (checked with javap).
- Pixel-exact button placement: derived from the texture, not tested in game.
- Ordering of NeoForge `AdvancedContainerSetDataPayload` relative to the SetContent: reasoned from the code, not observed.
