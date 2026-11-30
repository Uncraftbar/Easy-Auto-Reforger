package com.uncraftbar.easyautoreforger.apoth;

import dev.shadowsoffire.apotheosis.affix.AffixType;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.LootRule;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Upper bounds of what one reforge can produce, read from the rarity's loot rules.
 *
 * <p>Reforging runs {@code LootRarity.getRules(category)}: each {@code affix} rule adds one affix
 * of a type, {@code socket} rules set a socket count, and chanced/select/combined rules wrap
 * others. Walking that tree tells us, for example, that Mythic gives at most one ability affix,
 * so a filter asking for two can never match. Unknown (addon) rule types make the summary
 * incomplete; callers then skip the count checks instead of guessing.</p>
 */
public record RarityRules(Map<AffixType, Integer> maxAffixesPerType, int maxSockets, boolean complete) {

    public static RarityRules of(ReforgeContext context) {
        LootRarity rarity = context.rarity();
        if (rarity == null) return new RarityRules(Map.of(), 0, false);
        Bounds bounds = new Bounds();
        try {
            List<LootRule> rules = rarity.getRules(context.category());
            for (LootRule rule : rules) bounds.addAll(walk(rule));
        } catch (RuntimeException exception) {
            bounds.complete = false;
        }
        // Reforging never removes sockets: the result keeps the input's count if that is higher.
        int sockets = Math.max(bounds.sockets, Affixes.sockets(context.input()));
        return new RarityRules(Map.copyOf(bounds.affixes), sockets, bounds.complete);
    }

    int maxAffixes(AffixType type) {
        return maxAffixesPerType.getOrDefault(type, 0);
    }

    /**
     * Most affixes of this type ({@code stat}, {@code basic_effect}, {@code ability}) one reforge can give,
     * or -1 when an addon rule makes that unknown.
     */
    public int maxAffixes(String type) {
        if (!complete) return -1;
        for (Map.Entry<AffixType, Integer> entry : maxAffixesPerType.entrySet()) {
            if (entry.getKey().getSerializedName().equals(type)) return entry.getValue();
        }
        return 0;
    }

    private static Bounds walk(LootRule rule) {
        Bounds bounds = new Bounds();
        if (rule instanceof LootRule.AffixLootRule affix) {
            bounds.affixes.merge(affix.type(), 1, Integer::sum);
        } else if (rule instanceof LootRule.SocketLootRule socket) {
            bounds.sockets = socket.max();
        } else if (rule instanceof LootRule.ChancedLootRule chanced) {
            if (chanced.chance() > 0) bounds.addAll(walk(chanced.rule()));
        } else if (rule instanceof LootRule.CombinedLootRule combined) {
            for (LootRule child : combined.rules()) bounds.addAll(walk(child));
        } else if (rule instanceof LootRule.SelectLootRule select) {
            // Exactly one branch runs, so take the larger bound of each branch separately.
            if (select.chance() > 0) bounds.maxWith(walk(select.ifTrue()));
            if (select.chance() < 1) bounds.maxWith(walk(select.ifFalse()));
        } else if (!(rule instanceof LootRule.ComponentLootRule) && !(rule instanceof LootRule.DurabilityLootRule)) {
            bounds.complete = false;
        }
        return bounds;
    }

    private static final class Bounds {
        final Map<AffixType, Integer> affixes = new EnumMap<>(AffixType.class);
        int sockets;
        boolean complete = true;

        void addAll(Bounds other) {
            other.affixes.forEach((type, count) -> affixes.merge(type, count, Integer::sum));
            sockets = Math.max(sockets, other.sockets);
            complete &= other.complete;
        }

        void maxWith(Bounds other) {
            other.affixes.forEach((type, count) -> affixes.merge(type, count, Math::max));
            sockets = Math.max(sockets, other.sockets);
            complete &= other.complete;
        }
    }
}
