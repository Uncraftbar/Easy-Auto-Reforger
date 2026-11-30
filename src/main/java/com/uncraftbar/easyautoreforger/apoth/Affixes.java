package com.uncraftbar.easyautoreforger.apoth;

import com.uncraftbar.easyautoreforger.EasyAutoReforgerMod;
import dev.shadowsoffire.apotheosis.Apotheosis;
import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixRegistry;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixType;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import dev.shadowsoffire.apotheosis.adventure.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everything the mod needs to know about Apotheosis affixes, behind plain Minecraft types.
 *
 * <p>Apotheosis 7 (Minecraft 1.20.1) stores affixes in the item's {@code affix_data} NBT and reads them
 * through {@link AffixHelper#getAffixes}. Its affix types are {@code stat} and {@code ability} (all mob
 * effect affixes are abilities); {@code durable} is a separate durability affix that no build asks for.
 * Affixes are picked uniformly (no weights, world tiers or exclusive sets), so every affix that can apply
 * to the item and rarity can roll.</p>
 */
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
     * @param type      affix type key: {@code stat}, {@code ability} (or {@code potion} / {@code ancient} from datapacks)
     * @param effect    what it does at a 50% roll, with Apotheosis' [min - max] range, or null
     * @param neverWith affixes it can never roll together with (always empty: Apotheosis 7 has no exclusive sets)
     */
    public record LibraryEntry(ResourceLocation id, Component name, Component suffix, String type, Component typeName,
                               boolean possible, @Nullable Component effect, boolean levelIndependent,
                               List<Component> neverWith, String searchText) {}

    /** Affix types a reforge can roll, in the order the builder shows them. */
    public static final List<String> TYPE_ORDER = List.of("stat", "potion", "ability", "ancient");

    /** Whether the roll changes an affix's effect, per affix, rarity and item category (see {@link #levelIndependent}). */
    private static final Map<String, Boolean> LEVEL_INDEPENDENT = new HashMap<>();

    /** Every loaded affix a reforge can roll, with values for the context item and rarity where it can roll. */
    public static List<LibraryEntry> library(@Nullable ReforgeContext context) {
        List<LibraryEntry> entries = new ArrayList<>();
        if (!moduleEnabled()) return entries;
        for (Affix affix : AffixRegistry.INSTANCE.getValues()) {
            ResourceLocation id = AffixRegistry.INSTANCE.getKey(affix);
            if (id == null) continue;
            String type = typeKey(affix.getType());
            if (!TYPE_ORDER.contains(type)) continue; // the durability marker affix and sockets
            boolean possible = context != null && canRoll(affix, context);
            Component effect = possible ? preview(id, 0.5F, context) : null;
            boolean fixed = possible && isLevelIndependent(id, context);
            Component name = affix.getName(true);
            Component suffix = affix.getName(false);
            String search = (name.getString() + " " + suffix.getString() + " "
                + id.getPath().replace('/', ' ').replace('_', ' ') + " " + id + " "
                + (effect == null ? "" : effect.getString())).toLowerCase(Locale.ROOT);
            entries.add(new LibraryEntry(id, name, suffix, type, typeName(affix.getType()), possible, effect,
                fixed, List.of(), search));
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
        ItemStack stack = context.input().copy();
        AffixHelper.setRarity(stack, context.rarity());
        return levelIndependent(affix, stack, context.rarity());
    }

    /** The Apotheosis Adventure module can be switched off in its config; then there are no affixes or tables. */
    public static boolean moduleEnabled() {
        return Apotheosis.enableAdventure;
    }

    /** Affixes are datapack content synced on join; empty in the main menu. */
    public static boolean loaded() {
        return moduleEnabled() && !AffixRegistry.INSTANCE.getValues().isEmpty();
    }

    /** Forget cached affix facts when the player leaves a world (another server may have other datapacks). */
    public static void clearCache() {
        LEVEL_INDEPENDENT.clear();
    }

    @Nullable
    static Affix get(@Nullable ResourceLocation id) {
        return id == null || !moduleEnabled() ? null : AffixRegistry.INSTANCE.getValue(id);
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
        return affix == null ? Component.empty() : typeName(affix.getType());
    }

    static Component typeName(AffixType type) {
        return typeName(typeKey(type));
    }

    /** {@code stat}, {@code ability}, ... for Apotheosis 7's affix type enum. */
    static String typeKey(AffixType type) {
        return type.name().toLowerCase(Locale.ROOT);
    }

    /** True if Apotheosis could put this affix on the context item at the context rarity. */
    public static boolean canRoll(ResourceLocation id, ReforgeContext context) {
        Affix affix = get(id);
        return affix != null && canRoll(affix, context);
    }

    static boolean canRoll(Affix affix, ReforgeContext context) {
        if (context.rarity() == null || context.category().isNone()) return false;
        if (!TYPE_ORDER.contains(typeKey(affix.getType()))) return false;
        try {
            // Apotheosis 7 picks uniformly among the affixes that apply (LootController.getAvailableAffixes).
            return affix.canApplyTo(context.input(), context.category(), context.rarity());
        } catch (RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.debug("Could not check affix {}", affix, exception);
            return false;
        }
    }

    /** {@code stat}, {@code ability}, ...; null for unknown affixes. */
    @Nullable
    public static String typeKey(ResourceLocation id) {
        AffixType type = type(id);
        return type == null ? null : typeKey(type);
    }

    @Nullable
    static AffixType type(ResourceLocation id) {
        Affix affix = get(id);
        return affix == null ? null : affix.getType();
    }

    /**
     * False if the two affixes can never roll together. Apotheosis 7 has no exclusive affix sets: only the
     * same affix twice is impossible, which builds never ask for.
     */
    public static boolean compatible(ResourceLocation first, ResourceLocation second) {
        return true;
    }

    /** The affix with this id on the stack, or null if it is not there. */
    @Nullable
    public static AffixRoll find(ItemStack stack, ResourceLocation id) {
        for (Map.Entry<DynamicHolder<? extends Affix>, AffixInstance> entry : AffixHelper.getAffixes(stack).entrySet()) {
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
        for (Map.Entry<DynamicHolder<? extends Affix>, AffixInstance> entry : AffixHelper.getAffixes(stack).entrySet()) {
            AffixInstance instance = entry.getValue();
            if (!instance.isValid()) continue;
            rolls.add(new AffixRoll(entry.getKey().getId(), instance.level(), levelIndependent(instance)));
        }
        rolls.sort(Comparator.comparingDouble(AffixRoll::level).reversed());
        return rolls;
    }

    private static boolean levelIndependent(AffixInstance instance) {
        return levelIndependent(instance.affix().get(), instance.stack(), instance.rarity().get());
    }

    /**
     * Fixed-effect affixes have no roll to compare. Apotheosis 7 has no flag for that, so compare what the
     * Augmenting Table shows at the lowest and the highest roll; cached per affix, rarity and item category.
     */
    private static boolean levelIndependent(Affix affix, ItemStack stack, LootRarity rarity) {
        String key = affix.getId() + "|" + RarityRegistry.INSTANCE.getKey(rarity) + "|"
            + LootCategory.forItem(stack).getName();
        Boolean cached = LEVEL_INDEPENDENT.get(key);
        if (cached != null) return cached;
        boolean fixed;
        try {
            fixed = affix.getAugmentingText(stack, rarity, 0F).getString()
                .equals(affix.getAugmentingText(stack, rarity, 1F).getString());
        } catch (RuntimeException exception) {
            fixed = false;
        }
        LEVEL_INDEPENDENT.put(key, fixed);
        return fixed;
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
            return affix.getAugmentingText(stack, context.rarity(), level);
        } catch (RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.debug("Could not preview affix {}", id, exception);
            return null;
        }
    }
}
