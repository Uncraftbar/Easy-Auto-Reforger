package com.uncraftbar.easyautoreforger.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.uncraftbar.easyautoreforger.EasyAutoReforgerMod;
import com.uncraftbar.easyautoreforger.filter.AffixRequirement;
import com.uncraftbar.easyautoreforger.filter.AugmentWish;
import com.uncraftbar.easyautoreforger.filter.ChoiceScope;
import com.uncraftbar.easyautoreforger.filter.TargetBuild;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Target builds and run settings, saved to {@code config/easyautoreforger.json}.
 */
public final class ReforgeSettings {
    /** Choices for the "max rerolls" button. 0 means no limit (stop only when materials or levels run out). */
    public static final List<Integer> MAX_REROLL_PRESETS = List.of(5, 10, 25, 50, 100, 250, 1000, 0);
    public static final int DEFAULT_MAX_REROLLS = 50;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final List<TargetBuild> builds = new ArrayList<>();
    private final List<AugmentWish> wishes = new ArrayList<>();
    private int maxRerolls = DEFAULT_MAX_REROLLS;
    private ChoiceScope choiceScope = ChoiceScope.ANY;

    public ReforgeSettings() {}

    public ReforgeSettings(ReforgeSettings other) {
        other.builds.forEach(build -> builds.add(new TargetBuild(build)));
        other.wishes.forEach(wish -> wishes.add(new AugmentWish(wish)));
        maxRerolls = other.maxRerolls;
        choiceScope = other.choiceScope;
    }

    public List<TargetBuild> builds() {
        return builds;
    }

    /** Saved builds for one item category and rarity that would actually stop the loop. */
    public List<TargetBuild> buildsFor(ResourceLocation category, ResourceLocation rarity) {
        return builds.stream().filter(build -> build.isFor(category, rarity)).filter(TargetBuild::isValid).toList();
    }

    public List<AugmentWish> wishes() {
        return wishes;
    }

    /** The saved augment wish for this item category, rarity and affix type, or null. */
    @Nullable
    public AugmentWish wishFor(ResourceLocation category, ResourceLocation rarity, String type) {
        return wishes.stream().filter(wish -> wish.isFor(category, rarity, type)).findFirst().orElse(null);
    }

    public int maxRerolls() {
        return maxRerolls;
    }

    public void setMaxRerolls(int maxRerolls) {
        this.maxRerolls = Math.max(0, maxRerolls);
    }

    public ChoiceScope choiceScope() {
        return choiceScope;
    }

    public void setChoiceScope(ChoiceScope choiceScope) {
        this.choiceScope = choiceScope == null ? ChoiceScope.ANY : choiceScope;
    }

    public boolean sameAs(ReforgeSettings other) {
        return maxRerolls == other.maxRerolls && choiceScope == other.choiceScope && builds.equals(other.builds)
            && wishes.equals(other.wishes);
    }

    // --- persistence -------------------------------------------------------------------------

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("easyautoreforger.json");
    }

    /** Plain JSON shape; kept separate so field names stay stable for users who edit the file. */
    public static final class Data {
        public int maxRerolls = DEFAULT_MAX_REROLLS;
        public String choiceScope = ChoiceScope.ANY.name();
        public List<BuildData> builds = new ArrayList<>();
        public List<WishData> augmentWishes = new ArrayList<>();
    }

    public static final class WishData {
        public String category;
        public String rarity;
        public String type;
        public List<AffixData> wanted = new ArrayList<>();
    }

    public static final class BuildData {
        public String category;
        public String rarity;
        public int minSockets;
        public List<AffixData> affixes = new ArrayList<>();
    }

    public static final class AffixData {
        public String id;
        public int minRoll;
    }

    public static ReforgeSettings load() {
        ReforgeSettings settings = new ReforgeSettings();
        Path path = file();
        if (!Files.exists(path)) return settings;

        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            Data data = GSON.fromJson(reader, Data.class);
            if (data == null) return settings;
            settings.setMaxRerolls(data.maxRerolls);
            settings.setChoiceScope(data.choiceScope == null ? ChoiceScope.ANY : ChoiceScope.parse(data.choiceScope));
            if (data.builds != null) {
                for (BuildData buildData : data.builds) {
                    TargetBuild build = parse(buildData);
                    if (build != null) settings.builds.add(build);
                }
            }
            if (data.augmentWishes != null) {
                for (WishData wishData : data.augmentWishes) {
                    AugmentWish wish = parse(wishData);
                    if (wish != null) settings.wishes.add(wish);
                }
            }
            EasyAutoReforgerMod.LOGGER.info("Loaded {} target builds and {} augment wishes", settings.builds.size(), settings.wishes.size());
        } catch (IOException | RuntimeException exception) {
            EasyAutoReforgerMod.LOGGER.error("Failed to load {}; starting with no builds", path, exception);
        }
        return settings;
    }

    private static TargetBuild parse(BuildData data) {
        if (data == null) return null;
        ResourceLocation category = data.category == null ? null : ResourceLocation.tryParse(data.category);
        ResourceLocation rarity = data.rarity == null ? null : ResourceLocation.tryParse(data.rarity);
        if (category == null || rarity == null) {
            EasyAutoReforgerMod.LOGGER.warn("Ignoring a build without a valid category/rarity: {} / {}", data.category, data.rarity);
            return null;
        }
        TargetBuild build = new TargetBuild(category, rarity);
        build.setMinSockets(data.minSockets);
        if (data.affixes != null) {
            for (AffixData affix : data.affixes) {
                ResourceLocation id = affix == null || affix.id == null ? null : ResourceLocation.tryParse(affix.id);
                if (id == null) continue;
                build.put(new AffixRequirement(id, affix.minRoll));
            }
        }
        return build;
    }

    @Nullable
    private static AugmentWish parse(WishData data) {
        if (data == null || data.type == null) return null;
        ResourceLocation category = data.category == null ? null : ResourceLocation.tryParse(data.category);
        ResourceLocation rarity = data.rarity == null ? null : ResourceLocation.tryParse(data.rarity);
        if (category == null || rarity == null) return null;
        AugmentWish wish = new AugmentWish(category, rarity, data.type);
        if (data.wanted != null) {
            for (AffixData affix : data.wanted) {
                ResourceLocation id = affix == null || affix.id == null ? null : ResourceLocation.tryParse(affix.id);
                if (id != null) wish.put(new AffixRequirement(id, affix.minRoll));
            }
        }
        return wish.wanted().isEmpty() ? null : wish;
    }

    public void save() {
        Data data = new Data();
        data.maxRerolls = maxRerolls;
        data.choiceScope = choiceScope.name();
        for (TargetBuild build : builds) {
            if (!build.isValid()) continue;
            BuildData buildData = new BuildData();
            buildData.category = build.categoryId().toString();
            buildData.rarity = build.rarityId().toString();
            buildData.minSockets = build.minSockets();
            for (AffixRequirement requirement : build.affixes()) {
                AffixData affix = new AffixData();
                affix.id = requirement.affixId().toString();
                affix.minRoll = requirement.minRoll();
                buildData.affixes.add(affix);
            }
            data.builds.add(buildData);
        }
        for (AugmentWish wish : wishes) {
            if (wish.wanted().isEmpty()) continue;
            WishData wishData = new WishData();
            wishData.category = wish.categoryId().toString();
            wishData.rarity = wish.rarityId().toString();
            wishData.type = wish.type();
            for (AffixRequirement requirement : wish.wanted()) {
                AffixData affix = new AffixData();
                affix.id = requirement.affixId().toString();
                affix.minRoll = requirement.minRoll();
                wishData.wanted.add(affix);
            }
            data.augmentWishes.add(wishData);
        }

        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
        } catch (IOException exception) {
            EasyAutoReforgerMod.LOGGER.error("Failed to save {}", path, exception);
        }
    }
}
