package com.uncraftbar.easyautoreforger;

import static com.uncraftbar.easyautoreforger.Chat.bullet;
import static com.uncraftbar.easyautoreforger.Chat.error;
import static com.uncraftbar.easyautoreforger.Chat.message;
import static com.uncraftbar.easyautoreforger.Chat.playSound;

import com.uncraftbar.easyautoreforger.apoth.Affixes;
import com.uncraftbar.easyautoreforger.apoth.Feasibility;
import com.uncraftbar.easyautoreforger.apoth.ReforgeContext;
import com.uncraftbar.easyautoreforger.apoth.ReforgeTable;
import com.uncraftbar.easyautoreforger.config.ReforgeSettings;
import com.uncraftbar.easyautoreforger.filter.ChoiceScope;
import com.uncraftbar.easyautoreforger.filter.TargetBuild;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The auto-reforge loop.
 *
 * <p>Each round: read the three server-synced reforge choices, stop if one matches a build,
 * otherwise take the cheapest choice (the paid reforge that gives the server a new seed) and put
 * the result back into the table, which makes the server roll three new choices.</p>
 *
 * <p>Speed: both clicks of a round are sent together and the round is judged the moment the
 * server's full container resync for the put-back arrives (inside the packet handler, not on the
 * next tick). That makes one network round trip per reroll, the minimum for a client-side mod: the
 * next decision needs the server's new choices. Every round is checked against what the server
 * sent back, so a refused reroll or a preview mismatch stops the loop with the item in the table.</p>
 */
public final class ReforgeAutomation {
    public static final ReforgeAutomation INSTANCE = new ReforgeAutomation();

    private static final int ACK_TIMEOUT_TICKS = 100;
    private static final int STATUS_TICKS = 20 * 10;

    private enum Phase {
        IDLE,
        /** Sent a no-op click; waiting for a full resync before the first evaluation. */
        AWAIT_RESYNC,
        /** Sent "take the cheapest choice" and "put the result back" together; waiting for the result. */
        AWAIT_ROUND,
        /** Something went wrong with the item on the cursor; putting it back into the table, then stopping. */
        AWAIT_PUT_BACK
    }

    /** Dev self-test hook; null in normal play. */
    public interface Listener {
        default void onChoicesEvaluated(ReforgeTable table, boolean[] matched) {}

        default void onStopped(Component reason, boolean matchFound) {}
    }

    private ReforgeSettings settings = ReforgeSettings.load();

    private Phase phase = Phase.IDLE;
    private int containerId = -1;
    private int waitTicks;

    private List<TargetBuild> runBuilds = List.of();
    private ChoiceScope runScope = ChoiceScope.ANY;
    private int runMaxRerolls;
    private int rerolls;
    private ReforgeTable.Cost rerollCost = new ReforgeTable.Cost(0, 0, 0);
    private boolean creativeRun;
    private int startLevel;
    private Component materialName = Component.empty();
    /** The item in the table before this round, and the choice the round takes (what should come back). */
    private ItemStack roundInput = ItemStack.EMPTY;
    private ItemStack expectedTake = ItemStack.EMPTY;
    /** Why the run stops once the item is back in the table. */
    private Component putBackReason = Component.empty();
    /** Set when the user asked to stop mid-round: finish the round, check it, then stop. */
    @Nullable private Component stopRequest;

    private final boolean[] matchedChoices = new boolean[ReforgeTable.CHOICE_COUNT];
    private final ItemStack[] matchedStacks = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
    private int matchedContainerId = -1;
    @Nullable private Component status;
    private int statusTicks;

    @Nullable private Listener listener;

    private ReforgeAutomation() {}

    // --- settings -----------------------------------------------------------------------------

    /** Live settings. Screens edit a copy and hand it back through {@link #applySettings}. */
    public ReforgeSettings settings() {
        return settings;
    }

    public void applySettings(ReforgeSettings newSettings) {
        settings = new ReforgeSettings(newSettings);
        settings.save();
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    // --- control ------------------------------------------------------------------------------

    public boolean isRunning() {
        return phase != Phase.IDLE;
    }

    public int rerolls() {
        return rerolls;
    }

    /**
     * Start, or stop. A stop requested while a reroll is in flight lets that reroll finish, so the
     * item ends up back in the table instead of on the cursor (and a match on the last roll is
     * still reported). Pressing again while that finishes stops at once.
     */
    public void toggle() {
        if (!isRunning()) {
            start();
            return;
        }
        Component userStop = Component.translatable("chat.easyautoreforger.stopped.user");
        if ((phase == Phase.AWAIT_ROUND || phase == Phase.AWAIT_PUT_BACK) && stopRequest == null) {
            stopRequest = userStop;
            setStatus(Component.translatable("gui.easyautoreforger.status.stopping"));
            return;
        }
        stop(userStop, false);
    }

    public void start() {
        if (isRunning()) return;
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) return;

        ReforgeTable table = ReforgeTable.of(minecraft.screen);
        if (table == null) {
            error(Component.translatable("chat.easyautoreforger.error.no_table"));
            return;
        }
        if (!Affixes.loaded()) {
            error(Component.translatable("chat.easyautoreforger.error.not_loaded"));
            return;
        }
        if (!table.carried().isEmpty()) {
            error(Component.translatable("chat.easyautoreforger.error.cursor"));
            return;
        }
        if (table.input().isEmpty()) {
            error(Component.translatable("chat.easyautoreforger.error.no_item"));
            return;
        }
        if (table.rarity() == null) {
            error(Component.translatable("chat.easyautoreforger.error.no_material"));
            return;
        }

        ReforgeContext context = ReforgeContext.capture(minecraft.screen);
        if (context == null || context.rarityId() == null) return;
        List<TargetBuild> builds = settings.buildsFor(context.categoryId(), context.rarityId());
        if (builds.isEmpty()) {
            error(Component.translatable("chat.easyautoreforger.error.no_build", context.describe()));
            return;
        }

        Feasibility.Result feasibility = Feasibility.check(builds, context);
        if (!feasibility.canEverMatch()) {
            error(Component.translatable("chat.easyautoreforger.error.impossible", context.describe()));
            feasibility.problems().forEach(problem -> message(bullet(problem.message())));
            return;
        }
        for (Feasibility.Problem problem : feasibility.problems()) {
            message(Component.translatable("chat.easyautoreforger.warning.skipping", problem.message())
                .withStyle(ChatFormatting.YELLOW));
        }

        if (TargetBuild.firstMatch(table.input(), feasibility.possible()) >= 0) {
            error(Component.translatable("chat.easyautoreforger.error.already_matches"));
            return;
        }

        runBuilds = List.copyOf(feasibility.possible());
        runScope = settings.choiceScope();
        runMaxRerolls = settings.maxRerolls();
        rerolls = 0;
        rerollCost = table.cost(0);
        creativeRun = player.isCreative();
        startLevel = player.experienceLevel;
        materialName = table.material().getHoverName();
        stopRequest = null;
        clearMatch();

        containerId = table.containerId();
        phase = Phase.AWAIT_RESYNC;
        waitTicks = 0;
        if (!ResyncClicks.requestResync(containerId, table.carried())) {
            stop(Component.translatable("chat.easyautoreforger.stopped.no_connection"), true);
            return;
        }

        setStatus(Component.translatable("gui.easyautoreforger.status.starting"));
        message(Component.translatable("chat.easyautoreforger.started", context.describe(), Chat.limitText(runMaxRerolls))
            .withStyle(ChatFormatting.GREEN));
    }

    /** Stops the loop. Safe to call when idle. */
    public void stop(Component reason, boolean problem) {
        if (!isRunning()) return;
        phase = Phase.IDLE;

        MutableComponent line = Component.translatable("chat.easyautoreforger.stopped", reason)
            .withStyle(problem ? ChatFormatting.RED : ChatFormatting.YELLOW);
        if (rerolls > 0) line.append(Component.literal(" ")).append(spentText());
        message(line);
        setStatus(reason);
        if (problem) playSound(false);
        if (listener != null) listener.onStopped(reason, false);
    }

    // --- network callbacks and ticking --------------------------------------------------------

    /**
     * Called by the mixin right after the client applied a full container resync, on the main thread.
     * The round is judged and the next one sent from here, without waiting for the next client tick.
     */
    public void onContainerContent(int packetContainerId) {
        if (phase == Phase.IDLE || packetContainerId != containerId) return;
        try {
            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer player = minecraft.player;
            ReforgeTable table = ReforgeTable.of(minecraft.screen);
            if (player == null || table == null || table.containerId() != containerId) {
                stop(Component.translatable("chat.easyautoreforger.stopped.closed"), false);
                return;
            }
            waitTicks = 0;
            switch (phase) {
                case AWAIT_RESYNC -> afterChoicesSynced(table, player);
                case AWAIT_ROUND -> afterRound(table, player);
                case AWAIT_PUT_BACK -> afterPutBack(table);
                default -> {}
            }
        } catch (RuntimeException exception) {
            // Never let an error escape into vanilla's packet handling (that would disconnect the player).
            EasyAutoReforgerMod.LOGGER.error("Auto-reforge failed", exception);
            stop(Component.translatable("chat.easyautoreforger.stopped.error"), true);
        }
    }

    /** Timeouts and a closed table; the loop itself runs from {@link #onContainerContent}. */
    public void clientTick() {
        if (phase == Phase.IDLE) {
            if (statusTicks > 0) statusTicks--;
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ReforgeTable table = ReforgeTable.of(minecraft.screen);
        if (minecraft.player == null || table == null || table.containerId() != containerId) {
            stop(Component.translatable("chat.easyautoreforger.stopped.closed"), false);
            return;
        }
        if (++waitTicks >= ACK_TIMEOUT_TICKS) {
            stop(Component.translatable("chat.easyautoreforger.stopped.timeout"), true);
        }
    }

    /**
     * Judges a round from the resync. The take click carries the real state id, so normally only the
     * put-back is answered with a full resync. If the take's state id was stale it gets its own resync
     * first; those intermediate states are recognised and skipped.
     */
    private void afterRound(ReforgeTable table, LocalPlayer player) {
        ItemStack input = table.input();
        ItemStack carried = table.carried();
        if (carried.isEmpty() && ItemStack.matches(input, expectedTake)) {
            rerolls++;
            afterChoicesSynced(table, player);
        } else if ((input.isEmpty() && ItemStack.matches(carried, expectedTake))
                || (carried.isEmpty() && ItemStack.matches(input, roundInput))) {
            // The take's own resync (taken, or refused); the put-back's resync is still on its way.
        } else if (input.isEmpty() && ItemStack.matches(carried, roundInput)) {
            // The server refused the take, so the put-back click lifted the item instead.
            putBackThenStop(Component.translatable("chat.easyautoreforger.stopped.take_refused"));
        } else if (carried.isEmpty() && !input.isEmpty()) {
            // A different item than the previewed choice came back: the previews were not the server's.
            rerolls++;
            EasyAutoReforgerMod.LOGGER.warn("Reforge result differs from the previewed choice. Preview: {} Result: {}",
                expectedTake.getComponents(), input.getComponents());
            stop(Component.translatable("chat.easyautoreforger.stopped.desync"), true);
        } else if (input.isEmpty() && !carried.isEmpty()) {
            putBackThenStop(Component.translatable("chat.easyautoreforger.stopped.place_failed"));
        } else {
            stop(Component.translatable("chat.easyautoreforger.stopped.place_failed"), true);
        }
    }

    private void putBackThenStop(Component reason) {
        putBackReason = reason;
        phase = Phase.AWAIT_PUT_BACK;
        if (!ResyncClicks.send(containerId, ReforgeTable.INPUT_SLOT, 0, ContainerInput.PICKUP, ItemStack.EMPTY)) {
            stop(Component.translatable("chat.easyautoreforger.stopped.no_connection"), true);
        }
    }

    private void afterPutBack(ReforgeTable table) {
        boolean back = !table.input().isEmpty() && table.carried().isEmpty();
        stop(back ? putBackReason : Component.translatable("chat.easyautoreforger.stopped.place_failed"), true);
    }

    private void afterChoicesSynced(ReforgeTable table, LocalPlayer player) {
        if (table.material().isEmpty()) {
            stop(Component.translatable("chat.easyautoreforger.stopped.out_of_material", materialName), false);
            return;
        }
        if (table.input().isEmpty() || !table.carried().isEmpty() || table.rarity() == null || !table.hasAllChoices()) {
            stop(Component.translatable("chat.easyautoreforger.stopped.no_choices"), true);
            return;
        }

        boolean anyMatch = false;
        boolean[] matched = new boolean[ReforgeTable.CHOICE_COUNT];
        for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
            matched[index] = inScope(table, index, player)
                && TargetBuild.firstMatch(table.choice(index), runBuilds) >= 0;
            anyMatch |= matched[index];
        }
        if (listener != null) listener.onChoicesEvaluated(table, matched.clone());
        if (anyMatch) {
            onMatch(table, player, matched);
            return;
        }
        if (stopRequest != null) {
            stop(stopRequest, false);
            return;
        }
        if (runMaxRerolls > 0 && rerolls >= runMaxRerolls) {
            stop(Component.translatable("chat.easyautoreforger.stopped.limit", runMaxRerolls), false);
            return;
        }
        // Levels can lag a tick behind; if the server disagrees it refuses the take and the round is undone.
        ReforgeTable.Shortfall shortfall = table.shortfall(0, player);
        if (!shortfall.affordable()) {
            stop(Component.translatable("chat.easyautoreforger.stopped.cannot_afford", shortfallText(shortfall)), false);
            return;
        }
        sendRound(table);
    }

    /** Take the cheapest choice and put the result straight back, as two clicks in one go. */
    private void sendRound(ReforgeTable table) {
        roundInput = table.input().copy();
        expectedTake = table.choice(0).copy();
        phase = Phase.AWAIT_ROUND;
        waitTicks = 0;
        // The take uses the menu's real state id and no client prediction: the server answers with a few
        // slot updates. The put-back forces a full resync, which tells us the round is done.
        boolean sent = ResyncClicks.sendWithStateId(containerId, table.menu().getStateId(), ReforgeTable.FIRST_CHOICE_SLOT, 0,
                ContainerInput.PICKUP, ItemStack.EMPTY)
            && ResyncClicks.send(containerId, ReforgeTable.INPUT_SLOT, 0, ContainerInput.PICKUP, ItemStack.EMPTY);
        if (!sent) {
            stop(Component.translatable("chat.easyautoreforger.stopped.no_connection"), true);
            return;
        }
        if (stopRequest == null) setStatus(Component.translatable("gui.easyautoreforger.status.running", rerolls + 1));
    }

    private boolean inScope(ReforgeTable table, int index, LocalPlayer player) {
        return switch (runScope) {
            case ANY -> true;
            case CHEAPEST -> index == 0;
            case AFFORDABLE -> table.shortfall(index, player).affordable();
        };
    }

    private void onMatch(ReforgeTable table, LocalPlayer player, boolean[] matched) {
        matchedContainerId = table.containerId();
        int first = -1;
        for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
            matchedChoices[index] = matched[index];
            matchedStacks[index] = matched[index] ? table.choice(index).copy() : ItemStack.EMPTY;
            if (matched[index] && first < 0) first = index;
        }

        ItemStack stack = table.choice(first);
        MutableComponent found = rerolls == 0
            ? Component.translatable("chat.easyautoreforger.found.immediately", first + 1, stack.getDisplayName())
            : Component.translatable(rerolls == 1 ? "chat.easyautoreforger.found.one" : "chat.easyautoreforger.found",
                first + 1, rerolls, stack.getDisplayName());
        if (runBuilds.size() > 1) {
            found.append(Component.translatable("chat.easyautoreforger.found.build", TargetBuild.firstMatch(stack, runBuilds) + 1));
        }
        message(found.withStyle(ChatFormatting.GREEN));
        message(Component.literal("  ").append(Affixes.summary(stack)));

        ReforgeTable.Shortfall shortfall = table.shortfall(first, player);
        if (shortfall.affordable()) {
            message(Component.translatable("chat.easyautoreforger.found.take").withStyle(ChatFormatting.GRAY));
        } else {
            message(Component.translatable("chat.easyautoreforger.found.cannot_afford", shortfallText(shortfall))
                .withStyle(ChatFormatting.GOLD));
        }
        if (rerolls > 0) message(spentText().withStyle(ChatFormatting.GRAY));

        phase = Phase.IDLE;
        setStatus(Component.translatable("gui.easyautoreforger.status.found", first + 1));
        playSound(true);
        if (listener != null) listener.onStopped(Component.translatable("gui.easyautoreforger.status.found", first + 1), true);
    }

    // --- what the screen shows ----------------------------------------------------------------

    /** True while the given choice is the one that matched (cleared as soon as the choices change). */
    public boolean isHighlighted(ReforgeTable table, int index) {
        return matchedContainerId == table.containerId() && matchedChoices[index]
            && ItemStack.matches(table.choice(index), matchedStacks[index]);
    }

    @Nullable
    public Component statusLine() {
        if (isRunning()) return status;
        return statusTicks > 0 ? status : null;
    }

    private void setStatus(Component status) {
        this.status = status;
        this.statusTicks = STATUS_TICKS;
    }

    private void clearMatch() {
        matchedContainerId = -1;
        for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
            matchedChoices[index] = false;
            matchedStacks[index] = ItemStack.EMPTY;
        }
    }

    // --- messages -----------------------------------------------------------------------------

    private MutableComponent spentText() {
        if (creativeRun) {
            return Component.translatable(rerolls == 1 ? "chat.easyautoreforger.spent.creative.one"
                : "chat.easyautoreforger.spent.creative", rerolls);
        }
        LocalPlayer player = Minecraft.getInstance().player;
        int levels = player == null ? 0 : Math.max(0, startLevel - player.experienceLevel);
        return Component.translatable(rerolls == 1 ? "chat.easyautoreforger.spent.one" : "chat.easyautoreforger.spent", rerolls,
            rerolls * rerollCost.materials(), materialName,
            rerolls * rerollCost.sigils(), levels);
    }

    private Component shortfallText(ReforgeTable.Shortfall shortfall) {
        MutableComponent text = Component.empty();
        boolean first = true;
        if (shortfall.materials() > 0) {
            text.append(Component.translatable("chat.easyautoreforger.missing.materials", shortfall.materials(), materialName));
            first = false;
        }
        if (shortfall.sigils() > 0) {
            if (!first) text.append(", ");
            text.append(Component.translatable("chat.easyautoreforger.missing.sigils", shortfall.sigils()));
            first = false;
        }
        if (shortfall.levels() > 0) {
            if (!first) text.append(", ");
            text.append(Component.translatable("chat.easyautoreforger.missing.levels", shortfall.levels()));
        }
        return text;
    }


}
