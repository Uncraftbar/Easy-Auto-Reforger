package com.uncraftbar.easyautoreforger.apoth;

import com.uncraftbar.easyautoreforger.filter.TargetBuild;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Turns the simulated reforge choices into odds for a set of filters. */
public final class OddsEstimator {
    private OddsEstimator() {}

    /**
     * @param samples simulated reforge choices
     * @param matches how many of them matched the filters
     */
    public record Estimate(int samples, int matches) {
        public double perChoice() {
            return samples == 0 ? 0 : matches / (double) samples;
        }

        /** Chance that at least one of {@code consideredChoices} independent choices matches. */
        public double perReroll(int consideredChoices) {
            return 1 - Math.pow(1 - perChoice(), Math.max(1, consideredChoices));
        }

        /**
         * Mean number of paid rerolls before a match. The choices already in the table are checked
         * first for free, so this is the number of failures before the first success: (1 - p) / p.
         */
        public double expectedPaidRerolls(int consideredChoices) {
            double chance = perReroll(consideredChoices);
            return chance <= 0 ? Double.POSITIVE_INFINITY : (1 - chance) / chance;
        }
    }

    /** Odds that one reforge choice matches any of the builds; null without builds or a simulation. */
    @Nullable
    public static Estimate estimate(ReforgeContext context, List<TargetBuild> builds) {
        List<TargetBuild> valid = builds.stream().filter(TargetBuild::isValid).toList();
        if (valid.isEmpty()) return null;
        ReforgeSimulation simulation = ReforgeSimulation.of(context);
        if (simulation == null) return null;
        return new Estimate(simulation.samples(), simulation.matchCount(stack -> TargetBuild.firstMatch(stack, valid) >= 0));
    }
}
