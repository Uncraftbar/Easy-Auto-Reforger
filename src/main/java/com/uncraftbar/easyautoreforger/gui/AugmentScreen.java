package com.uncraftbar.easyautoreforger.gui;

import com.uncraftbar.easyautoreforger.AugmentAutomation;
import com.uncraftbar.easyautoreforger.ReforgeAutomation;
import com.uncraftbar.easyautoreforger.apoth.Affixes;
import com.uncraftbar.easyautoreforger.apoth.AugmentTable;
import com.uncraftbar.easyautoreforger.apoth.ReforgeContext;
import com.uncraftbar.easyautoreforger.config.ReforgeSettings;
import com.uncraftbar.easyautoreforger.filter.AffixRequirement;
import com.uncraftbar.easyautoreforger.filter.AugmentWish;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Augmenting editor. Left: the item's affixes; click the one to reroll, then the affixes you would
 * accept instead appear under it. Right: what that affix can turn into, with the exact chance per
 * reroll (same alternatives the server uses, all equally likely on Apotheosis 7), or the selected wanted
 * affix with its min-roll slider. Bottom: cost, how many rerolls your sigils cover, and the odds.
 */
public class AugmentScreen extends Screen {
    private static final int HEADER_HEIGHT = 34;
    private static final int BOTTOM_HEIGHT = 72;
    private static final int PANE_GAP = 8;

    @Nullable private final Screen previousScreen;
    @Nullable private final ReforgeContext context;
    private final ReforgeSettings original;
    private final ReforgeSettings working;
    private final Map<ResourceLocation, Float> itemAffixes;
    private final int sigils;
    private List<Affixes.LibraryEntry> library = List.of();
    private Map<ResourceLocation, Double> alternatives = Map.of();

    @Nullable private ResourceLocation replace;
    @Nullable private BuildList.Focus focus;
    private String search = "";
    private boolean rebuildPending;

    private GuiLayout.Bounds panel;
    private int rightX;
    private int rightWidth;
    private int paneTop;
    private int paneBottom;
    @Nullable private BuildList buildList;
    @Nullable private AffixLibraryList libraryList;
    @Nullable private EditBox searchBox;
    private Component searchHint = Component.empty();
    @Nullable private IntSlider rollSlider;
    private final List<Component> detailLines = new ArrayList<>();
    private Component oddsLine = Component.empty();
    private Component costLine = Component.empty();

    public AugmentScreen(@Nullable Screen previousScreen) {
        super(Component.translatable("gui.easyautoreforger.augment.title"));
        this.previousScreen = previousScreen;
        AugmentTable table = AugmentTable.of(previousScreen);
        ItemStack item = table == null ? ItemStack.EMPTY : table.item().copy();
        this.context = ReforgeContext.ofItem(item);
        this.sigils = table == null ? 0 : table.sigilCount();
        this.original = new ReforgeSettings(ReforgeAutomation.INSTANCE.settings());
        this.working = new ReforgeSettings(original);
        this.itemAffixes = AugmentTable.affixLevels(item);
        if (ready()) {
            library = Affixes.library(context);
            ResourceLocation target = AugmentAutomation.INSTANCE.target();
            if (target != null && itemAffixes.containsKey(target)) selectReplace(target);
        }
    }

    private boolean ready() {
        return context != null && context.rarityId() != null && !itemAffixes.isEmpty();
    }

    @Nullable
    private String replaceType() {
        return replace == null ? null : Affixes.typeKey(replace);
    }

    /** The wish (wanted list) for the selected affix's type, created on demand in the working copy. */
    @Nullable
    private AugmentWish wish(boolean create) {
        String type = replaceType();
        if (type == null) return null;
        AugmentWish wish = working.wishFor(context.categoryId(), context.rarityId(), type);
        if (wish == null && create) {
            wish = new AugmentWish(context.categoryId(), context.rarityId(), type);
            working.wishes().add(wish);
        }
        return wish;
    }

    private void selectReplace(ResourceLocation id) {
        replace = id;
        Player player = minecraft == null ? net.minecraft.client.Minecraft.getInstance().player : minecraft.player;
        alternatives = player == null ? Map.of() : AugmentTable.alternatives(player, context.input(), id);
        focus = new BuildList.ReplaceAffix(id);
    }

    // --- layout --------------------------------------------------------------------------------

    @Override
    protected void init() {
        super.init();
        panel = GuiLayout.centeredPanel(width, height, 640, height - 12);
        int left = panel.innerLeft();
        int inner = panel.innerWidth();
        paneTop = panel.y() + HEADER_HEIGHT;
        paneBottom = panel.bottom() - BOTTOM_HEIGHT;
        buildList = null;
        libraryList = null;
        searchBox = null;
        rollSlider = null;

        addBottomRow(left, inner);
        if (!ready()) return;

        int leftWidth = Math.max(140, Math.min(300, inner * 45 / 100));
        rightX = left + leftWidth + PANE_GAP;
        rightWidth = inner - leftWidth - PANE_GAP;
        buildList = new BuildList(minecraft, left, paneTop, leftWidth, paneBottom - paneTop, this::onFocus);
        addRenderableWidget(buildList);

        if (focus instanceof BuildList.EditAffix edit) {
            initWantedEditor(edit.id());
        } else if (replace != null) {
            initLibrary();
        }
        refreshRows();
        refreshText();
    }

    private void addBottomRow(int left, int inner) {
        int y = panel.bottom() - 24;
        int small = Math.max(50, inner / 7);
        int wide = inner - small * 2 - GuiTheme.GAP * 2;
        List<Integer> presets = new ArrayList<>(ReforgeSettings.MAX_REROLL_PRESETS);
        if (!presets.contains(working.maxRerolls())) presets.add(0, working.maxRerolls());
        addRenderableWidget(CycleButton.<Integer>builder(value -> value == 0
                ? Component.translatable("gui.easyautoreforger.config.max_rerolls.none")
                : Component.literal(String.valueOf(value)))
            .withValues(presets)
            .withInitialValue(working.maxRerolls())
            .withTooltip(value -> Tooltip.create(Component.translatable("gui.easyautoreforger.config.max_rerolls.tooltip")))
            .create(left, y, wide, GuiTheme.CONTROL_HEIGHT, Component.translatable("gui.easyautoreforger.config.max_rerolls"),
                (button, value) -> working.setMaxRerolls(value)));
        addRenderableWidget(Button.builder(Component.translatable("gui.easyautoreforger.config.save"), button -> onSave())
            .bounds(left + wide + GuiTheme.GAP, y, small, GuiTheme.CONTROL_HEIGHT).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
            .bounds(left + wide + small + GuiTheme.GAP * 2, y, inner - wide - small - GuiTheme.GAP * 2, GuiTheme.CONTROL_HEIGHT).build());
    }

    private void initLibrary() {
        searchBox = new EditBox(font, rightX, paneTop, rightWidth, 18, Component.translatable("gui.easyautoreforger.library.search"));
        searchHint = Component.translatable("gui.easyautoreforger.augment.search", Affixes.displayName(replace));
        searchBox.setMaxLength(64);
        searchBox.setValue(search);
        searchBox.setResponder(value -> {
            search = value;
            refreshLibrary();
        });
        addRenderableWidget(searchBox);
        libraryList = new AffixLibraryList(minecraft, rightX, paneTop + 22, rightWidth, paneBottom - paneTop - 22, this::onPick);
        addRenderableWidget(libraryList);
        refreshLibrary();
        setInitialFocus(searchBox);
    }

    private void initWantedEditor(ResourceLocation id) {
        AugmentWish wish = wish(false);
        AffixRequirement requirement = wish == null ? null : wish.get(id);
        if (requirement == null) return;
        boolean fixed = Affixes.isLevelIndependent(id, context);
        rollSlider = new IntSlider(rightX, paneBottom - 46, rightWidth, GuiTheme.CONTROL_HEIGHT, 0, 100, requirement.minRoll(),
            value -> fixed ? Component.translatable("gui.easyautoreforger.build.roll_fixed")
                : Component.translatable("gui.easyautoreforger.build.min_roll", value),
            value -> {
                AugmentWish current = wish(true);
                current.put(current.get(id).withMinRoll(value));
                refreshRows();
                refreshText();
            });
        rollSlider.active = !fixed;
        addRenderableWidget(rollSlider);
        addRenderableWidget(Button.builder(Component.translatable("gui.easyautoreforger.augment.remove"), button -> {
                wish(true).remove(id);
                focus = new BuildList.ReplaceAffix(replace);
                requestRebuild();
            })
            .bounds(rightX, paneBottom - 22, rightWidth, GuiTheme.CONTROL_HEIGHT)
            .build());
    }

    // --- state changes ------------------------------------------------------------------------

    private void requestRebuild() {
        rebuildPending = true;
    }

    private void onFocus(BuildList.Focus newFocus) {
        if (newFocus.equals(focus)) return;
        if (newFocus instanceof BuildList.ReplaceAffix pick) {
            selectReplace(pick.id());
        } else {
            focus = newFocus;
        }
        search = "";
        requestRebuild();
    }

    private void onPick(Affixes.LibraryEntry entry) {
        wish(true).put(new AffixRequirement(entry.id(), 0));
        focus = new BuildList.EditAffix(entry.id());
        search = "";
        requestRebuild();
    }

    private void refreshLibrary() {
        if (libraryList == null) return;
        String query = search.trim().toLowerCase(Locale.ROOT);
        AugmentWish wish = wish(false);
        List<Affixes.LibraryEntry> entries = library.stream()
            .filter(entry -> alternatives.containsKey(entry.id()))
            .filter(entry -> wish == null || !wish.has(entry.id()))
            .filter(entry -> query.isEmpty() || entry.searchText().contains(query))
            .sorted(Comparator.comparingDouble((Affixes.LibraryEntry entry) -> -alternatives.get(entry.id())))
            .toList();
        libraryList.setEntries(entries, id -> alternatives.getOrDefault(id, 0.0));
    }

    private void refreshRows() {
        if (buildList == null) return;
        List<BuildList.Row> rows = new ArrayList<>();
        // What the player would accept comes first: it is what they edit most once the affix is picked.
        if (replace != null) {
            AugmentWish wish = wish(false);
            List<AffixRequirement> wanted = wish == null ? List.of() : wish.wanted();
            rows.add(buildList.section(Component.translatable("gui.easyautoreforger.augment.section.wanted",
                Affixes.displayName(replace)), String.valueOf(wanted.size())));
            for (AffixRequirement requirement : wanted) {
                boolean fixed = Affixes.isLevelIndependent(requirement.affixId(), context);
                Component status = !alternatives.containsKey(requirement.affixId()) && !requirement.affixId().equals(replace)
                    ? Component.literal("✖").withStyle(ChatFormatting.RED)
                    : fixed ? Component.translatable("gui.easyautoreforger.build.fixed")
                    : Component.literal("≥ " + requirement.minRoll() + "%");
                rows.add(buildList.chosen(requirement.affixId(), status,
                    Affixes.preview(requirement.affixId(), requirement.minRoll() / 100F, context)));
            }
            rows.add(buildList.add(replaceType(), Component.translatable("gui.easyautoreforger.augment.add")));
        }

        rows.add(buildList.section(Component.translatable("gui.easyautoreforger.augment.section.reroll"), null));
        List<ResourceLocation> ids = new ArrayList<>(itemAffixes.keySet());
        ids.sort(Comparator.comparing((ResourceLocation id) -> Affixes.TYPE_ORDER.indexOf(Affixes.typeKey(id)))
            .thenComparing(id -> Affixes.displayName(id).getString()));
        for (ResourceLocation id : ids) {
            float level = itemAffixes.get(id);
            Component status = id.equals(replace)
                ? Component.translatable("gui.easyautoreforger.augment.rerolling")
                : Component.literal(Math.round(level * 100) + "%");
            rows.add(buildList.chosen(id, status, Affixes.preview(id, level, context), new BuildList.ReplaceAffix(id)));
        }
        buildList.setRows(rows, focus);
    }

    private void refreshText() {
        detailLines.clear();
        costLine = costText();
        oddsLine = oddsText();
        if (!ready()) return;
        if (replace == null) {
            detailLines.add(Component.translatable("gui.easyautoreforger.augment.pick").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (focus instanceof BuildList.EditAffix edit) {
            describeWanted(edit.id());
        } else if (alternatives.isEmpty()) {
            detailLines.add(Component.translatable("gui.easyautoreforger.augment.no_alternatives", Affixes.displayName(replace))
                .withStyle(ChatFormatting.RED));
        }
    }

    private void describeWanted(ResourceLocation id) {
        AugmentWish wish = wish(false);
        AffixRequirement requirement = wish == null ? null : wish.get(id);
        if (requirement == null) return;
        Affixes.LibraryEntry entry = library.stream().filter(candidate -> candidate.id().equals(id)).findFirst().orElse(null);
        detailLines.add(Affixes.displayName(id).copy().withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
            .append(entry == null ? Component.empty() : Component.literal("  ").append(entry.suffix()).withStyle(ChatFormatting.GRAY)));
        detailLines.add(Affixes.typeName(id).copy().withStyle(ChatFormatting.DARK_AQUA)
            .append(Component.literal("  " + id).withStyle(ChatFormatting.DARK_GRAY)));
        detailLines.add(Component.empty());

        boolean fixed = Affixes.isLevelIndependent(id, context);
        Component effect = Affixes.preview(id, requirement.minRoll() / 100F, context);
        if (fixed) {
            if (effect != null) detailLines.add(effect);
            detailLines.add(Component.translatable("gui.easyautoreforger.build.fixed_hint").withStyle(ChatFormatting.GRAY));
        } else if (effect != null) {
            detailLines.add(Component.translatable("gui.easyautoreforger.build.at_roll", requirement.minRoll()).withStyle(ChatFormatting.GRAY));
            detailLines.add(effect);
        }
        detailLines.add(Component.empty());
        Double chance = alternatives.get(id);
        if (chance == null) {
            detailLines.add(Component.translatable("gui.easyautoreforger.augment.not_alternative", Affixes.displayName(replace))
                .withStyle(ChatFormatting.RED));
        } else {
            double atRoll = chance * (fixed ? 1 : 1 - requirement.minRoll() / 100.0);
            detailLines.add((fixed || requirement.minRoll() == 0
                ? Component.translatable("gui.easyautoreforger.augment.chance", AffixLibraryList.percent(chance))
                : Component.translatable("gui.easyautoreforger.augment.chance_roll", AffixLibraryList.percent(chance),
                    requirement.minRoll(), AffixLibraryList.percent(atRoll))).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Chance that one reroll lands on any wanted affix at its minimum roll (rolls are uniform 0-100%). */
    private double chancePerReroll() {
        AugmentWish wish = wish(false);
        if (wish == null) return 0;
        double chance = 0;
        for (AffixRequirement requirement : wish.wanted()) {
            Double base = alternatives.get(requirement.affixId());
            if (base == null) continue;
            boolean fixed = Affixes.isLevelIndependent(requirement.affixId(), context);
            chance += base * (fixed ? 1 : 1 - requirement.minRoll() / 100.0);
        }
        return chance;
    }

    private Component oddsText() {
        if (!ready()) return Component.empty();
        AugmentWish wish = wish(false);
        if (replace == null || wish == null || wish.wanted().isEmpty()) {
            return Component.translatable("gui.easyautoreforger.augment.odds_empty").withStyle(ChatFormatting.GRAY);
        }
        double chance = chancePerReroll();
        if (chance <= 0) {
            return Component.translatable("gui.easyautoreforger.augment.odds_none").withStyle(ChatFormatting.GOLD);
        }
        long rerolls = Math.max(1, Math.round(1 / chance));
        return Component.translatable(rerolls == 1 ? "gui.easyautoreforger.augment.odds_one" : "gui.easyautoreforger.augment.odds",
            formatPercent(chance), rerolls, rerolls * AugmentTable.rerollSigilCost());
    }

    /** Cost per reroll and how many rerolls the player's sigils and XP pay for. */
    private Component costText() {
        int sigilCost = AugmentTable.rerollSigilCost();
        int levelCost = AugmentTable.rerollLevelCost();
        MutableComponent text = Component.translatable("gui.easyautoreforger.augment.cost", sigilCost, levelCost);
        Player player = minecraft == null ? null : minecraft.player;
        if (player == null) return text;
        if (player.isCreative()) return text.append(Component.translatable("gui.easyautoreforger.augment.cost_creative"));
        int bySigils = sigilCost <= 0 ? Integer.MAX_VALUE : sigils / sigilCost;
        int byXp = rerollsPaidByXp(player, levelCost);
        return text.append(Component.translatable("gui.easyautoreforger.augment.covers", Math.min(bySigils, byXp)));
    }

    /** Each reroll needs the level and costs the XP of that many levels counted from zero. */
    private static int rerollsPaidByXp(Player player, int levelCost) {
        if (levelCost <= 0) return Integer.MAX_VALUE; // Apotheosis 7 rerolls cost no experience
        long total = totalXp(player.experienceLevel) + Math.round(player.experienceProgress * xpForLevel(player.experienceLevel + 1));
        long cost = totalXp(levelCost);
        int count = 0;
        while (count < 1000 && levelFor(total) >= levelCost && total >= cost) {
            total -= cost;
            count++;
        }
        return count;
    }

    private static long xpForLevel(int level) {
        if (level <= 0) return 0;
        if (level > 30) return 112 + (level - 31) * 9L;
        if (level > 15) return 37 + (level - 16) * 5L;
        return 7 + (level - 1) * 2L;
    }

    private static long totalXp(int level) {
        long total = 0;
        for (int current = 1; current <= level; current++) total += xpForLevel(current);
        return total;
    }

    private static int levelFor(long xp) {
        int level = 0;
        while (xp >= xpForLevel(level + 1)) {
            xp -= xpForLevel(level + 1);
            level++;
        }
        return level;
    }

    private static String formatPercent(double chance) {
        double value = chance * 100;
        return value >= 10 ? String.format(Locale.ROOT, "%.0f%%", value) : String.format(Locale.ROOT, "%.1f%%", value);
    }

    // --- rendering -----------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (rebuildPending) {
            rebuildPending = false;
            rebuildWidgets();
        }
        // 1.20.1 screens draw their own background (1.20.2+ does it inside Screen.render).
        renderBackground(graphics);
        GuiTheme.backdrop(graphics, width, height);
        super.render(graphics, mouseX, mouseY, partialTick);

        boolean dirty = !working.sameAs(original) || replace != null && !replace.equals(AugmentAutomation.INSTANCE.target());
        Component renderedTitle = dirty ? title.copy().append(Component.literal(" *").withStyle(ChatFormatting.GOLD)) : title;
        if (!ready()) {
            graphics.drawString(font, renderedTitle, panel.innerLeft(), panel.y() + 8, GuiTheme.TEXT, false);
            graphics.drawString(font, Component.translatable("gui.easyautoreforger.augment.no_item"), panel.innerLeft(),
                panel.y() + 20, GuiTheme.MUTED, false);
            return;
        }

        graphics.renderItem(context.input(), panel.innerLeft(), panel.y() + 6);
        graphics.drawString(font, renderedTitle, panel.innerLeft() + 20, panel.y() + 6, GuiTheme.TEXT, false);
        graphics.drawString(font, BuildList.ellipsize(font, context.input().getHoverName().copy().append(
                Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY)).append(context.rarityName()), panel.innerWidth() - 20),
            panel.innerLeft() + 20, panel.y() + 17, GuiTheme.MUTED, false);

        if (libraryList == null) {
            int textBottom = rollSlider != null ? rollSlider.getY() - 4 : paneBottom;
            GuiTheme.section(graphics, rightX - 4, paneTop - 2, rightX + rightWidth + 2, textBottom);
            int y = paneTop + 2;
            for (Component line : detailLines) {
                if (line.getString().isEmpty()) {
                    y += 5;
                    continue;
                }
                for (FormattedCharSequence wrapped : font.split(FormattedText.composite(line), rightWidth - 4)) {
                    if (y + 9 > textBottom - 2) break;
                    graphics.drawString(font, wrapped, rightX, y, GuiTheme.TEXT, false);
                    y += 10;
                }
            }
        } else {
            if (searchBox != null && searchBox.getValue().isEmpty()) {
                graphics.drawString(font, searchHint, searchBox.getX() + 4, searchBox.getY() + 5, GuiTheme.FAINT, false);
            }
            if (libraryList.isEmpty()) {
                graphics.drawCenteredString(font, Component.translatable("gui.easyautoreforger.library.nothing"),
                    rightX + rightWidth / 2, paneTop + 40, GuiTheme.MUTED);
            }
        }

        int y = paneBottom + 4;
        List<FormattedCharSequence> cost = font.split(costLine, panel.innerWidth());
        for (int line = 0; line < Math.min(2, cost.size()); line++, y += 10) {
            graphics.drawString(font, cost.get(line), panel.innerLeft(), y, GuiTheme.MUTED, false);
        }
        List<FormattedCharSequence> odds = font.split(oddsLine, panel.innerWidth());
        for (int line = 0; line < Math.min(2, odds.size()); line++, y += 10) {
            graphics.drawString(font, odds.get(line), panel.innerLeft(), y + 1, GuiTheme.TEXT, false);
        }
    }

    // --- saving --------------------------------------------------------------------------------

    private void onSave() {
        working.wishes().removeIf(wish -> wish.wanted().isEmpty());
        ReforgeAutomation.INSTANCE.applySettings(working);
        if (replace != null) AugmentAutomation.INSTANCE.setTarget(replace);
        if (minecraft != null && minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.translatable("chat.easyautoreforger.prefix")
                .withStyle(ChatFormatting.DARK_AQUA).append(" ")
                .append(Component.translatable("gui.easyautoreforger.augment.saved").withStyle(ChatFormatting.GREEN)), false);
        }
        onClose();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(previousScreen);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
