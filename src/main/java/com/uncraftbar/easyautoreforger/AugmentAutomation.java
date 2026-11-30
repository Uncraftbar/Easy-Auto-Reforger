package com.uncraftbar.easyautoreforger;

import static com.uncraftbar.easyautoreforger.Chat.error;
import static com.uncraftbar.easyautoreforger.Chat.message;
import static com.uncraftbar.easyautoreforger.Chat.playSound;

import com.uncraftbar.easyautoreforger.apoth.Affixes;
import com.uncraftbar.easyautoreforger.apoth.AugmentTable;
import com.uncraftbar.easyautoreforger.apoth.ReforgeContext;
import com.uncraftbar.easyautoreforger.filter.AffixRequirement;
import com.uncraftbar.easyautoreforger.filter.AugmentWish;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The augmenting loop: reroll one affix until it turns into one of the wanted affixes.
 *
 * <p>Each round sends the table's reroll button for the current affix plus a no-op click with state
 * id -1, so the server answers with one full container resync after performing the reroll. The round
 * is judged the moment that resync arrives: exactly the rerolled affix must have changed. Unchanged
 * means the server refused (levels or sigils), anything else stops the loop. One network round trip
 * per reroll, like the reforging loop.</p>
 */
public final class AugmentAutomation {
    public static final AugmentAutomation INSTANCE = new AugmentAutomation();

    private static final int ACK_TIMEOUT_TICKS = 100;
    private static final int STATUS_TICKS = 20 * 10;

    private enum Phase {
        IDLE,
        AWAIT_RESYNC,
        AWAIT_REROLL
    }

    /** Dev self-test hook; null in normal play. */
    public interface Listener {
        default void onRerolled(ResourceLocation from, ResourceLocation to, float level) {}

        default void onStopped(Component reason, boolean matchFound) {}
    }

    private Phase phase = Phase.IDLE;
    private int containerId = -1;
    private int waitTicks;

    /** The affix that gets rerolled. Picked in the editor; follows the slot as it changes. */
    @Nullable private ResourceLocation target;
    private List<AffixRequirement> runWanted = List.of();
    private Map<ResourceLocation, Float> before = Map.of();
    private int rerolls;
    private int runMaxRerolls;
    private int startLevel;
    private boolean creativeRun;
    @Nullable private Component stopRequest;
    @Nullable private Component status;
    private int statusTicks;
    @Nullable private Listener listener;

    private AugmentAutomation() {}

    public boolean isRunning() {
        return phase != Phase.IDLE;
    }

    public int rerolls() {
        return rerolls;
    }

    @Nullable
    public ResourceLocation target() {
        return target;
    }

    public void setTarget(@Nullable ResourceLocation target) {
        this.target = target;
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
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

    // --- control ------------------------------------------------------------------------------

    public void toggle() {
        if (!isRunning()) {
            start();
            return;
        }
        Component userStop = Component.translatable("chat.easyautoreforger.stopped.user");
        if (phase == Phase.AWAIT_REROLL && stopRequest == null) {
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

        AugmentTable table = AugmentTable.of(minecraft.screen);
        if (table == null) {
            error(Component.translatable("chat.easyautoreforger.augment.error.no_table"));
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
        ItemStack item = table.item();
        ReforgeContext context = ReforgeContext.ofItem(item);
        if (context == null || context.rarityId() == null) {
            error(Component.translatable("chat.easyautoreforger.augment.error.no_item"));
            return;
        }
        Map<ResourceLocation, Float> levels = AugmentTable.affixLevels(item);
        if (target == null || !levels.containsKey(target)) {
            error(Component.translatable("chat.easyautoreforger.augment.error.no_target"));
            return;
        }
        String type = Affixes.typeKey(target);
        AugmentWish wish = type == null ? null
            : ReforgeAutomation.INSTANCE.settings().wishFor(context.categoryId(), context.rarityId(), type);
        if (wish == null || wish.wanted().isEmpty()) {
            error(Component.translatable("chat.easyautoreforger.augment.error.no_wish", Affixes.displayName(target)));
            return;
        }

        Map<ResourceLocation, Double> alternatives = AugmentTable.alternatives(player, item, target);
        List<AffixRequirement> possible = wish.wanted().stream()
            .filter(wanted -> alternatives.containsKey(wanted.affixId()) || wanted.affixId().equals(target))
            .toList();
        if (possible.isEmpty()) {
            error(Component.translatable("chat.easyautoreforger.augment.error.impossible", Affixes.displayName(target)));
            return;
        }
        runWanted = possible;
        if (satisfied(item, target, levels.get(target)) != null) {
            error(Component.translatable("chat.easyautoreforger.augment.error.already", Affixes.displayName(target)));
            return;
        }
        AugmentTable.Shortfall shortfall = table.shortfall(player);
        if (!shortfall.affordable()) {
            error(Component.translatable("chat.easyautoreforger.augment.error.cannot_afford", shortfallText(shortfall)));
            return;
        }

        runMaxRerolls = ReforgeAutomation.INSTANCE.settings().maxRerolls();
        rerolls = 0;
        creativeRun = player.isCreative();
        startLevel = player.experienceLevel;
        stopRequest = null;
        containerId = table.containerId();
        phase = Phase.AWAIT_RESYNC;
        waitTicks = 0;
        if (!ResyncClicks.requestResync(containerId, table.carried())) {
            stop(Component.translatable("chat.easyautoreforger.stopped.no_connection"), true);
            return;
        }
        setStatus(Component.translatable("gui.easyautoreforger.status.starting"));
        message(Component.translatable("chat.easyautoreforger.augment.started", Affixes.displayName(target),
            runWanted.size(), Chat.limitText(runMaxRerolls)).withStyle(ChatFormatting.GREEN));
    }

    public void stop(Component reason, boolean problem) {
        if (!isRunning()) return;
        phase = Phase.IDLE;
        MutableComponent line = Component.translatable("chat.easyautoreforger.augment.stopped", reason)
            .withStyle(problem ? ChatFormatting.RED : ChatFormatting.YELLOW);
        if (rerolls > 0) line.append(Component.literal(" ")).append(spentText());
        message(line);
        setStatus(reason);
        if (problem) playSound(false);
        if (listener != null) listener.onStopped(reason, false);
    }

    // --- network callback and ticking ---------------------------------------------------------

    /** Called by the mixin right after the client applied a full container resync, on the main thread. */
    public void onContainerContent(int packetContainerId) {
        if (phase == Phase.IDLE || packetContainerId != containerId) return;
        try {
            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer player = minecraft.player;
            AugmentTable table = AugmentTable.of(minecraft.screen);
            if (player == null || table == null || table.containerId() != containerId) {
                stop(Component.translatable("chat.easyautoreforger.stopped.closed"), false);
                return;
            }
            waitTicks = 0;
            if (phase == Phase.AWAIT_REROLL) {
                afterReroll(table, player);
            } else {
                evaluate(table, player);
            }
        } catch (RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.error("Auto-augment failed", exception);
            stop(Component.translatable("chat.easyautoreforger.stopped.error"), true);
        }
    }

    public void clientTick() {
        if (phase == Phase.IDLE) {
            if (statusTicks > 0) statusTicks--;
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        AugmentTable table = AugmentTable.of(minecraft.screen);
        if (minecraft.player == null || table == null || table.containerId() != containerId) {
            stop(Component.translatable("chat.easyautoreforger.stopped.closed"), false);
            return;
        }
        if (++waitTicks >= ACK_TIMEOUT_TICKS) {
            stop(Component.translatable("chat.easyautoreforger.stopped.timeout"), true);
        }
    }

    /** Exactly the rerolled affix must have been replaced by one new affix; everything else unchanged. */
    private void afterReroll(AugmentTable table, LocalPlayer player) {
        ItemStack item = table.item();
        if (item.isEmpty() || !table.carried().isEmpty()) {
            stop(Component.translatable("chat.easyautoreforger.augment.stopped.item_gone"), true);
            return;
        }
        Map<ResourceLocation, Float> now = AugmentTable.affixLevels(item);
        if (now.equals(before)) {
            stop(Component.translatable("chat.easyautoreforger.augment.stopped.refused"), true);
            return;
        }
        Set<ResourceLocation> added = new HashSet<>(now.keySet());
        added.removeAll(before.keySet());
        boolean othersUnchanged = before.entrySet().stream()
            .filter(entry -> !entry.getKey().equals(target))
            .allMatch(entry -> Objects.equals(now.get(entry.getKey()), entry.getValue()));
        if (now.containsKey(target) || added.size() != 1 || !othersUnchanged) {
            EasyAutoReforgerMod.LOGGER.warn("Unexpected augment result. Before: {} After: {}", before, now);
            stop(Component.translatable("chat.easyautoreforger.augment.stopped.unexpected"), true);
            return;
        }
        ResourceLocation from = target;
        target = added.iterator().next();
        rerolls++;
        if (listener != null) listener.onRerolled(from, target, now.get(target));
        evaluate(table, player);
    }

    private void evaluate(AugmentTable table, LocalPlayer player) {
        ItemStack item = table.item();
        Map<ResourceLocation, Float> levels = AugmentTable.affixLevels(item);
        Float level = target == null ? null : levels.get(target);
        if (level == null) {
            stop(Component.translatable("chat.easyautoreforger.augment.stopped.item_gone"), true);
            return;
        }
        AffixRequirement hit = satisfied(item, target, level);
        if (hit != null) {
            onMatch(level);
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
        AugmentTable.Shortfall shortfall = table.shortfall(player);
        if (!shortfall.affordable()) {
            stop(Component.translatable("chat.easyautoreforger.stopped.cannot_afford", shortfallText(shortfall)), false);
            return;
        }
        if (AugmentTable.alternatives(player, item, target).isEmpty()) {
            stop(Component.translatable("chat.easyautoreforger.augment.stopped.no_alternatives", Affixes.displayName(target)), true);
            return;
        }
        int button = AugmentTable.rerollButton(item, target);
        if (button < 0) {
            stop(Component.translatable("chat.easyautoreforger.augment.stopped.item_gone"), true);
            return;
        }

        before = levels;
        phase = Phase.AWAIT_REROLL;
        waitTicks = 0;
        boolean sent = ResyncClicks.sendButton(containerId, button) && ResyncClicks.requestResync(containerId, ItemStack.EMPTY);
        if (!sent) {
            stop(Component.translatable("chat.easyautoreforger.stopped.no_connection"), true);
            return;
        }
        if (stopRequest == null) setStatus(Component.translatable("gui.easyautoreforger.status.augmenting", rerolls + 1));
    }

    /** The wanted entry the affix satisfies at this roll, or null. Fixed-effect affixes ignore the roll. */
    @Nullable
    private AffixRequirement satisfied(ItemStack item, ResourceLocation affixId, float level) {
        for (AffixRequirement wanted : runWanted) {
            if (!wanted.affixId().equals(affixId)) continue;
            ReforgeContext context = ReforgeContext.ofItem(item);
            boolean fixed = context != null && Affixes.isLevelIndependent(affixId, context);
            if (fixed || level + 1.0E-4F >= wanted.minRoll() / 100F) return wanted;
        }
        return null;
    }

    private void onMatch(float level) {
        phase = Phase.IDLE;
        Component name = Affixes.displayName(target);
        message((rerolls == 1
            ? Component.translatable("chat.easyautoreforger.augment.found.one", name, Math.round(level * 100), rerolls)
            : Component.translatable("chat.easyautoreforger.augment.found", name, Math.round(level * 100), rerolls))
            .withStyle(ChatFormatting.GREEN));
        if (rerolls > 0) message(spentText().withStyle(ChatFormatting.GRAY));
        setStatus(Component.translatable("gui.easyautoreforger.status.augment_found", name, Math.round(level * 100)));
        playSound(true);
        if (listener != null) listener.onStopped(Component.translatable("gui.easyautoreforger.status.augment_found", name, Math.round(level * 100)), true);
    }

    private MutableComponent spentText() {
        if (creativeRun) {
            return Component.translatable(rerolls == 1 ? "chat.easyautoreforger.spent.creative.one"
                : "chat.easyautoreforger.spent.creative", rerolls);
        }
        LocalPlayer player = Minecraft.getInstance().player;
        int levels = player == null ? 0 : Math.max(0, startLevel - player.experienceLevel);
        return Component.translatable(rerolls == 1 ? "chat.easyautoreforger.augment.spent.one" : "chat.easyautoreforger.augment.spent",
            rerolls, rerolls * AugmentTable.rerollSigilCost(), levels);
    }

    private static Component shortfallText(AugmentTable.Shortfall shortfall) {
        MutableComponent text = Component.empty();
        if (shortfall.sigils() > 0) {
            text.append(Component.translatable("chat.easyautoreforger.missing.enhancement", shortfall.sigils()));
        }
        if (shortfall.levels() > 0) {
            if (shortfall.sigils() > 0) text.append(", ");
            text.append(Component.translatable("chat.easyautoreforger.missing.levels", shortfall.levels()));
        }
        return text;
    }
}
