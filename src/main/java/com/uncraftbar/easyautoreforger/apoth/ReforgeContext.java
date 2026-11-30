package com.uncraftbar.easyautoreforger.apoth;

import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.loot.LootCategory;
import dev.shadowsoffire.apotheosis.loot.LootRarity;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.placebo.dynreg.DynamicHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Snapshot of what is in the reforging table: the item being reforged and the rarity the
 * material produces. Lets the filter screens offer only affixes that can actually roll.
 *
 * @param input             copy of the item in the reforging slot
 * @param rarity            rarity produced by the material in the table, or null without a valid material
 * @param rerollCost        cost of the cheapest choice, which is what every reroll pays
 * @param affordableChoices how many of the three choices the player could take right now
 * @param materialName      name of the rarity material in the table
 */
public record ReforgeContext(ItemStack input, @Nullable LootRarity rarity, LootCategory category,
                             ReforgeTable.Cost rerollCost, int affordableChoices, Component materialName) {

    /** Captures the table behind {@code screen}, or returns null if it is not a reforging table with an item. */
    @Nullable
    public static ReforgeContext capture(@Nullable Screen screen) {
        ReforgeTable table = ReforgeTable.of(screen);
        if (table == null || table.input().isEmpty()) return null;
        Player player = Minecraft.getInstance().player;
        int affordable = 0;
        for (int choice = 0; choice < ReforgeTable.CHOICE_COUNT; choice++) {
            if (player != null && table.shortfall(choice, player).affordable()) affordable++;
        }
        return new ReforgeContext(table.input().copy(), table.rarity(), table.category(), table.cost(0), affordable,
            table.material().getHoverName());
    }

    /**
     * Context for an item that already has affixes (the augmenting table): its own rarity instead of a
     * material's, and no reforge cost.
     */
    @Nullable
    public static ReforgeContext ofItem(ItemStack item) {
        if (item.isEmpty()) return null;
        DynamicHolder<LootRarity> rarity = AffixHelper.getRarity(item);
        return new ReforgeContext(item.copy(), rarity.isBound() ? rarity.get() : null, LootCategory.forItem(item),
            new ReforgeTable.Cost(0, 0, 0), 0, Component.empty());
    }

    public boolean hasRarity() {
        return rarity != null;
    }

    /** Builds are saved per loot category (sword, bow, chestplate...) and rarity. */
    public Identifier categoryId() {
        return category.getKey();
    }

    @Nullable
    public Identifier rarityId() {
        return rarity == null ? null : RarityRegistry.INSTANCE.getKey(rarity);
    }

    /** "Sword @ Mythic" for a saved build, also when no table is open. */
    public static Component describe(Identifier categoryId, Identifier rarityId) {
        LootCategory category = Apoth.BuiltInRegs.LOOT_CATEGORY.getValue(categoryId);
        Component categoryName = category == null ? Component.literal(categoryId.getPath())
            : Component.translatable(category.getDescId());
        LootRarity rarity = RarityRegistry.INSTANCE.getValue(rarityId);
        Component rarityName = rarity == null ? Component.literal(rarityId.getPath()) : rarity.toComponent();
        return Component.translatable("gui.easyautoreforger.context", categoryName, rarityName);
    }

    /** Base item name without the generated affix name ("Diamond Sword", not "Violent Diamond Sword of Slaying"). */
    public Component itemName() {
        return Component.translatable(input.getItem().getDescriptionId());
    }

    public Component rarityName() {
        return rarity == null ? Component.literal("?") : rarity.toComponent();
    }

    /** "Diamond Sword @ Mythic", used in screen subtitles. */
    public Component describe() {
        return Component.translatable("gui.easyautoreforger.context", itemName(), rarityName());
    }
}
