package com.uncraftbar.easyautoreforger.dev;

import com.uncraftbar.easyautoreforger.EasyAutoReforgerMod;
import com.uncraftbar.easyautoreforger.AugmentAutomation;
import com.uncraftbar.easyautoreforger.ReforgeAutomation;
import com.uncraftbar.easyautoreforger.apoth.Affixes;
import com.uncraftbar.easyautoreforger.apoth.AugmentTable;
import com.uncraftbar.easyautoreforger.apoth.Feasibility;
import com.uncraftbar.easyautoreforger.apoth.OddsEstimator;
import com.uncraftbar.easyautoreforger.apoth.RarityRules;
import com.uncraftbar.easyautoreforger.apoth.ReforgeContext;
import com.uncraftbar.easyautoreforger.apoth.ReforgeTable;
import com.uncraftbar.easyautoreforger.config.ReforgeSettings;
import com.uncraftbar.easyautoreforger.filter.ChoiceScope;
import com.uncraftbar.easyautoreforger.filter.AffixRequirement;
import com.uncraftbar.easyautoreforger.filter.AugmentWish;
import com.uncraftbar.easyautoreforger.filter.TargetBuild;
import com.uncraftbar.easyautoreforger.gui.AugmentScreen;
import com.uncraftbar.easyautoreforger.gui.BuildList;
import com.uncraftbar.easyautoreforger.gui.BuilderScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Dev-only end-to-end test, run with {@code ./gradlew runClient -PdevTest=all}. Not in the release jar.
 *
 * <p>Creates a flat singleplayer world, places a reforging table with Godforged Pearls (Apotheosis 7:
 * {@code apotheosis:mythic_material}) and Sigils of Rebirth, gives a diamond sword, then drives the real automation in survival mode: an impossible
 * filter must be refused, a reroll limit must spend exactly that many rerolls, a likely filter must
 * be found, running out of materials must stop cleanly, and closing the table mid-run must not lose
 * the item. Every evaluation is compared against the integrated server's own choice slots.
 * Results go to the log ("[DEVTEST]") and {@code devtest-result.txt}; screenshots to {@code screenshots/}.</p>
 */
public final class DevSelfTest implements ReforgeAutomation.Listener, AugmentAutomation.Listener {
    private static final String WORLD = "eartest";
    private static final BlockPos TABLE = new BlockPos(2, -60, 0);
    private static final String MATERIAL = "apotheosis:mythic_material";
    private static final String SIGIL = "apotheosis:sigil_of_rebirth";

    private final String mode;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final List<Step> steps = new ArrayList<>();
    private final List<String> report = new ArrayList<>();
    private int stepIndex;
    private int stepTicks;
    private int failures;
    private boolean finished;

    // Observations from the automation listener.
    private int evaluations;
    private int mismatches;
    private boolean stopped;
    private boolean matchFound;
    private String stopReason = "";
    private Screen reforgingScreen;

    // Scenario state.
    private ResourceLocation categoryId;
    private ResourceLocation rarityId;
    private ResourceLocation likelyAffix;
    private int likelyMinRoll;
    private int materialsBefore;
    private int sigilsBefore;
    private int closedAtTick = -1;
    private int augmentRerolls;
    private int augmentBadRerolls;
    private int sigilsBeforeAugment;
    private ResourceLocation augmentWanted;
    private Screen augmentingScreen;
    private static final BlockPos AUGMENTER = new BlockPos(-2, -60, 0);
    private int materialsChangedAt = -1;
    private int stopPressedAt = -1;
    private boolean compareWithServer = true;
    private long speedStart;
    private ItemStack beforeRefusal = ItemStack.EMPTY;
    /** Augmenting: after the next reroll, take the table's sigils away on the server before the next round arrives. */
    private boolean removeSigilsAfterReroll;
    private int rerollsBeforeRefusal;

    private DevSelfTest(String mode) {
        this.mode = mode;
        buildSteps();
    }

    public static void start(String mode) {
        DevSelfTest test = new DevSelfTest(mode);
        MinecraftForge.EVENT_BUS.register(test);
        ReforgeAutomation.INSTANCE.setListener(test);
        AugmentAutomation.INSTANCE.setListener(test);
        log("self test armed (mode " + mode + ")");
    }

    private record Step(String name, int timeoutTicks, Supplier<Boolean> action) {}

    private void step(String name, int timeoutTicks, Supplier<Boolean> action) {
        steps.add(new Step(name, timeoutTicks, action));
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || finished) return;
        if (stepIndex >= steps.size()) {
            finish();
            return;
        }
        Step current = steps.get(stepIndex);
        stepTicks++;
        try {
            if (current.action().get()) {
                log("step done: " + current.name() + " (" + stepTicks + " ticks)");
                stepIndex++;
                stepTicks = 0;
            } else if (stepTicks > current.timeoutTicks()) {
                fail(current.name() + ": timed out after " + current.timeoutTicks() + " ticks");
                finish();
            }
        } catch (Throwable throwable) {
            EasyAutoReforgerMod.LOGGER.error("[DEVTEST] step {} threw", current.name(), throwable);
            fail(current.name() + ": " + throwable);
            finish();
        }
    }

    // --- ReforgeAutomation.Listener -------------------------------------------------------------

    @Override
    public void onChoicesEvaluated(ReforgeTable table, boolean[] matched) {
        evaluations++;
        if (!compareWithServer) return;
        List<ItemStack> server = serverChoices();
        for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
            if (server.size() <= index || !ItemStack.matches(table.choice(index), server.get(index))) {
                mismatches++;
                log("MISMATCH choice " + index + " client=" + table.choice(index).getTag()
                    + " server=" + (server.size() > index ? server.get(index).getTag() : "?"));
            }
        }
    }

    @Override
    public void onRerolled(ResourceLocation from, ResourceLocation to, float level) {
        augmentRerolls++;
        if (from.equals(to)) augmentBadRerolls++;
        if (removeSigilsAfterReroll) {
            // Queued before the loop sends its next round, so the server has no sigils left when that round
            // arrives, while the client still sees the sigils from the resync it is handling right now.
            removeSigilsAfterReroll = false;
            rerollsBeforeRefusal = AugmentAutomation.INSTANCE.rerolls();
            beforeRefusal = AugmentTable.of(minecraft.screen).item().copy();
            minecraft.getSingleplayerServer().execute(() -> serverPlayer().containerMenu.getSlot(AugmentTable.SIGIL_SLOT).set(ItemStack.EMPTY));
        }
    }

    @Override
    public void onStopped(Component reason, boolean matchFound) {
        this.stopped = true;
        this.matchFound = matchFound;
        this.stopReason = reason.getString();
        log("automation stopped: " + stopReason + " (match=" + matchFound + ", rerolls="
            + ReforgeAutomation.INSTANCE.rerolls() + ")");
    }

    // --- the scenario -------------------------------------------------------------------------

    private void buildSteps() {
        step("create world", 1200, () -> {
            if (minecraft.screen instanceof AccessibilityOnboardingScreen) {
                // First launch of a fresh game directory shows this before the title screen.
                minecraft.options.onboardAccessibility = false;
                minecraft.options.save();
                minecraft.setScreen(new TitleScreen());
                return false;
            }
            if (!(minecraft.screen instanceof TitleScreen) || stepTicks < 40) return false;
            deleteOldWorld();
            minecraft.createWorldOpenFlows().createFreshLevel(WORLD,
                new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(),
                    WorldDataConfiguration.DEFAULT),
                new WorldOptions(20261130L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                    .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            return true;
        });
        step("join world", 2400, () -> {
            if (minecraft.player == null || minecraft.level == null || minecraft.getSingleplayerServer() == null
                    || !Affixes.loaded() || minecraft.screen != null || stepTicks < 60) {
                return false;
            }
            // Keep the "move with WASD" tutorial toast from covering the screenshots.
            minecraft.getTutorial().setStep(TutorialSteps.NONE);
            minecraft.getToasts().clear();
            return true;
        });
        step("set up table", 200, () -> {
            String name = minecraft.player.getGameProfile().getName();
            serverCommands(
                "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "time set day",
                "tp " + name + " 0.5 -60 0.5 -90 30",
                "setblock " + pos(TABLE) + " apotheosis:reforging_table",
                tableInventory(64, 64),
                "clear " + name,
                "give " + name + " minecraft:diamond_sword",
                "xp set " + name + " 200 levels",
                "gamemode survival " + name);
            return true;
        });
        step("settle", 100, () -> stepTicks > 30);
        step("open table", 100, () -> {
            if (stepTicks == 1) {
                minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(TABLE).add(0, 0.5, 0), Direction.UP, TABLE, false));
            }
            if (ReforgeTable.of(minecraft.screen) == null) return false;
            reforgingScreen = minecraft.screen;
            return true;
        });
        step("put sword in table", 100, () -> {
            ReforgeTable table = table();
            if (stepTicks == 1) {
                AbstractContainerMenu menu = table.menu();
                for (int slot = ReforgeTable.FIRST_CHOICE_SLOT + ReforgeTable.CHOICE_COUNT; slot < menu.slots.size(); slot++) {
                    if (menu.getSlot(slot).getItem().is(Items.DIAMOND_SWORD)) {
                        // Normal vanilla click path, with client prediction, like a player would do it.
                        minecraft.gameMode.handleInventoryMouseClick(menu.containerId, slot, 0, ClickType.QUICK_MOVE, minecraft.player);
                        break;
                    }
                }
            }
            return stepTicks > 20 && table.input().is(Items.DIAMOND_SWORD) && table.hasAllChoices();
        });
        step("vanilla-synced choices equal the server's", 40, () -> {
            check("choices after a normal click match the server", choicesMatchServer());
            ReforgeContext context = ReforgeContext.capture(minecraft.screen);
            categoryId = context.categoryId();
            rarityId = context.rarityId();
            log("building for " + categoryId + " @ " + rarityId);
            return true;
        });

        step("impossible filter is refused", 20, () -> {
            ReforgeAutomation.INSTANCE.applySettings(settings(5, ChoiceScope.ANY,
                build(new ResourceLocation("apotheosis:armor/attribute/ironforged"), 0)));
            ReforgeAutomation.INSTANCE.start();
            check("start() refuses a filter that cannot roll on a sword", !ReforgeAutomation.INSTANCE.isRunning());
            return true;
        });

        step("pick a likely affix", 20, () -> {
            ReforgeContext context = ReforgeContext.capture(minecraft.screen);
            check("context captured", context != null && context.hasRarity());
            List<Affixes.LibraryEntry> options = Affixes.library(context).stream().filter(Affixes.LibraryEntry::possible).toList();
            log("possible affixes on this sword at this rarity: " + options.size());
            check("some affixes can roll", !options.isEmpty());
            double best = -1;
            for (Affixes.LibraryEntry option : options) {
                for (int minRoll : new int[] {70, 50, 0}) {
                    OddsEstimator.Estimate estimate = OddsEstimator.estimate(context, List.of(build(option.id(), minRoll)));
                    if (estimate == null) continue;
                    double odds = estimate.perChoice();
                    // Prefer 3-12% per choice: usually a few paid rerolls before the match, but not dozens.
                    double score = odds >= 0.03 && odds <= 0.12 ? 1 + odds : odds * 0.5;
                    if (score > best) {
                        best = score;
                        likelyAffix = option.id();
                        likelyMinRoll = minRoll;
                    }
                }
            }
            log("likely build: " + likelyAffix + " >= " + likelyMinRoll + "% (score " + best + ")");
            check("found a likely affix", likelyAffix != null);

            // More ability affixes than the rarity can roll must be caught up front (Apotheosis 7 Mythic: 3).
            int maxAbilities = RarityRules.of(context).maxAffixes("ability");
            log("mythic rolls at most " + RarityRules.of(context).maxAffixes("stat") + " stat and " + maxAbilities
                + " ability affixes, " + RarityRules.of(context).maxSockets() + " sockets");
            check("mythic rolls at least one ability affix", maxAbilities >= 1);
            List<ResourceLocation> abilities = options.stream().filter(option -> option.type().equals("ability"))
                .limit(maxAbilities + 1L).map(Affixes.LibraryEntry::id).toList();
            if (abilities.size() == maxAbilities + 1) {
                TargetBuild greedy = new TargetBuild(categoryId, rarityId);
                abilities.forEach(id -> greedy.put(new AffixRequirement(id, 0)));
                Feasibility.Result result = Feasibility.check(List.of(greedy), context);
                result.problems().forEach(problem -> log("build problem: " + problem.message().getString()));
                check(abilities.size() + " ability affixes in one build is impossible at mythic", !result.canEverMatch());
                TargetBuild most = new TargetBuild(categoryId, rarityId);
                abilities.subList(0, maxAbilities).forEach(id -> most.put(new AffixRequirement(id, 0)));
                check(maxAbilities + " ability affixes in one build are possible", Feasibility.check(List.of(most), context).canEverMatch());
            }
            TargetBuild tooManySockets = new TargetBuild(categoryId, rarityId);
            tooManySockets.setMinSockets(9);
            check("9 sockets is impossible at mythic", !Feasibility.check(List.of(tooManySockets), context).canEverMatch());
            return true;
        });

        step("reroll limit spends exactly 5 rerolls", 1200, () -> {
            if (stepTicks == 1) serverCommands(tableInventory(64, 64));
            if (stepTicks < 20) return false;
            if (stepTicks == 20) {
                resetObservations();
                ReforgeTable table = table();
                materialsBefore = table.materialCount();
                sigilsBefore = table.sigilCount();
                // A 100% roll practically never happens.
                ReforgeAutomation.INSTANCE.applySettings(settings(5, ChoiceScope.ANY, build(likelyAffix, 100)));
                ReforgeAutomation.INSTANCE.start();
                check("budget run started", ReforgeAutomation.INSTANCE.isRunning());
                return false;
            }
            if (!stopped) return false;
            ReforgeTable table = table();
            ReforgeTable.Cost cost = table.cost(0);
            check("stopped because of the limit", stopReason.contains("limit"));
            check("exactly 5 rerolls", ReforgeAutomation.INSTANCE.rerolls() == 5);
            check("6 evaluations (start + one per reroll)", evaluations == 6);
            check("no client/server choice mismatches", mismatches == 0);
            check("materials spent = 5 x " + cost.materials(), materialsBefore - table.materialCount() == 5 * cost.materials());
            check("sigils spent = 5 x " + cost.sigils(), sigilsBefore - table.sigilCount() == 5 * cost.sigils());
            check("server agrees on materials", serverSlotCount(ReforgeTable.MATERIAL_SLOT) == table.materialCount());
            check("item is back in the table", table.input().is(Items.DIAMOND_SWORD) && table.carried().isEmpty());
            return true;
        });

        step("stopping mid-run puts the item back", 1200, () -> {
            if (stepTicks == 1) serverCommands(tableInventory(64, 64));
            if (stepTicks < 20) return false;
            if (stepTicks == 20) {
                resetObservations();
                materialsChangedAt = -1;
                stopPressedAt = -1;
                ReforgeAutomation.INSTANCE.applySettings(settings(0, ChoiceScope.ANY, build(likelyAffix, 100)));
                ReforgeAutomation.INSTANCE.start();
                return false;
            }
            int rerolls = ReforgeAutomation.INSTANCE.rerolls();
            // A hopper or second player changing the materials mid-run: the server pushes slot updates the
            // client answers by recomputing previews with its own seed. The loop must not be fooled by that.
            if (materialsChangedAt < 0 && rerolls >= 2) {
                serverCommands(tableInventory(60, 64));
                materialsChangedAt = rerolls;
            }
            if (stepTicks == 24) screenshot("eartest-0-running.png");
            if (stopPressedAt < 0 && materialsChangedAt >= 0 && rerolls >= materialsChangedAt + 4) {
                ReforgeAutomation.INSTANCE.toggle(); // like pressing R
                stopPressedAt = rerolls;
            }
            if (!stopped) return false;
            ReforgeTable table = table();
            check("stopped by the user (" + stopReason + ")", stopReason.contains("stopped by you"));
            check("kept rerolling across the material change (" + rerolls + " rerolls, change at " + materialsChangedAt + ")",
                materialsChangedAt >= 0 && rerolls >= materialsChangedAt + 4);
            check("stop finished the reroll in flight (" + stopPressedAt + " -> " + rerolls + ")",
                rerolls - stopPressedAt <= 1);
            check("item back in the table, cursor empty", table.input().is(Items.DIAMOND_SWORD) && table.carried().isEmpty());
            check("server has the sword in the table too", serverSlotIsSword());
            check("no client/server choice mismatches", mismatches == 0);
            return true;
        });

        step("likely filter is found", 2400, () -> {
            if (stepTicks == 1) serverCommands(tableInventory(64, 64));
            if (stepTicks < 20) return false;
            if (stepTicks == 20) {
                resetObservations();
                ReforgeAutomation.INSTANCE.applySettings(settings(200, ChoiceScope.ANY, build(likelyAffix, likelyMinRoll)));
                ReforgeAutomation.INSTANCE.start();
                if (!ReforgeAutomation.INSTANCE.isRunning()) {
                    // Earlier rerolls can leave the sword already matching this random build; start() must refuse then.
                    boolean alreadyMatches = TargetBuild.firstMatch(table().input(), List.of(build(likelyAffix, likelyMinRoll))) >= 0;
                    check("start() refused only because the sword already matches", alreadyMatches);
                    return true;
                }
                return false;
            }
            if (!stopped) return false;
            ReforgeTable table = table();
            check("match found (" + stopReason + ")", matchFound);
            log("match took " + ReforgeAutomation.INSTANCE.rerolls() + " paid rerolls, " + evaluations + " evaluations");
            check("no client/server choice mismatches", mismatches == 0);
            boolean highlightedMatches = false;
            List<ItemStack> server = serverChoices();
            List<TargetBuild> builds = ReforgeAutomation.INSTANCE.settings().buildsFor(categoryId, rarityId);
            for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
                if (!ReforgeAutomation.INSTANCE.isHighlighted(table, index)) continue;
                highlightedMatches = TargetBuild.firstMatch(table.choice(index), builds) >= 0
                    && TargetBuild.firstMatch(server.get(index), builds) >= 0;
                log("highlighted choice " + (index + 1) + ": " + Affixes.summary(table.choice(index)).getString());
            }
            check("highlighted choice really matches on client and server", highlightedMatches);
            return true;
        });
        step("screenshot: match highlight", 40, () -> {
            if (stepTicks == 10) screenshot("eartest-1-match.png");
            return stepTicks > 15;
        });
        step("screenshots: builder views", 260, () -> {
            if (stepTicks == 1) minecraft.setScreen(new BuilderScreen(reforgingScreen));
            if (stepTicks == 25) screenshot("eartest-2-builder.png");
            if (stepTicks == 30 && minecraft.screen instanceof BuilderScreen builder) {
                builder.select(new BuildList.EditAffix(likelyAffix));
            }
            if (stepTicks == 50) screenshot("eartest-3-affix.png");
            if (stepTicks == 55 && minecraft.screen instanceof BuilderScreen builder) builder.select(new BuildList.EditSockets());
            if (stepTicks == 75) screenshot("eartest-4-sockets.png");
            if (stepTicks == 80 && minecraft.screen instanceof BuilderScreen builder) builder.select(new BuildList.AddAffix("stat"));
            if (stepTicks == 90 && minecraft.screen instanceof BuilderScreen builder) {
                builder.children().stream().filter(child -> child instanceof EditBox).findFirst()
                    .ifPresent(child -> ((EditBox) child).setValue("attack"));
            }
            if (stepTicks == 110) screenshot("eartest-5-search.png");
            if (stepTicks == 115 && minecraft.screen instanceof BuilderScreen builder) {
                // "+" starts an alternative build: an empty item to fill.
                builder.children().stream().filter(child -> child instanceof Button button
                        && button.getMessage().getString().equals("+"))
                    .findFirst().ifPresent(child -> ((Button) child).onPress());
            }
            if (stepTicks == 135) screenshot("eartest-7-new-build.png");
            if (stepTicks == 140) minecraft.setScreen(new BuilderScreen(null));
            if (stepTicks == 160) screenshot("eartest-6-overview.png");
            if (stepTicks == 165) minecraft.setScreen(reforgingScreen);
            return stepTicks > 175 && ReforgeTable.of(minecraft.screen) != null;
        });

        step("running out of materials stops cleanly", 1200, () -> {
            ReforgeTable table = table();
            int cost = table.cost(0).materials();
            if (stepTicks == 1) {
                // Enough for exactly two rerolls plus one leftover pearl.
                serverCommands(tableInventory(cost * 2 + 1, 64));
                return false;
            }
            if (stepTicks == 25) {
                check("table now holds " + (cost * 2 + 1) + " pearls", table.materialCount() == cost * 2 + 1);
                resetObservations();
                ReforgeAutomation.INSTANCE.applySettings(settings(0, ChoiceScope.ANY, build(likelyAffix, 100)));
                ReforgeAutomation.INSTANCE.start();
                return false;
            }
            if (stepTicks < 25 || !stopped) return false;
            check("stopped for missing materials (" + stopReason + ")", stopReason.contains("not enough"));
            check("exactly 2 rerolls", ReforgeAutomation.INSTANCE.rerolls() == 2);
            check("1 pearl left", table.materialCount() == 1);
            check("no client/server choice mismatches", mismatches == 0);
            return true;
        });

        step("a refused reroll puts the sword back", 600, () -> {
            String name = minecraft.player.getGameProfile().getName();
            if (stepTicks == 1) serverCommands(tableInventory(64, 64), "xp set " + name + " 0 levels");
            if (stepTicks < 30) return false;
            if (stepTicks == 30) {
                // The client believes it has levels the server does not: like a level update still in flight.
                minecraft.player.experienceLevel = 200;
                resetObservations();
                materialsBefore = table().materialCount();
                ReforgeAutomation.INSTANCE.applySettings(settings(0, ChoiceScope.ANY, build(likelyAffix, 100)));
                ReforgeAutomation.INSTANCE.start();
                return false;
            }
            if (!stopped) return false;
            ReforgeTable table = table();
            check("stopped because the server refused (" + stopReason + ")", stopReason.contains("refused"));
            check("no reroll was counted", ReforgeAutomation.INSTANCE.rerolls() == 0);
            check("sword back in the table, cursor empty", table.input().is(Items.DIAMOND_SWORD) && table.carried().isEmpty());
            check("server has the sword in the table too", serverSlotIsSword());
            check("nothing was spent", table.materialCount() == materialsBefore);
            serverCommands("xp set " + name + " 200 levels");
            return true;
        });

        step("speed: 50 rerolls in creative", 3000, () -> {
            String name = minecraft.player.getGameProfile().getName();
            if (stepTicks == 1) serverCommands("gamemode creative " + name);
            if (stepTicks < 20) return false;
            if (stepTicks == 20) {
                resetObservations();
                compareWithServer = false; // the server cross-check blocks the client thread; keep it out of the timing
                ReforgeAutomation.INSTANCE.applySettings(settings(50, ChoiceScope.ANY, build(likelyAffix, 100)));
                speedStart = System.nanoTime();
                ReforgeAutomation.INSTANCE.start();
                return false;
            }
            if (!stopped) return false;
            long millis = (System.nanoTime() - speedStart) / 1_000_000;
            int rerolls = ReforgeAutomation.INSTANCE.rerolls();
            log(String.format(java.util.Locale.ROOT, "SPEED %d rerolls in %d ms = %.1f ms per reroll (%.1f per second), client fps %d",
                rerolls, millis, millis / (double) Math.max(1, rerolls), rerolls * 1000.0 / Math.max(1, millis), minecraft.getFps()));
            check("speed run did 50 rerolls (" + stopReason + ")", rerolls == 50);
            compareWithServer = true;
            serverCommands("gamemode survival " + name);
            return true;
        });

        step("closing the table mid-run keeps the sword", 1200, () -> {
            if (stepTicks == 1) {
                serverCommands(tableInventory(64, 64));
                return false;
            }
            if (stepTicks == 20) {
                resetObservations();
                ReforgeAutomation.INSTANCE.applySettings(settings(0, ChoiceScope.ANY, build(likelyAffix, 100)));
                ReforgeAutomation.INSTANCE.start();
                return false;
            }
            if (closedAtTick < 0) {
                if (stepTicks > 20 && ReforgeAutomation.INSTANCE.rerolls() >= 2 && minecraft.screen != null) {
                    minecraft.player.closeContainer();
                    closedAtTick = stepTicks;
                }
                return false;
            }
            if (stepTicks - closedAtTick < 30) return false; // let the server return items and sync the inventory
            check("automation stopped when the table closed", !ReforgeAutomation.INSTANCE.isRunning());
            int swords = minecraft.player.getInventory().countItem(Items.DIAMOND_SWORD);
            check("exactly one sword in the client inventory (" + swords + ")", swords == 1);
            check("exactly one sword on the server", serverSwordCount() == 1);
            return true;
        });

        step("augment: open the augmenting table with the sword", 200, () -> {
            if (stepTicks == 1) {
                // Apotheosis 7 augmenting costs no experience, only Sigils of Enhancement.
                serverCommands("setblock " + pos(AUGMENTER) + " apotheosis:augmenting_table",
                    "data merge block " + pos(AUGMENTER) + " {inventory:{Size:1,Items:[{Slot:0,id:\"apotheosis:sigil_of_enhancement\",Count:64b}]}}");
            }
            if (stepTicks == 25) {
                minecraft.gameMode.useItemOn(minecraft.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(AUGMENTER).add(0, 0.5, 0), Direction.UP, AUGMENTER, false));
            }
            if (stepTicks == 35) {
                AugmentTable table = AugmentTable.of(minecraft.screen);
                check("augmenting screen opened", table != null);
                if (table == null) return true;
                augmentingScreen = minecraft.screen;
                AbstractContainerMenu menu = table.menu();
                for (int slot = 2; slot < menu.slots.size(); slot++) {
                    if (menu.getSlot(slot).getItem().is(Items.DIAMOND_SWORD)) {
                        minecraft.gameMode.handleInventoryMouseClick(menu.containerId, slot, 0, ClickType.QUICK_MOVE, minecraft.player);
                        break;
                    }
                }
            }
            if (stepTicks < 55) return false;
            AugmentTable table = AugmentTable.of(minecraft.screen);
            check("sword with affixes in the augmenting table", table != null && table.item().is(Items.DIAMOND_SWORD)
                && !AugmentTable.affixLevels(table.item()).isEmpty());
            check("table holds 64 Sigils of Enhancement", table != null && table.sigilCount() == 64);
            return true;
        });

        step("augment: impossible wish is refused", 20, () -> {
            AugmentTable table = AugmentTable.of(minecraft.screen);
            ItemStack item = table.item();
            ResourceLocation target = pickAugmentTarget(item);
            check("picked an affix to reroll (" + target + ")", target != null);
            AugmentAutomation.INSTANCE.setTarget(target);
            // A wish that no reroll of this affix can produce: an affix already on the item.
            ResourceLocation other = AugmentTable.affixLevels(item).keySet().stream().filter(id -> !id.equals(target)).findFirst().orElseThrow();
            ReforgeSettings settings = settings(5, ChoiceScope.ANY);
            settings.wishes().add(wish(item, target, other, 0));
            ReforgeAutomation.INSTANCE.applySettings(settings);
            AugmentAutomation.INSTANCE.start();
            check("start() refuses a wish that cannot roll", !AugmentAutomation.INSTANCE.isRunning());
            return true;
        });

        step("augment: limit of 3 rerolls", 600, () -> {
            AugmentTable table = AugmentTable.of(minecraft.screen);
            ItemStack item = table.item();
            ResourceLocation target = AugmentAutomation.INSTANCE.target();
            if (stepTicks == 1) {
                resetObservations();
                augmentRerolls = 0;
                augmentBadRerolls = 0;
                sigilsBeforeAugment = table.sigilCount();
                ResourceLocation wanted = topAlternative(item, target);
                ReforgeSettings settings = settings(3, ChoiceScope.ANY);
                settings.wishes().add(wish(item, target, wanted, 100)); // a 100% roll practically never happens
                ReforgeAutomation.INSTANCE.applySettings(settings);
                AugmentAutomation.INSTANCE.start();
                check("augment run started", AugmentAutomation.INSTANCE.isRunning());
                return false;
            }
            if (!stopped) return false;
            check("stopped because of the limit (" + stopReason + ")", stopReason.contains("limit"));
            check("exactly 3 rerolls", AugmentAutomation.INSTANCE.rerolls() == 3 && augmentRerolls == 3);
            check("every reroll replaced the affix with a different one", augmentBadRerolls == 0);
            check("3 Sigils of Enhancement spent", sigilsBeforeAugment - table.sigilCount() == 3 * AugmentTable.rerollSigilCost());
            check("the target follows the rerolled slot", AugmentTable.affixLevels(item).containsKey(AugmentAutomation.INSTANCE.target()));
            check("client item equals the server's", ItemStack.matches(item, serverSlotItem(AugmentTable.ITEM_SLOT)));
            return true;
        });

        step("augment: finds a wanted affix", 2400, () -> {
            AugmentTable table = AugmentTable.of(minecraft.screen);
            if (stepTicks == 1) {
                resetObservations();
                augmentRerolls = 0;
                ItemStack item = table.item();
                ResourceLocation target = AugmentAutomation.INSTANCE.target();
                augmentWanted = topAlternative(item, target);
                ReforgeSettings settings = settings(200, ChoiceScope.ANY);
                settings.wishes().add(wish(item, target, augmentWanted, 0));
                ReforgeAutomation.INSTANCE.applySettings(settings);
                AugmentAutomation.INSTANCE.start();
                log("augmenting " + target + " until " + augmentWanted + " (chance "
                    + AugmentTable.alternatives(minecraft.player, item, target).get(augmentWanted) + ")");
                return false;
            }
            if (!stopped) return false;
            ItemStack item = table.item();
            check("wanted affix found (" + stopReason + ")", matchFound);
            log("augment match took " + AugmentAutomation.INSTANCE.rerolls() + " rerolls");
            check("item now has the wanted affix", AugmentTable.affixLevels(item).containsKey(augmentWanted));
            check("server item has it too", AugmentTable.affixLevels(serverSlotItem(AugmentTable.ITEM_SLOT)).containsKey(augmentWanted));
            return true;
        });
        step("screenshot: augmenting table", 30, () -> {
            if (stepTicks == 10) screenshot("eartest-8-augmenting.png");
            return stepTicks > 15;
        });
        step("screenshots: augment editor", 120, () -> {
            if (stepTicks == 1) minecraft.setScreen(new AugmentScreen(augmentingScreen));
            if (stepTicks == 25) screenshot("eartest-9-augment-editor.png");
            if (stepTicks == 30 && minecraft.screen instanceof AugmentScreen editor) {
                // Pick another affix to reroll: the right side lists what it can become, with chances.
                ResourceLocation other = AugmentTable.affixLevels(AugmentTable.of(augmentingScreen).item()).keySet().stream()
                    .filter(id -> !id.equals(AugmentAutomation.INSTANCE.target())).findFirst().orElse(null);
                if (other != null) editor.children().stream().filter(child -> child instanceof BuildList).findFirst()
                    .ifPresent(child -> ((BuildList) child).setSelected(((BuildList) child).children().stream()
                        .filter(row -> row.getNarration().getString().equals(Affixes.displayName(other).getString()))
                        .findFirst().orElse(null)));
            }
            if (stepTicks == 55) screenshot("eartest-10-augment-library.png");
            if (stepTicks == 60) minecraft.setScreen(augmentingScreen);
            return stepTicks > 70 && AugmentTable.of(minecraft.screen) != null;
        });

        step("augment: a refused reroll stops cleanly", 600, () -> {
            AugmentTable table = AugmentTable.of(minecraft.screen);
            if (stepTicks == 1) {
                // Apotheosis 7 rerolls cost only a sigil, and every resync shows the client the real sigil count. So the
                // server loses its sigils right after a reroll, before the loop's next round arrives (see onRerolled):
                // the client still believes it can pay, the server refuses.
                resetObservations();
                ItemStack item = table.item();
                ResourceLocation target = pickAugmentTarget(item);
                AugmentAutomation.INSTANCE.setTarget(target);
                augmentWanted = topAlternative(item, target);
                ReforgeSettings settings = settings(0, ChoiceScope.ANY);
                settings.wishes().add(wish(item, target, augmentWanted, 100));
                ReforgeAutomation.INSTANCE.applySettings(settings);
                removeSigilsAfterReroll = true;
                AugmentAutomation.INSTANCE.start();
                return false;
            }
            if (!stopped) return false;
            check("augment stopped as refused (" + stopReason + ")", stopReason.contains("refused"));
            check("the refused round changed nothing", ItemStack.matches(table.item(), beforeRefusal));
            check("only the reroll before the refusal counted (" + AugmentAutomation.INSTANCE.rerolls() + ")",
                AugmentAutomation.INSTANCE.rerolls() == rerollsBeforeRefusal);
            check("client item equals the server's", ItemStack.matches(table.item(), serverSlotItem(AugmentTable.ITEM_SLOT)));
            check("server has no sigils left", serverSlotCount(AugmentTable.SIGIL_SLOT) == 0);
            return true;
        });

        step("restore filters for manual testing", 20, () -> {
            ReforgeAutomation.INSTANCE.applySettings(settings(ReforgeSettings.DEFAULT_MAX_REROLLS, ChoiceScope.ANY,
                build(likelyAffix, likelyMinRoll)));
            return true;
        });
    }

    // --- helpers -------------------------------------------------------------------------------

    private ReforgeTable table() {
        ReforgeTable table = ReforgeTable.of(minecraft.screen);
        if (table == null) throw new IllegalStateException("reforging table is not open");
        return table;
    }

    private static ReforgeSettings settings(int maxRerolls, ChoiceScope scope, TargetBuild... builds) {
        ReforgeSettings settings = new ReforgeSettings();
        settings.setMaxRerolls(maxRerolls);
        settings.setChoiceScope(scope);
        settings.builds().addAll(List.of(builds));
        return settings;
    }

    /** First affix on the item that has at least one alternative. */
    @Nullable
    private ResourceLocation pickAugmentTarget(ItemStack item) {
        for (ResourceLocation id : AugmentTable.affixLevels(item).keySet()) {
            if (!AugmentTable.alternatives(minecraft.player, item, id).isEmpty()) return id;
        }
        return null;
    }

    /** The most likely outcome of rerolling {@code target}. */
    private ResourceLocation topAlternative(ItemStack item, ResourceLocation target) {
        return AugmentTable.alternatives(minecraft.player, item, target).entrySet().stream()
            .max(java.util.Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    private static AugmentWish wish(ItemStack item, ResourceLocation target, ResourceLocation wanted, int minRoll) {
        ReforgeContext context = ReforgeContext.ofItem(item);
        AugmentWish wish = new AugmentWish(context.categoryId(), context.rarityId(), Affixes.typeKey(target));
        wish.put(new AffixRequirement(wanted, minRoll));
        return wish;
    }

    private ItemStack serverSlotItem(int slot) {
        return onServer(() -> serverPlayer().containerMenu.getSlot(slot).getItem().copy());
    }

    private TargetBuild build(ResourceLocation affix, int minRoll) {
        TargetBuild build = new TargetBuild(categoryId, rarityId);
        build.put(new AffixRequirement(affix, minRoll));
        return build;
    }

    private void resetObservations() {
        evaluations = 0;
        mismatches = 0;
        stopped = false;
        matchFound = false;
        stopReason = "";
    }

    private static String pos(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static String tableInventory(int materials, int sigils) {
        // 1.20.1 item NBT: "Count" as a byte (1.20.5+ uses "count").
        return "data merge block " + pos(TABLE) + " {inventory:{Size:2,Items:[{Slot:0,id:\"" + MATERIAL + "\",Count:" + materials
            + "b},{Slot:1,id:\"" + SIGIL + "\",Count:" + sigils + "b}]}}";
    }

    private void serverCommands(String... commands) {
        MinecraftServer server = minecraft.getSingleplayerServer();
        server.execute(() -> {
            for (String command : commands) {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
            }
        });
    }

    private <T> T onServer(Supplier<T> supplier) {
        try {
            return minecraft.getSingleplayerServer().submit(supplier).get(5, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException("server task failed", exception);
        }
    }

    private ServerPlayer serverPlayer() {
        return minecraft.getSingleplayerServer().getPlayerList().getPlayer(minecraft.player.getUUID());
    }

    private List<ItemStack> serverChoices() {
        return onServer(() -> {
            List<ItemStack> stacks = new ArrayList<>();
            AbstractContainerMenu menu = serverPlayer().containerMenu;
            if (menu.slots.size() > ReforgeTable.FIRST_CHOICE_SLOT + 2) {
                for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
                    stacks.add(menu.getSlot(ReforgeTable.FIRST_CHOICE_SLOT + index).getItem().copy());
                }
            }
            return stacks;
        });
    }

    private int serverSlotCount(int slot) {
        return onServer(() -> serverPlayer().containerMenu.getSlot(slot).getItem().getCount());
    }

    private boolean serverSlotIsSword() {
        return onServer(() -> serverPlayer().containerMenu.getSlot(ReforgeTable.INPUT_SLOT).getItem().is(Items.DIAMOND_SWORD)
            && serverPlayer().containerMenu.getCarried().isEmpty());
    }

    private int serverSwordCount() {
        return onServer(() -> {
            ServerPlayer player = serverPlayer();
            int carried = player.containerMenu.getCarried().is(Items.DIAMOND_SWORD) ? 1 : 0;
            return player.getInventory().countItem(Items.DIAMOND_SWORD) + carried;
        });
    }

    private boolean choicesMatchServer() {
        ReforgeTable table = table();
        List<ItemStack> server = serverChoices();
        for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
            if (server.size() <= index || !ItemStack.matches(table.choice(index), server.get(index))) return false;
        }
        return true;
    }

    private void screenshot(String name) {
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(), message -> log(message.getString()));
    }

    private void deleteOldWorld() {
        Path world = minecraft.getLevelSource().getBaseDir().resolve(WORLD);
        if (!Files.exists(world)) return;
        try (Stream<Path> paths = Files.walk(world)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException exception) {
            log("could not delete old test world: " + exception);
        }
    }

    private void check(String what, boolean ok) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        report.add(line);
        if (!ok) failures++;
        log(line);
    }

    private void fail(String what) {
        report.add("FAIL " + what);
        failures++;
        log("FAIL " + what);
    }

    private void finish() {
        if (finished) return;
        finished = true;
        ReforgeAutomation.INSTANCE.setListener(null);
        report.add(0, (failures == 0 ? "ALL PASSED" : failures + " FAILED") + " (" + report.size() + " checks)");
        log("RESULT " + report.get(0));
        try {
            Files.write(minecraft.gameDirectory.toPath().resolve("devtest-result.txt"), report, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            log("could not write result file: " + exception);
        }
        if (!"keep".equals(mode) && !mode.endsWith("-keep")) {
            minecraft.execute(minecraft::stop);
        }
    }

    private static void log(String message) {
        EasyAutoReforgerMod.LOGGER.info("[DEVTEST] {}", message);
    }
}
