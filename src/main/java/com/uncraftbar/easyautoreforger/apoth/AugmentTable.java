package com.uncraftbar.easyautoreforger.apoth;

import dev.shadowsoffire.apotheosis.AdventureConfig;
import dev.shadowsoffire.apotheosis.affix.Affix;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.affix.AffixInstance;
import dev.shadowsoffire.apotheosis.affix.AffixRegistry;
import dev.shadowsoffire.apotheosis.affix.augmenting.AugmentingMenu;
import dev.shadowsoffire.apotheosis.affix.augmenting.AugmentingScreen;
import dev.shadowsoffire.apotheosis.loot.LootController;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import dev.shadowsoffire.placebo.dynreg.DynamicHolder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only view of an open Apotheosis augmenting table (Apotheosis 9.x).
 *
 * <p>Slot 0 holds the affixed item, slot 1 the Sigils of Enhancement. "Reroll" is a menu button:
 * id = {@code REROLL_BTN | index << 1}, where index points into the item's affixes sorted by affix id.
 * The server replaces that affix with a random alternative of the same type (weighted by world tier
 * and luck) at a random roll, so unlike reforging there is no preview, but the client can compute the
 * exact chance of every alternative.</p>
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
        return screen.getLeftPos();
    }

    public int guiTop() {
        return screen.getTopPos();
    }

    public int guiWidth() {
        return screen.getImageWidth();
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

    /** Costs are server config, synced to the client by Apotheosis ({@code AdventureConfig.ConfigPayload} on join and reload). */
    public static int rerollSigilCost() {
        return AdventureConfig.rerollSigilCost;
    }

    public static int rerollLevelCost() {
        return AdventureConfig.rerollLevelCost;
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

    /** Affix id to roll level, in the order the menu's button ids use (sorted by id). */
    public static Map<Identifier, Float> affixLevels(ItemStack stack) {
        Map<Identifier, Float> levels = new LinkedHashMap<>();
        for (AffixInstance instance : AugmentingMenu.computeItemAffixes(stack)) {
            levels.put(instance.affix().getId(), instance.level());
        }
        return levels;
    }

    /** Button id that rerolls the given affix, or -1 if the item does not have it. */
    public static int rerollButton(ItemStack stack, Identifier affixId) {
        int index = new ArrayList<>(affixLevels(stack).keySet()).indexOf(affixId);
        return index < 0 ? -1 : AugmentingMenu.REROLL_BTN | index << 1;
    }

    /**
     * What rerolling {@code affixId} can turn into, with the exact chance of each: the same alternatives
     * and weights the server uses ({@code LootController.getAlternativeAffixes}, world tier and luck).
     */
    public static Map<Identifier, Double> alternatives(Player player, ItemStack stack, Identifier affixId) {
        Map<Identifier, Double> chances = new LinkedHashMap<>();
        DynamicHolder<LootRarity> rarity = AffixHelper.getRarity(stack);
        DynamicHolder<Affix> holder = AffixRegistry.INSTANCE.holder(affixId);
        if (!rarity.isBound() || !holder.isBound()) return chances;

        List<DynamicHolder<Affix>> alternatives = LootController.getAlternativeAffixes(player, stack, rarity.get(), holder).toList();
        WorldTier tier = WorldTier.getTier(player);
        float luck = player.getLuck();
        double total = 0;
        for (DynamicHolder<Affix> alternative : alternatives) total += alternative.get().weights().getWeight(tier, luck);
        for (DynamicHolder<Affix> alternative : alternatives) {
            double weight = alternative.get().weights().getWeight(tier, luck);
            // The server falls back to a uniform pick when every weight is zero.
            chances.put(alternative.getId(), total > 0 ? weight / total : 1.0 / alternatives.size());
        }
        return chances;
    }
}
