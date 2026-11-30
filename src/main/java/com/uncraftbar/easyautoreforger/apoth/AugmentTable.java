package com.uncraftbar.easyautoreforger.apoth;

import dev.shadowsoffire.apotheosis.adventure.affix.Affix;
import dev.shadowsoffire.apotheosis.adventure.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingMenu;
import dev.shadowsoffire.apotheosis.adventure.affix.augmenting.AugmentingScreen;
import dev.shadowsoffire.apotheosis.adventure.loot.LootController;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only view of an open Apotheosis augmenting table (Apotheosis 7.x).
 *
 * <p>Slot 0 holds the affixed item, slot 1 the Sigils of Enhancement. "Reroll" is a menu button:
 * id = {@code REROLL | index << 1}, where index points into the item's affixes sorted by affix id
 * (the durability affix excluded). The server replaces that affix with a random other affix of the same
 * type that can apply to the item and is not on it yet (all equally likely) at a random roll, so unlike
 * reforging there is no preview, but the client can compute the exact chance of every alternative.
 * A reroll costs one Sigil of Enhancement and no experience.</p>
 */
public final class AugmentTable {
    public static final int ITEM_SLOT = 0;
    public static final int SIGIL_SLOT = 1;

    private final AugmentingScreen screen;
    private final AugmentingMenu menu;

    private AugmentTable(AugmentingScreen screen) {
        this.screen = screen;
        this.menu = screen.getMenu();
    }

    @Nullable
    public static AugmentTable of(@Nullable Screen screen) {
        return screen instanceof AugmentingScreen augmenting ? new AugmentTable(augmenting) : null;
    }

    public static boolean isAugmentingScreen(@Nullable Screen screen) {
        return screen instanceof AugmentingScreen;
    }

    public Screen screen() {
        return screen;
    }

    public AbstractContainerMenu menu() {
        return menu;
    }

    public int containerId() {
        return menu.containerId;
    }

    public int guiLeft() {
        return screen.getGuiLeft();
    }

    public int guiTop() {
        return screen.getGuiTop();
    }

    public int guiWidth() {
        return screen.getXSize();
    }

    public ItemStack item() {
        return menu.getSlot(ITEM_SLOT).getItem();
    }

    public int sigilCount() {
        return menu.getSlot(SIGIL_SLOT).getItem().getCount();
    }

    public ItemStack carried() {
        return menu.getCarried();
    }

    /** Fixed in Apotheosis 7 ({@code AugmentingMenu.REROLL_COST}). */
    public static int rerollSigilCost() {
        return AugmentingMenu.REROLL_COST;
    }

    /** Apotheosis 7 rerolls cost no experience. */
    public static int rerollLevelCost() {
        return 0;
    }

    /** Sigils and levels still missing for one reroll (both 0 when it can be done now). */
    public record Shortfall(int sigils, int levels) {
        public boolean affordable() {
            return sigils <= 0 && levels <= 0;
        }
    }

    public Shortfall shortfall(Player player) {
        if (player.isCreative()) return new Shortfall(0, 0);
        return new Shortfall(Math.max(0, rerollSigilCost() - sigilCount()), Math.max(0, rerollLevelCost() - player.experienceLevel));
    }

    /** Affix id to roll level, in the order the menu's button ids use (sorted by id, durability excluded). */
    public static Map<ResourceLocation, Float> affixLevels(ItemStack stack) {
        Map<ResourceLocation, Float> levels = new LinkedHashMap<>();
        for (AffixInstance instance : AugmentingMenu.computeItemAffixes(stack)) {
            levels.put(instance.affix().getId(), instance.level());
        }
        return levels;
    }

    /** Button id that rerolls the given affix, or -1 if the item does not have it. */
    public static int rerollButton(ItemStack stack, ResourceLocation affixId) {
        int index = new ArrayList<>(affixLevels(stack).keySet()).indexOf(affixId);
        return index < 0 ? -1 : AugmentingMenu.REROLL | index << 1;
    }

    /**
     * What rerolling {@code affixId} can turn into, with the exact chance of each: the same alternatives the
     * server uses ({@code AugmentingMenu.computeAlternatives}), picked with equal chance.
     *
     * @param player unused on Apotheosis 7 (no world tiers or luck); kept so callers match other versions
     */
    public static Map<ResourceLocation, Double> alternatives(Player player, ItemStack stack, ResourceLocation affixId) {
        Map<ResourceLocation, Double> chances = new LinkedHashMap<>();
        List<AffixInstance> affixes = AugmentingMenu.computeItemAffixes(stack);
        AffixInstance selected = affixes.stream().filter(instance -> instance.affix().getId().equals(affixId))
            .findFirst().orElse(null);
        if (selected == null || !selected.isValid()) return chances;

        Set<DynamicHolder<? extends Affix>> current = new HashSet<>();
        for (AffixInstance instance : affixes) current.add(instance.affix());
        List<DynamicHolder<? extends Affix>> alternatives = LootController.getAvailableAffixes(stack, selected.rarity().get(),
            current, selected.affix().get().getType());
        for (DynamicHolder<? extends Affix> alternative : alternatives) {
            chances.put(alternative.getId(), 1.0 / alternatives.size());
        }
        return chances;
    }
}
