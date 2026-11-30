package com.uncraftbar.easyautoreforger.apoth;

import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixType;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import dev.shadowsoffire.placebo.reload.DynamicHolder;

import java.util.EnumMap;
import java.util.Map;

/**
 * Upper bounds of what one reforge can produce, read from the rarity's loot rules.
 *
 * <p>Apotheosis 7 reforging runs every rule of {@code LootRarity.getRules()} in order: an affix rule
 * ({@code stat}, {@code ability}, ...) adds one affix of its type if its chance hits, a {@code socket}
 * rule adds one socket, and a {@code durability} rule sets the durability bonus. A rule falls back to
 * its {@code backup} rule only when no affix of its own type is left for the item. Walking the rules
 * tells us, for example, that Mythic gives at most three ability affixes, so a build asking for four can
 * never match. The per-type numbers are upper bounds; the simulation gives the real odds.</p>
 */
public record RarityRules(Map<AffixType, Integer> maxAffixesPerType, int maxSockets, boolean complete) {

    public static RarityRules of(ReforgeContext context) {
        LootRarity rarity = context.rarity();
        if (rarity == null) return new RarityRules(Map.of(), 0, false);
        Map<AffixType, Integer> available = new EnumMap<>(AffixType.class);
        Map<AffixType, Integer> bounds = new EnumMap<>(AffixType.class);
        int sockets = 0;
        boolean complete = true;
        try {
            for (AffixType type : AffixType.values()) available.put(type, availableAffixes(context, type));
            for (LootRarity.LootRule rule : rarity.getRules()) {
                if (rule.type() == AffixType.SOCKET) {
                    if (rule.chance() > 0) sockets++;
                } else if (rule.type() != AffixType.DURABILITY) {
                    addAffixRule(rule, available, bounds);
                }
            }
        } catch (RuntimeException exception) {
            complete = false;
        }
        Map<AffixType, Integer> max = new EnumMap<>(AffixType.class);
        bounds.forEach((type, count) -> max.put(type, Math.min(count, available.getOrDefault(type, 0))));
        // Reforging never removes sockets: the result keeps the input's count if that is higher.
        sockets = Math.max(sockets, Affixes.sockets(context.input()));
        return new RarityRules(Map.copyOf(max), sockets, complete);
    }

    /**
     * One affix rule adds at most one affix: of its own type while one is left, otherwise (and only then)
     * whatever its backup rule adds.
     */
    private static void addAffixRule(LootRarity.LootRule rule, Map<AffixType, Integer> available,
                                     Map<AffixType, Integer> bounds) {
        if (rule.chance() <= 0) return;
        AffixType type = rule.type();
        int chosenSoFar = bounds.getOrDefault(type, 0);
        int left = available.getOrDefault(type, 0);
        if (left > 0) bounds.merge(type, 1, Integer::sum);
        // The backup runs only if every affix of this type is already on the item (or none applies).
        if (chosenSoFar >= left && rule.backup() != null && rule.backup().type() != AffixType.SOCKET
                && rule.backup().type() != AffixType.DURABILITY) {
            addAffixRule(rule.backup(), available, bounds);
        }
    }

    /** How many affixes of this type can apply to the item at the rarity (Apotheosis picks among these). */
    private static int availableAffixes(ReforgeContext context, AffixType type) {
        int count = 0;
        for (DynamicHolder<Affix> holder : AffixHelper.byType(type)) {
            if (holder.isBound() && Affixes.canRoll(holder.get(), context)) count++;
        }
        return count;
    }

    int maxAffixes(AffixType type) {
        return maxAffixesPerType.getOrDefault(type, 0);
    }

    /**
     * Most affixes of this type ({@code stat}, {@code ability}, ...) one reforge can give, or -1 when that is
     * unknown.
     */
    public int maxAffixes(String type) {
        if (!complete) return -1;
        for (Map.Entry<AffixType, Integer> entry : maxAffixesPerType.entrySet()) {
            if (Affixes.typeKey(entry.getKey()).equals(type)) return entry.getValue();
        }
        return 0;
    }
}
