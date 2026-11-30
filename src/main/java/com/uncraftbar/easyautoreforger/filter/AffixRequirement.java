package com.uncraftbar.easyautoreforger.filter;

import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * One affix the target item must have.
 *
 * @param minRoll minimum affix roll in percent of Apotheosis' standard maximum (0-100); ignored for fixed effects
 */
public record AffixRequirement(Identifier affixId, int minRoll) {
    public AffixRequirement {
        minRoll = Mth.clamp(minRoll, 0, 100);
    }

    public AffixRequirement withMinRoll(int newMinRoll) {
        return new AffixRequirement(affixId, newMinRoll);
    }
}
