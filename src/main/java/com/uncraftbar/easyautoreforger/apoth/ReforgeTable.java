package com.uncraftbar.easyautoreforger.apoth;

import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingMenu;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingScreen;
import dev.shadowsoffire.apotheosis.adventure.loot.LootCategory;
import dev.shadowsoffire.apotheosis.adventure.loot.LootRarity;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Read-only view of an open Apotheosis reforging table.
 *
 * <p>All knowledge about the reforging menu layout lives here so other Minecraft/Apotheosis
 * versions only need to adapt this package. Layout (Apotheosis 7.x, Forge 1.20.1, same as 8.x):
 * slot 0 = item to reforge, 1 = rarity material, 2 = Sigils of Rebirth, 3-5 = the three
 * reforge choices (exact previews, synced from the server), then the player inventory.</p>
 */
public final class ReforgeTable {
    public static final int INPUT_SLOT = 0;
    public static final int MATERIAL_SLOT = 1;
    public static final int SIGIL_SLOT = 2;
    public static final int FIRST_CHOICE_SLOT = 3;
    public static final int CHOICE_COUNT = 3;

    private final ReforgingScreen screen;
    private final ReforgingMenu menu;

    private ReforgeTable(ReforgingScreen screen) {
        this.screen = screen;
        this.menu = screen.getMenu();
    }

    @Nullable
    public static ReforgeTable of(@Nullable Screen screen) {
        return screen instanceof ReforgingScreen reforging ? new ReforgeTable(reforging) : null;
    }

    public static boolean isReforgingScreen(@Nullable Screen screen) {
        return screen instanceof ReforgingScreen;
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

    public int guiHeight() {
        return screen.getYSize();
    }

    public ItemStack input() {
        return menu.getSlot(INPUT_SLOT).getItem();
    }

    public ItemStack material() {
        return menu.getSlot(MATERIAL_SLOT).getItem();
    }

    public ItemStack choice(int index) {
        return menu.getSlot(FIRST_CHOICE_SLOT + index).getItem();
    }

    public Slot choiceSlot(int index) {
        return menu.getSlot(FIRST_CHOICE_SLOT + index);
    }

    public ItemStack carried() {
        return menu.getCarried();
    }

    public boolean hasAllChoices() {
        for (int index = 0; index < CHOICE_COUNT; index++) {
            if (choice(index).isEmpty()) return false;
        }
        return true;
    }

    /** Rarity that reforging will produce, from the material in slot 1. Null without a valid material. */
    @Nullable
    public LootRarity rarity() {
        return menu.getRarity();
    }

    public LootCategory category() {
        return LootCategory.forItem(input());
    }

    public int materialCount() {
        return menu.getMatCount();
    }

    public int sigilCount() {
        return menu.getSigilCount();
    }

    public Cost cost(int choice) {
        return new Cost(menu.getMatCost(choice), menu.getSigilCost(choice), menu.getLevelCost(choice));
    }

    /** What is missing to take the given choice, or {@link Shortfall#NONE} when it can be taken right now. */
    public Shortfall shortfall(int choice, Player player) {
        if (player.isCreative()) return Shortfall.NONE;
        Cost cost = cost(choice);
        return new Shortfall(
            Math.max(0, cost.materials() - materialCount()),
            Math.max(0, cost.sigils() - sigilCount()),
            Math.max(0, cost.levels() - player.experienceLevel));
    }

    /** Materials, Sigils of Rebirth and the experience-level requirement of one reforge choice. */
    public record Cost(int materials, int sigils, int levels) {}

    public record Shortfall(int materials, int sigils, int levels) {
        public static final Shortfall NONE = new Shortfall(0, 0, 0);

        public boolean affordable() {
            return materials <= 0 && sigils <= 0 && levels <= 0;
        }
    }
}
