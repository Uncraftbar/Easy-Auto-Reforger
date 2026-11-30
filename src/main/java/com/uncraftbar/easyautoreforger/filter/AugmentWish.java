package com.uncraftbar.easyautoreforger.filter;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Augmenting: the affixes the player would accept when rerolling one affix of a given type, each at a
 * minimum roll. Saved per item category, rarity and affix type, because a reroll always lands on an
 * affix of the same type.
 */
public final class AugmentWish {
    private final ResourceLocation categoryId;
    private final ResourceLocation rarityId;
    private final String type;
    private final List<AffixRequirement> wanted = new ArrayList<>();

    public AugmentWish(ResourceLocation categoryId, ResourceLocation rarityId, String type) {
        this.categoryId = categoryId;
        this.rarityId = rarityId;
        this.type = type;
    }

    public AugmentWish(AugmentWish other) {
        this(other.categoryId, other.rarityId, other.type);
        wanted.addAll(other.wanted);
    }

    public ResourceLocation categoryId() {
        return categoryId;
    }

    public ResourceLocation rarityId() {
        return rarityId;
    }

    public String type() {
        return type;
    }

    public List<AffixRequirement> wanted() {
        return wanted;
    }

    public boolean isFor(ResourceLocation category, ResourceLocation rarity, String affixType) {
        return categoryId.equals(category) && rarityId.equals(rarity) && type.equals(affixType);
    }

    public boolean has(ResourceLocation affixId) {
        return wanted.stream().anyMatch(requirement -> requirement.affixId().equals(affixId));
    }

    @Nullable
    public AffixRequirement get(ResourceLocation affixId) {
        return wanted.stream().filter(requirement -> requirement.affixId().equals(affixId)).findFirst().orElse(null);
    }

    public void put(AffixRequirement requirement) {
        for (int index = 0; index < wanted.size(); index++) {
            if (wanted.get(index).affixId().equals(requirement.affixId())) {
                wanted.set(index, requirement);
                return;
            }
        }
        wanted.add(requirement);
    }

    public void remove(ResourceLocation affixId) {
        wanted.removeIf(requirement -> requirement.affixId().equals(affixId));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AugmentWish wish && categoryId.equals(wish.categoryId) && rarityId.equals(wish.rarityId)
            && type.equals(wish.type) && wanted.equals(wish.wanted);
    }

    @Override
    public int hashCode() {
        return Objects.hash(categoryId, rarityId, type, wanted);
    }
}
