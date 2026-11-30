package com.uncraftbar.easyautoreforger.apoth;

import com.uncraftbar.easyautoreforger.EasyAutoReforgerMod;
import dev.shadowsoffire.apotheosis.affix.Affix;
import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.loot.LootController;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.tiers.GenContext;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * A few thousand simulated reforge choices for one item + rarity, made with Apotheosis' own generator
 * ({@code LootController.createLootItem}, the call the reforging table makes). Affixes, rarities and the
 * player's world tier are synced to the client, so the weights match the server's.
 *
 * <p>Every odds number in the mod is read from these samples: how often each affix appears, and how
 * often any filter combination matches. Results are cached per item, rarity, world tier and luck.</p>
 */
public final class ReforgeSimulation {
    public static final int SAMPLES = 2000;
    private static final int CACHE_SIZE = 4;
    private static final Map<String, ReforgeSimulation> CACHE = new LinkedHashMap<>(8, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ReforgeSimulation> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private final List<ItemStack> samples;
    private final Object2IntMap<ResourceLocation> affixCounts;

    private ReforgeSimulation(List<ItemStack> samples, Object2IntMap<ResourceLocation> affixCounts) {
        this.samples = samples;
        this.affixCounts = affixCounts;
    }

    /** Cached simulation for the context, or null without a rarity, player or when generation fails. */
    @Nullable
    public static ReforgeSimulation of(ReforgeContext context) {
        Player player = Minecraft.getInstance().player;
        if (player == null || context.rarity() == null) return null;
        String key = BuiltInRegistries.ITEM.getKey(context.input().getItem()) + "|"
            + RarityRegistry.INSTANCE.getKey(context.rarity()) + "|" + WorldTier.getTier(player) + "|"
            + Math.round(player.getLuck() * 10) + "|" + Affixes.sockets(context.input());
        ReforgeSimulation cached = CACHE.get(key);
        if (cached != null) return cached;

        ReforgeSimulation simulation = run(context, player);
        if (simulation != null) CACHE.put(key, simulation);
        return simulation;
    }

    /** Affixes are datapack content: forget everything when the player joins another world or server. */
    public static void clearCache() {
        CACHE.clear();
    }

    @Nullable
    private static ReforgeSimulation run(ReforgeContext context, Player player) {
        long started = System.nanoTime();
        RandomSource random = RandomSource.create();
        List<ItemStack> samples = new ArrayList<>(SAMPLES);
        Object2IntMap<ResourceLocation> counts = new Object2IntOpenHashMap<>();
        try {
            for (int sample = 0; sample < SAMPLES; sample++) {
                GenContext generation = GenContext.forPlayer(random, player);
                ItemStack result = LootController.createLootItem(context.input().copy(), context.rarity(), generation);
                samples.add(result);
                for (DynamicHolder<Affix> affix : AffixHelper.getAffixes(result).keySet()) {
                    counts.mergeInt(affix.getId(), 1, Integer::sum);
                }
            }
        } catch (RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.warn("Could not simulate reforging {}", context.input(), exception);
            return null;
        }
        EasyAutoReforgerMod.LOGGER.debug("Simulated {} reforge choices in {} ms", SAMPLES, (System.nanoTime() - started) / 1_000_000);
        return new ReforgeSimulation(Collections.unmodifiableList(samples), counts);
    }

    public int samples() {
        return samples.size();
    }

    /** Fraction of reforge choices that carry this affix at any roll. */
    public double affixRate(ResourceLocation affixId) {
        return samples.isEmpty() ? 0 : affixCounts.getInt(affixId) / (double) samples.size();
    }

    /** How many simulated choices satisfy the predicate (for example "matches any of these builds"). */
    public int matchCount(Predicate<ItemStack> predicate) {
        int matches = 0;
        for (ItemStack sample : samples) {
            if (predicate.test(sample)) matches++;
        }
        return matches;
    }

    public double matchRate(Predicate<ItemStack> predicate) {
        return samples.isEmpty() ? 0 : matchCount(predicate) / (double) samples.size();
    }

    /** Fraction of reforge choices with exactly {@code sockets} sockets. */
    public double socketRate(int sockets) {
        return matchRate(stack -> Affixes.sockets(stack) == sockets);
    }
}
