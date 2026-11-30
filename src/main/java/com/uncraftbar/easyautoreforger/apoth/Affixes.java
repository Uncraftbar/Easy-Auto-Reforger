package com.uncraftbar.easyautoreforger.apoth;

import com.uncraftbar.easyautoreforger.EasyAutoReforgerMod;
import dev.shadowsoffire.apotheosis.affix.Affix;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.affix.AffixRegistry;
import dev.shadowsoffire.apotheosis.affix.AffixType;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.common.util.AttributeTooltipContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Everything the mod needs to know about Apotheosis affixes, behind plain Minecraft types. */
public final class Affixes {
    private Affixes() {}

    /** An affix found on an item. {@code level} is Apotheosis' affix level: 0..1 for reforged items. */
    public record AffixRoll(ResourceLocation id, float level, boolean levelIndependent) {
        public int percent() {
            return Math.round(level * 100F);
        }
    }

    /**
     * One affix as the library shows it. Values ({@code effect}, {@code levelIndependent}) need an item
     * and rarity, so they are only filled for affixes that can roll on the item in the table.
     *
     * @param type      Apotheosis affix type: {@code stat}, {@code basic_effect} or {@code ability}
     * @param effect    what it does at a 50% roll, with Apotheosis' [min - max] range, or null
     * @param neverWith affixes it can never roll together with
     */
    public record LibraryEntry(ResourceLocation id, Component name, Component suffix, String type, Component typeName,
                               boolean possible, @Nullable Component effect, boolean levelIndependent,
                               List<Component> neverWith, String searchText) {}

    public static final List<String> TYPE_ORDER = List.of("stat", "basic_effect", "ability");

    /** Every loaded affix, with values for the context item and rarity where it can roll. */
    public static List<LibraryEntry> library(@Nullable ReforgeContext context) {
        Player player = Minecraft.getInstance().player;
        List<LibraryEntry> entries = new ArrayList<>();
        for (Affix affix : AffixRegistry.INSTANCE.getValues()) {
            ResourceLocation id = AffixRegistry.INSTANCE.getKey(affix);
            if (id == null) continue;
            boolean possible = context != null && canRoll(affix, context, player);
            Component effect = possible ? preview(id, 0.5F, context) : null;
            boolean fixed = possible && isLevelIndependent(id, context);
            List<Component> neverWith = new ArrayList<>();
            for (DynamicHolder<Affix> other : affix.definition().exclusiveSet()) {
                if (other.isBound()) neverWith.add(other.get().getName(true));
            }
            Component name = affix.getName(true);
            Component suffix = affix.getName(false);
            String search = (name.getString() + " " + suffix.getString() + " "
                + id.getPath().replace('/', ' ').replace('_', ' ') + " " + id + " "
                + (effect == null ? "" : effect.getString())).toLowerCase(Locale.ROOT);
            String type = affix.definition().type().getSerializedName();
            entries.add(new LibraryEntry(id, name, suffix, type, typeName(affix.definition().type()), possible, effect,
                fixed, List.copyOf(neverWith), search));
        }
        entries.sort(Comparator.comparing((LibraryEntry entry) -> TYPE_ORDER.indexOf(entry.type()))
            .thenComparing(entry -> !entry.possible())
            .thenComparing(entry -> entry.name().getString().toLowerCase(Locale.ROOT)));
        return entries;
    }

    public static Component typeName(String type) {
        return Component.translatable("gui.easyautoreforger.affix_type." + type);
    }

    /** True if the roll does not change what the affix does (fixed effects), for the context item and rarity. */
    public static boolean isLevelIndependent(ResourceLocation id, ReforgeContext context) {
        Affix affix = get(id);
        if (affix == null || context.rarity() == null) return false;
        try {
            ItemStack stack = context.input().copy();
            AffixHelper.setRarity(stack, context.rarity());
            return levelIndependent(new AffixInstance(AffixRegistry.INSTANCE.holder(affix), 0.5F,
                RarityRegistry.INSTANCE.holder(context.rarity()), stack));
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** Affixes are datapack content synced on join; empty in the main menu. */
    public static boolean loaded() {
        return !AffixRegistry.INSTANCE.getValues().isEmpty();
    }

    @Nullable
    static Affix get(@Nullable ResourceLocation id) {
        return id == null ? null : AffixRegistry.INSTANCE.getValue(id);
    }

    public static boolean exists(ResourceLocation id) {
        return get(id) != null;
    }

    /** Prefix name of an affix ("Violent"), or its id path if the affix is unknown or not loaded yet. */
    public static Component displayName(ResourceLocation id) {
        Affix affix = get(id);
        return affix == null ? Component.literal(id.getPath()) : affix.getName(true);
    }

    public static Component typeName(ResourceLocation id) {
        Affix affix = get(id);
        return affix == null ? Component.empty() : typeName(affix.definition().type());
    }

    static Component typeName(AffixType type) {
        return Component.translatable("gui.easyautoreforger.affix_type." + type.getSerializedName());
    }

    /** True if Apotheosis could put this affix on the context item at the context rarity for this player. */
    public static boolean canRoll(ResourceLocation id, ReforgeContext context) {
        Affix affix = get(id);
        return affix != null && canRoll(affix, context, Minecraft.getInstance().player);
    }

    static boolean canRoll(Affix affix, ReforgeContext context, @Nullable Player player) {
        if (context.rarity() == null || context.category().isNone()) return false;
        try {
            if (!affix.canApplyTo(context.input(), context.category(), context.rarity())) return false;
            // Affixes with zero weight at the player's world tier are never picked.
            if (player != null && affix.weights().getWeight(WorldTier.getTier(player), player.getLuck()) <= 0) return false;
            return true;
        } catch (RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.debug("Could not check affix {}", affix, exception);
            return false;
        }
    }

    /** {@code stat}, {@code basic_effect} or {@code ability}; null for unknown affixes. */
    @Nullable
    public static String typeKey(ResourceLocation id) {
        AffixType type = type(id);
        return type == null ? null : type.getSerializedName();
    }

    @Nullable
    static AffixType type(ResourceLocation id) {
        Affix affix = get(id);
        return affix == null ? null : affix.definition().type();
    }

    /** False if Apotheosis declares the two affixes mutually exclusive (they can never roll together). */
    public static boolean compatible(ResourceLocation first, ResourceLocation second) {
        Affix a = get(first);
        Affix b = get(second);
        if (a == null || b == null || a == b) return true;
        return a.isCompatibleWith(b);
    }

    /** The affix with this id on the stack, or null if it is not there. */
    @Nullable
    public static AffixRoll find(ItemStack stack, ResourceLocation id) {
        for (Map.Entry<DynamicHolder<Affix>, AffixInstance> entry : AffixHelper.getAffixes(stack).entrySet()) {
            if (!id.equals(entry.getKey().getId())) continue;
            AffixInstance instance = entry.getValue();
            if (!instance.isValid()) return null;
            return new AffixRoll(id, instance.level(), levelIndependent(instance));
        }
        return null;
    }

    /** All affixes on the stack, strongest roll first. */
    public static List<AffixRoll> rolls(ItemStack stack) {
        List<AffixRoll> rolls = new ArrayList<>();
        for (Map.Entry<DynamicHolder<Affix>, AffixInstance> entry : AffixHelper.getAffixes(stack).entrySet()) {
            AffixInstance instance = entry.getValue();
            if (!instance.isValid()) continue;
            rolls.add(new AffixRoll(entry.getKey().getId(), instance.level(), levelIndependent(instance)));
        }
        rolls.sort(Comparator.comparingDouble(AffixRoll::level).reversed());
        return rolls;
    }

    /** Fixed-effect affixes have no roll to compare. ({@code isLevelIndependent} exists since Apotheosis 8.4.0.) */
    private static boolean levelIndependent(AffixInstance instance) {
        try {
            return instance.isLevelIndependent();
        } catch (RuntimeException | LinkageError exception) {
            return false;
        }
    }

    public static int sockets(ItemStack stack) {
        return SocketHelper.getSockets(stack);
    }

    /** "Violent 83%, Murderous 41%, 2 sockets": a one-line summary for chat messages. */
    public static MutableComponent summary(ItemStack stack) {
        MutableComponent line = Component.empty();
        boolean first = true;
        for (AffixRoll roll : rolls(stack)) {
            if (!first) line.append(Component.literal(", ").withStyle(ChatFormatting.DARK_GRAY));
            first = false;
            line.append(displayName(roll.id()).copy().withStyle(ChatFormatting.AQUA));
            if (!roll.levelIndependent()) {
                line.append(Component.literal(" " + roll.percent() + "%").withStyle(ChatFormatting.GRAY));
            }
        }
        int sockets = sockets(stack);
        if (sockets > 0) {
            if (!first) line.append(Component.literal(", ").withStyle(ChatFormatting.DARK_GRAY));
            line.append(Component.translatable("gui.easyautoreforger.sockets", sockets).withStyle(ChatFormatting.GRAY));
        }
        return line;
    }

    /**
     * What the affix does at the given roll on the context item, as Apotheosis shows it in the
     * Augmenting Table (value plus [min - max] bounds). Null if it cannot be shown.
     */
    @Nullable
    public static Component preview(ResourceLocation id, float level, ReforgeContext context) {
        Affix affix = get(id);
        Minecraft minecraft = Minecraft.getInstance();
        if (affix == null || context.rarity() == null || minecraft.level == null) return null;
        try {
            ItemStack stack = context.input().copy();
            AffixHelper.setRarity(stack, context.rarity());
            AffixInstance instance = new AffixInstance(AffixRegistry.INSTANCE.holder(affix), level,
                RarityRegistry.INSTANCE.holder(context.rarity()), stack);
            AttributeTooltipContext tooltipContext = AttributeTooltipContext.of(minecraft.player,
                Item.TooltipContext.of(minecraft.level), TooltipFlag.Default.NORMAL);
            return instance.getAugmentingText(tooltipContext);
        } catch (RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.debug("Could not preview affix {}", id, exception);
            return null;
        }
    }
}
