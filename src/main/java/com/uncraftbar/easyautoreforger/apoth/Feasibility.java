package com.uncraftbar.easyautoreforger.apoth;

import com.uncraftbar.easyautoreforger.filter.AffixRequirement;
import com.uncraftbar.easyautoreforger.filter.TargetBuild;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Checks, before any material is spent, whether a target build can ever roll on the item and rarity
 * in the table. The builder screen only offers possible affixes, so this is the safety net for saved
 * builds after a datapack change or a different world tier.
 */
public final class Feasibility {
    private Feasibility() {}

    /** Why one build can never match. */
    public record Problem(TargetBuild build, Component message) {}

    /**
     * @param possible builds that can match
     * @param problems one entry per impossible build
     */
    public record Result(List<TargetBuild> possible, List<Problem> problems) {
        public boolean canEverMatch() {
            return !possible.isEmpty();
        }
    }

    public static Result check(List<TargetBuild> builds, ReforgeContext context) {
        List<TargetBuild> possible = new ArrayList<>();
        List<Problem> problems = new ArrayList<>();
        RarityRules rules = RarityRules.of(context);
        for (TargetBuild build : builds) {
            Component problem = problem(build, context, rules);
            if (problem == null) {
                possible.add(build);
            } else {
                problems.add(new Problem(build, problem));
            }
        }
        return new Result(possible, problems);
    }

    /** Why the build can never match on the context item and rarity, or null if it can. */
    @Nullable
    public static Component problem(TargetBuild build, ReforgeContext context) {
        return problem(build, context, RarityRules.of(context));
    }

    @Nullable
    private static Component problem(TargetBuild build, ReforgeContext context, RarityRules rules) {
        if (context.rarity() == null) return Component.translatable("chat.easyautoreforger.problem.no_rarity");

        Map<AffixType, Integer> perType = new EnumMap<>(AffixType.class);
        List<ResourceLocation> ids = new ArrayList<>();
        for (AffixRequirement requirement : build.affixes()) {
            ResourceLocation id = requirement.affixId();
            if (!Affixes.exists(id)) {
                return Component.translatable("chat.easyautoreforger.problem.unknown_affix", id.toString());
            }
            if (!Affixes.canRoll(id, context)) {
                return Component.translatable("chat.easyautoreforger.problem.cannot_roll",
                    Affixes.displayName(id), context.itemName(), context.rarityName());
            }
            AffixType type = Affixes.type(id);
            if (type != null) perType.merge(type, 1, Integer::sum);
            ids.add(id);
        }

        for (int first = 0; first < ids.size(); first++) {
            for (int second = first + 1; second < ids.size(); second++) {
                if (!Affixes.compatible(ids.get(first), ids.get(second))) {
                    return Component.translatable("chat.easyautoreforger.problem.exclusive",
                        Affixes.displayName(ids.get(first)), Affixes.displayName(ids.get(second)));
                }
            }
        }

        if (rules.complete()) {
            for (Map.Entry<AffixType, Integer> entry : perType.entrySet()) {
                int max = rules.maxAffixes(entry.getKey());
                if (entry.getValue() > max) {
                    return Component.translatable("chat.easyautoreforger.problem.too_many_of_type",
                        entry.getValue(), Affixes.typeName(entry.getKey()), context.rarityName(), max);
                }
            }
            if (build.minSockets() > rules.maxSockets()) {
                return Component.translatable("chat.easyautoreforger.problem.sockets",
                    build.minSockets(), context.rarityName(), rules.maxSockets());
            }
        }
        return null;
    }
}
