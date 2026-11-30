package com.uncraftbar.easyautoreforger.filter;

import com.uncraftbar.easyautoreforger.apoth.Affixes;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The item the player wants out of the reforging table: these affixes (each at a minimum roll) and at
 * least this many sockets, all on the same item. A build belongs to one item category and rarity
 * (e.g. Sword @ Mythic), because those decide which affixes can roll at all.
 */
public final class TargetBuild {
    public static final int MAX_SOCKETS = 16;

    private final ResourceLocation categoryId;
    private final ResourceLocation rarityId;
    private final List<AffixRequirement> affixes = new ArrayList<>();
    private int minSockets;

    public TargetBuild(ResourceLocation categoryId, ResourceLocation rarityId) {
        this.categoryId = categoryId;
        this.rarityId = rarityId;
    }

    public TargetBuild(TargetBuild other) {
        this(other.categoryId, other.rarityId);
        affixes.addAll(other.affixes);
        minSockets = other.minSockets;
    }

    public ResourceLocation categoryId() {
        return categoryId;
    }

    public ResourceLocation rarityId() {
        return rarityId;
    }

    public List<AffixRequirement> affixes() {
        return affixes;
    }

    public boolean has(ResourceLocation affixId) {
        return affixes.stream().anyMatch(requirement -> requirement.affixId().equals(affixId));
    }

    public void put(AffixRequirement requirement) {
        for (int index = 0; index < affixes.size(); index++) {
            if (affixes.get(index).affixId().equals(requirement.affixId())) {
                affixes.set(index, requirement);
                return;
            }
        }
        affixes.add(requirement);
    }

    public void remove(ResourceLocation affixId) {
        affixes.removeIf(requirement -> requirement.affixId().equals(affixId));
    }

    public int minSockets() {
        return minSockets;
    }

    public void setMinSockets(int minSockets) {
        this.minSockets = Math.max(0, Math.min(MAX_SOCKETS, minSockets));
    }

    public boolean isFor(ResourceLocation category, ResourceLocation rarity) {
        return categoryId.equals(category) && rarityId.equals(rarity);
    }

    /** An empty build would match every item, so it never counts. */
    public boolean isValid() {
        return !affixes.isEmpty() || minSockets > 0;
    }

    public boolean matches(ItemStack stack) {
        if (stack.isEmpty() || !isValid()) return false;
        for (AffixRequirement requirement : affixes) {
            Affixes.AffixRoll roll = Affixes.find(stack, requirement.affixId());
            if (roll == null) return false;
            // Fixed-effect affixes have no roll to compare.
            if (!roll.levelIndependent() && roll.level() + 1.0E-4F < requirement.minRoll() / 100F) return false;
        }
        return minSockets <= 0 || Affixes.sockets(stack) >= minSockets;
    }

    /** Index of the first build the stack satisfies, or -1. */
    public static int firstMatch(ItemStack stack, List<TargetBuild> builds) {
        for (int index = 0; index < builds.size(); index++) {
            if (builds.get(index).matches(stack)) return index;
        }
        return -1;
    }

    /** "Violent ≥ 80% · Cleaving · 2+ sockets". */
    public MutableComponent summary() {
        MutableComponent text = Component.empty();
        boolean first = true;
        for (AffixRequirement requirement : affixes) {
            if (!first) text.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
            first = false;
            text.append(Affixes.displayName(requirement.affixId()).copy().withStyle(ChatFormatting.AQUA));
            if (requirement.minRoll() > 0) {
                text.append(Component.literal(" ≥ " + requirement.minRoll() + "%").withStyle(ChatFormatting.GRAY));
            }
        }
        if (minSockets > 0) {
            if (!first) text.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
            first = false;
            text.append(Component.translatable("gui.easyautoreforger.sockets_at_least", minSockets).withStyle(ChatFormatting.GOLD));
        }
        if (first) text.append(Component.translatable("gui.easyautoreforger.build.empty").withStyle(ChatFormatting.GRAY));
        return text;
    }

    public boolean sameAs(TargetBuild other) {
        return categoryId.equals(other.categoryId) && rarityId.equals(other.rarityId)
            && affixes.equals(other.affixes) && minSockets == other.minSockets;
    }

    @Override
    public int hashCode() {
        return Objects.hash(categoryId, rarityId, affixes, minSockets);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TargetBuild build && sameAs(build);
    }
}
