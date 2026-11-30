package com.uncraftbar.easyautoreforger.gui;

import com.uncraftbar.easyautoreforger.ReforgeAutomation;
import com.uncraftbar.easyautoreforger.apoth.Affixes;
import com.uncraftbar.easyautoreforger.apoth.Feasibility;
import com.uncraftbar.easyautoreforger.apoth.OddsEstimator;
import com.uncraftbar.easyautoreforger.apoth.RarityRules;
import com.uncraftbar.easyautoreforger.apoth.ReforgeContext;
import com.uncraftbar.easyautoreforger.apoth.ReforgeSimulation;
import com.uncraftbar.easyautoreforger.config.ReforgeSettings;
import com.uncraftbar.easyautoreforger.filter.AffixRequirement;
import com.uncraftbar.easyautoreforger.filter.ChoiceScope;
import com.uncraftbar.easyautoreforger.filter.TargetBuild;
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
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The target-item builder.
 *
 * <p>Opened from a reforging table it knows the item and the rarity the material produces, so it lays
 * the item out the way that rarity rolls it (for example Mythic: 4 stat, 2 effect, 1 ability affix and
 * 1-4 sockets) and fills each section from the affixes that can actually roll there. Left: the build.
 * Right: the affix library for the section being filled, or the details of the selected affix or the
 * sockets. Bottom: the odds and expected cost of the build, run settings, save/cancel.</p>
 *
 * <p>Several builds for the same item and rarity act as alternatives: the loop stops when a reforge
 * choice matches any one of them. Without a table it only lists saved builds and run settings.</p>
 */
public class BuilderScreen extends Screen {
    private static final int HEADER_HEIGHT = 34;
    private static final int BOTTOM_HEIGHT = 62;
    private static final int PANE_GAP = 8;

    @Nullable private final Screen previousScreen;
    @Nullable private final ReforgeContext context;
    private final ReforgeSettings original;
    private final ReforgeSettings working;

    // Builder data, only with a table context.
    private List<Affixes.LibraryEntry> library = List.of();
    @Nullable private ReforgeSimulation simulation;
    @Nullable private RarityRules rules;
    private int buildIndex;
    @Nullable private BuildList.Focus focus;
    private String search = "";
    private boolean rebuildPending;

    // Layout and widgets of the current init().
    private GuiLayout.Bounds panel;
    private int leftX;
    private int leftWidth;
    private int rightX;
    private int rightWidth;
    private int paneTop;
    private int paneBottom;
    @Nullable private BuildList buildList;
    @Nullable private AffixLibraryList libraryList;
    @Nullable private EditBox searchBox;
    private Component searchHint = Component.empty();
    @Nullable private IntSlider rollSlider;
    @Nullable private IntSlider socketSlider;
    @Nullable private ScrollableContainer overviewList;
    private final List<Component> detailLines = new ArrayList<>();
    private Component oddsLine = Component.empty();

    public BuilderScreen(@Nullable Screen previousScreen) {
        super(Component.translatable("gui.easyautoreforger.config.title"));
        this.previousScreen = previousScreen;
        this.context = ReforgeContext.capture(previousScreen);
        this.original = new ReforgeSettings(ReforgeAutomation.INSTANCE.settings());
        this.working = new ReforgeSettings(original);

        if (builderMode()) {
            library = Affixes.library(context).stream().filter(Affixes.LibraryEntry::possible).toList();
            simulation = ReforgeSimulation.of(context);
            rules = RarityRules.of(context);
            if (buildsHere().isEmpty()) working.builds().add(new TargetBuild(context.categoryId(), context.rarityId()));
            focus = defaultFocus();
        }
    }

    private boolean builderMode() {
        return context != null && context.rarityId() != null && !context.category().isNone();
    }

    /** All builds for the item and rarity in the table, including one still being filled. */
    private List<TargetBuild> buildsHere() {
        if (!builderMode()) return List.of();
        return working.builds().stream().filter(build -> build.isFor(context.categoryId(), context.rarityId())).toList();
    }

    private TargetBuild build() {
        List<TargetBuild> builds = buildsHere();
        buildIndex = Math.max(0, Math.min(buildIndex, builds.size() - 1));
        return builds.get(buildIndex);
    }

    private List<String> sectionTypes() {
        List<String> types = new ArrayList<>();
        for (String type : Affixes.TYPE_ORDER) {
            if (rules == null || rules.maxAffixes(type) != 0) types.add(type);
        }
        return types;
    }

    private int chosenOfType(String type) {
        return (int) build().affixes().stream().filter(requirement -> type.equals(Affixes.typeKey(requirement.affixId()))).count();
    }

    private boolean hasRoom(String type) {
        int max = rules == null ? -1 : rules.maxAffixes(type);
        return max < 0 || chosenOfType(type) < max;
    }

    private BuildList.Focus defaultFocus() {
        for (String type : sectionTypes()) {
            if (hasRoom(type)) return new BuildList.AddAffix(type);
        }
        if (!build().affixes().isEmpty()) return new BuildList.EditAffix(build().affixes().get(0).affixId());
        return new BuildList.EditSockets();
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
        socketSlider = null;
        overviewList = null;

        addBottomRow(left, inner);
        if (!builderMode()) {
            overviewList = new ScrollableContainer(left, paneTop, inner, paneBottom - paneTop);
            addRenderableWidget(overviewList);
            refreshOverview();
            return;
        }

        leftX = left;
        leftWidth = Math.max(140, Math.min(300, inner * 45 / 100));
        rightX = left + leftWidth + PANE_GAP;
        rightWidth = inner - leftWidth - PANE_GAP;

        addBuildTabs();
        buildList = new BuildList(minecraft, leftX, paneTop, leftWidth, paneBottom - paneTop, this::onFocus);
        addRenderableWidget(buildList);

        if (focus instanceof BuildList.AddAffix add) {
            initLibrary(add.type());
        } else if (focus instanceof BuildList.EditAffix edit) {
            initAffixEditor(edit.id());
        } else {
            initSocketEditor();
        }
        refreshBuildRows();
        refreshDetails();
    }

    private void addBottomRow(int left, int inner) {
        int y = panel.bottom() - 24;
        int small = Math.max(50, inner / 7);
        int quarter = (inner - small * 2 - GuiTheme.GAP * 3) / 2;

        List<Integer> presets = new ArrayList<>(ReforgeSettings.MAX_REROLL_PRESETS);
        if (!presets.contains(working.maxRerolls())) presets.add(0, working.maxRerolls());
        addRenderableWidget(CycleButton.<Integer>builder(value -> value == 0
                ? Component.translatable("gui.easyautoreforger.config.max_rerolls.none")
                : Component.literal(String.valueOf(value)))
            .withValues(presets)
            .withInitialValue(working.maxRerolls())
            .withTooltip(value -> Tooltip.create(Component.translatable("gui.easyautoreforger.config.max_rerolls.tooltip")))
            .create(left, y, quarter, GuiTheme.CONTROL_HEIGHT, Component.translatable("gui.easyautoreforger.config.max_rerolls"),
                (button, value) -> working.setMaxRerolls(value)));

        addRenderableWidget(CycleButton.<ChoiceScope>builder(ChoiceScope::label)
            .withValues(ChoiceScope.values())
            .withInitialValue(working.choiceScope())
            .withTooltip(value -> Tooltip.create(value.tooltip()))
            .create(left + quarter + GuiTheme.GAP, y, quarter, GuiTheme.CONTROL_HEIGHT,
                Component.translatable("gui.easyautoreforger.config.scope"),
                (button, value) -> {
                    working.setChoiceScope(value);
                    refreshDetails();
                }));

        int saveX = left + (quarter + GuiTheme.GAP) * 2;
        addRenderableWidget(Button.builder(Component.translatable("gui.easyautoreforger.config.save"), button -> onSave())
            .bounds(saveX, y, small, GuiTheme.CONTROL_HEIGHT).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
            .bounds(saveX + small + GuiTheme.GAP, y, left + inner - saveX - small - GuiTheme.GAP, GuiTheme.CONTROL_HEIGHT).build());
    }

    /** Small "1 2 + ×" buttons at the top right: alternative builds for this item. */
    private void addBuildTabs() {
        List<TargetBuild> builds = buildsHere();
        int size = 14;
        int x = panel.innerRight() - size;
        int y = panel.y() + 6;

        Button delete = Button.builder(Component.literal("×").withStyle(ChatFormatting.RED), button -> {
                working.builds().remove(build());
                if (buildsHere().isEmpty()) working.builds().add(new TargetBuild(context.categoryId(), context.rarityId()));
                buildIndex = Math.max(0, buildIndex - 1);
                focus = defaultFocus();
                search = "";
                requestRebuild();
            })
            .bounds(x, y, size, size)
            .tooltip(Tooltip.create(Component.translatable("gui.easyautoreforger.build.delete")))
            .build();
        delete.active = builds.size() > 1 || build().isValid();
        addRenderableWidget(delete);
        x -= size + 6;

        addRenderableWidget(Button.builder(Component.literal("+"), button -> {
                working.builds().add(new TargetBuild(context.categoryId(), context.rarityId()));
                buildIndex = buildsHere().size() - 1;
                focus = defaultFocus();
                search = "";
                requestRebuild();
            })
            .bounds(x, y, size, size)
            .tooltip(Tooltip.create(Component.translatable("gui.easyautoreforger.build.new")))
            .build());

        for (int index = builds.size() - 1; index >= 0; index--) {
            x -= size + 2;
            int target = index;
            Component label = Component.literal(String.valueOf(index + 1))
                .withStyle(index == buildIndex ? ChatFormatting.YELLOW : ChatFormatting.GRAY);
            addRenderableWidget(Button.builder(label, button -> {
                    buildIndex = target;
                    focus = defaultFocus();
                    search = "";
                    requestRebuild();
                })
                .bounds(x, y, size, size)
                .tooltip(Tooltip.create(Component.translatable("gui.easyautoreforger.build.tab", index + 1)
                    .append("\n").append(builds.get(index).summary())))
                .build());
        }
    }

    private void initLibrary(String type) {
        if (!hasRoom(type)) return;
        searchBox = new EditBox(font, rightX, paneTop, rightWidth, 18, Component.translatable("gui.easyautoreforger.library.search"));
        searchHint = Component.translatable("gui.easyautoreforger.library.search_type", Affixes.typeName(type));
        searchBox.setMaxLength(64);
        searchBox.setValue(search);
        searchBox.setResponder(value -> {
            search = value;
            refreshLibrary(type);
        });
        addRenderableWidget(searchBox);

        libraryList = new AffixLibraryList(minecraft, rightX, paneTop + 22, rightWidth, paneBottom - paneTop - 22, this::onPick);
        addRenderableWidget(libraryList);
        refreshLibrary(type);
        setInitialFocus(searchBox);
    }

    private void initAffixEditor(ResourceLocation id) {
        AffixRequirement requirement = requirement(id);
        if (requirement == null) return;
        boolean fixed = Affixes.isLevelIndependent(id, context);
        rollSlider = new IntSlider(rightX, paneBottom - 46, rightWidth, GuiTheme.CONTROL_HEIGHT, 0, 100, requirement.minRoll(),
            value -> fixed ? Component.translatable("gui.easyautoreforger.build.roll_fixed")
                : Component.translatable("gui.easyautoreforger.build.min_roll", value),
            value -> {
                build().put(requirement(id).withMinRoll(value));
                refreshBuildRows();
                refreshDetails();
            });
        rollSlider.active = !fixed;
        addRenderableWidget(rollSlider);

        addRenderableWidget(Button.builder(Component.translatable("gui.easyautoreforger.build.remove"), button -> {
                build().remove(id);
                focus = defaultFocus();
                search = "";
                requestRebuild();
            })
            .bounds(rightX, paneBottom - 22, rightWidth, GuiTheme.CONTROL_HEIGHT)
            .build());
    }

    private void initSocketEditor() {
        int max = rules == null || !rules.complete() ? TargetBuild.MAX_SOCKETS : Math.max(1, rules.maxSockets());
        socketSlider = new IntSlider(rightX, paneBottom - 22, rightWidth, GuiTheme.CONTROL_HEIGHT, 0, max, build().minSockets(),
            value -> value == 0 ? Component.translatable("gui.easyautoreforger.build.sockets_any")
                : Component.translatable("gui.easyautoreforger.build.sockets_min", value),
            value -> {
                build().setMinSockets(value);
                refreshBuildRows();
                refreshDetails();
            });
        addRenderableWidget(socketSlider);
    }

    // --- state changes ------------------------------------------------------------------------

    /** Shows the given part of the build on the right (library for a section, an affix, or the sockets). */
    public void select(BuildList.Focus newFocus) {
        onFocus(newFocus);
    }

    /** Widgets are rebuilt on the next frame, never in the middle of the click that caused it. */
    private void requestRebuild() {
        rebuildPending = true;
    }

    private void onFocus(BuildList.Focus newFocus) {
        if (newFocus.equals(focus)) return;
        focus = newFocus;
        search = "";
        requestRebuild();
    }

    private void onPick(Affixes.LibraryEntry entry) {
        build().put(new AffixRequirement(entry.id(), 0));
        focus = new BuildList.EditAffix(entry.id());
        search = "";
        requestRebuild();
    }

    @Nullable
    private AffixRequirement requirement(ResourceLocation id) {
        for (AffixRequirement requirement : build().affixes()) {
            if (requirement.affixId().equals(id)) return requirement;
        }
        return null;
    }

    private void refreshLibrary(String type) {
        if (libraryList == null) return;
        String query = search.trim().toLowerCase(Locale.ROOT);
        List<Affixes.LibraryEntry> entries = library.stream()
            .filter(entry -> entry.type().equals(type))
            .filter(entry -> !build().has(entry.id()))
            .filter(entry -> build().affixes().stream().allMatch(chosen -> Affixes.compatible(chosen.affixId(), entry.id())))
            .filter(entry -> query.isEmpty() || entry.searchText().contains(query))
            .toList();
        libraryList.setEntries(entries, simulation == null ? null : simulation::affixRate);
    }

    private void refreshBuildRows() {
        if (buildList == null) return;
        List<BuildList.Row> rows = new ArrayList<>();
        for (String type : sectionTypes()) {
            int max = rules == null ? -1 : rules.maxAffixes(type);
            int chosen = chosenOfType(type);
            rows.add(buildList.section(Component.translatable("gui.easyautoreforger.build.section", Affixes.typeName(type)),
                max < 0 ? String.valueOf(chosen) : chosen + " / " + max));
            for (AffixRequirement requirement : build().affixes()) {
                if (!type.equals(Affixes.typeKey(requirement.affixId()))) continue;
                boolean fixed = Affixes.isLevelIndependent(requirement.affixId(), context);
                Component status = fixed ? Component.translatable("gui.easyautoreforger.build.fixed")
                    : Component.literal("≥ " + requirement.minRoll() + "%");
                rows.add(buildList.chosen(requirement.affixId(), status,
                    Affixes.preview(requirement.affixId(), requirement.minRoll() / 100F, context)));
            }
            if (hasRoom(type)) rows.add(buildList.add(type));
        }

        // Builds saved for affixes this item can no longer roll (another world tier, datapack change).
        for (AffixRequirement requirement : build().affixes()) {
            if (!sectionTypes().contains(Affixes.typeKey(requirement.affixId()))) {
                rows.add(buildList.chosen(requirement.affixId(), Component.literal("✖").withStyle(ChatFormatting.RED), null));
            }
        }

        int maxSockets = rules == null ? TargetBuild.MAX_SOCKETS : rules.maxSockets();
        rows.add(buildList.section(Component.translatable("gui.easyautoreforger.build.sockets_section"), null));
        rows.add(buildList.sockets(
            build().minSockets() > 0 ? Component.translatable("gui.easyautoreforger.build.sockets_min", build().minSockets())
                : Component.translatable("gui.easyautoreforger.build.sockets_any"),
            Component.translatable("gui.easyautoreforger.build.sockets_hint", context.rarityName(), maxSockets)));
        buildList.setRows(rows, focus);
    }

    /** Text in the right pane (affix or socket details) and the odds line at the bottom. */
    private void refreshDetails() {
        detailLines.clear();
        if (!builderMode()) return;

        if (focus instanceof BuildList.EditAffix edit) {
            describeAffix(edit.id());
        } else if (focus instanceof BuildList.EditSockets) {
            describeSockets();
        } else if (focus instanceof BuildList.AddAffix add && !hasRoom(add.type())) {
            detailLines.add(Component.translatable("gui.easyautoreforger.library.full", context.rarityName(),
                rules == null ? 0 : rules.maxAffixes(add.type()), Affixes.typeName(add.type())).withStyle(ChatFormatting.GRAY));
        }
        oddsLine = oddsText();
    }

    private void describeAffix(ResourceLocation id) {
        AffixRequirement requirement = requirement(id);
        Affixes.LibraryEntry entry = library.stream().filter(candidate -> candidate.id().equals(id)).findFirst().orElse(null);
        detailLines.add(Affixes.displayName(id).copy().withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
            .append(entry == null ? Component.empty() : Component.literal("  ").append(entry.suffix()).withStyle(ChatFormatting.GRAY)));
        detailLines.add(Affixes.typeName(id).copy().withStyle(ChatFormatting.DARK_AQUA)
            .append(Component.literal("  " + id).withStyle(ChatFormatting.DARK_GRAY)));
        detailLines.add(Component.empty());
        if (requirement == null) return;

        TargetBuild single = singleAffixBuild(requirement);
        Component problem = Feasibility.problem(single, context);
        if (problem != null) {
            detailLines.add(Component.literal("✖ ").append(problem).withStyle(ChatFormatting.RED));
            return;
        }

        boolean fixed = Affixes.isLevelIndependent(id, context);
        Component effect = Affixes.preview(id, requirement.minRoll() / 100F, context);
        if (fixed) {
            if (effect != null) detailLines.add(effect);
            detailLines.add(Component.translatable("gui.easyautoreforger.build.fixed_hint").withStyle(ChatFormatting.GRAY));
        } else if (effect != null) {
            detailLines.add(Component.translatable("gui.easyautoreforger.build.at_roll", requirement.minRoll())
                .withStyle(ChatFormatting.GRAY));
            detailLines.add(effect);
        }
        if (simulation != null) {
            double any = simulation.affixRate(id);
            double atRoll = simulation.matchRate(single::matches);
            detailLines.add(Component.empty());
            detailLines.add(fixed || requirement.minRoll() == 0
                ? Component.translatable("gui.easyautoreforger.build.rate", AffixLibraryList.percent(any)).withStyle(ChatFormatting.GRAY)
                : Component.translatable("gui.easyautoreforger.build.rate_roll", AffixLibraryList.percent(any),
                    requirement.minRoll(), AffixLibraryList.percent(atRoll)).withStyle(ChatFormatting.GRAY));
        }
        if (entry != null && !entry.neverWith().isEmpty()) {
            MutableComponent names = Component.empty();
            for (int index = 0; index < entry.neverWith().size(); index++) {
                if (index > 0) names.append(", ");
                names.append(entry.neverWith().get(index));
            }
            detailLines.add(Component.translatable("gui.easyautoreforger.build.never_with", names).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private TargetBuild singleAffixBuild(AffixRequirement requirement) {
        TargetBuild single = new TargetBuild(context.categoryId(), context.rarityId());
        single.put(requirement);
        return single;
    }

    private void describeSockets() {
        detailLines.add(Component.translatable("gui.easyautoreforger.build.sockets_section").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        detailLines.add(Component.translatable("gui.easyautoreforger.build.sockets_explain").withStyle(ChatFormatting.GRAY));
        detailLines.add(Component.empty());
        if (simulation == null) return;
        int max = rules == null ? TargetBuild.MAX_SOCKETS : rules.maxSockets();
        MutableComponent distribution = Component.empty();
        boolean first = true;
        for (int sockets = 0; sockets <= max; sockets++) {
            double rate = simulation.socketRate(sockets);
            if (rate <= 0) continue;
            if (!first) distribution.append(Component.literal("  ·  ").withStyle(ChatFormatting.DARK_GRAY));
            first = false;
            distribution.append(Component.literal(String.valueOf(sockets)).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(": " + AffixLibraryList.percent(rate)).withStyle(ChatFormatting.GRAY));
        }
        detailLines.add(Component.translatable("gui.easyautoreforger.build.sockets_distribution", context.rarityName()));
        detailLines.add(distribution);
    }

    private Component oddsText() {
        if (simulation == null) return Component.empty();
        TargetBuild current = build();
        if (!current.isValid()) {
            return Component.translatable("gui.easyautoreforger.estimate.empty").withStyle(ChatFormatting.GRAY);
        }
        Component problem = Feasibility.problem(current, context);
        if (problem != null) return Component.literal("✖ ").append(problem).withStyle(ChatFormatting.RED);

        List<TargetBuild> all = buildsHere().stream().filter(TargetBuild::isValid).toList();
        OddsEstimator.Estimate estimate = OddsEstimator.estimate(context, all);
        if (estimate == null) return Component.empty();
        if (estimate.matches() == 0) {
            return Component.translatable("gui.easyautoreforger.estimate.none", estimate.samples()).withStyle(ChatFormatting.GOLD);
        }

        int considered = switch (working.choiceScope()) {
            case ANY -> 3;
            case CHEAPEST -> 1;
            case AFFORDABLE -> Math.max(1, context.affordableChoices());
        };
        long rerolls = Math.round(estimate.expectedPaidRerolls(considered));
        String chance = formatPercent(estimate.perChoice());
        MutableComponent text = all.size() > 1
            ? Component.translatable("gui.easyautoreforger.estimate.builds", all.size(), chance)
            : Component.translatable("gui.easyautoreforger.estimate.build", chance);
        if (rerolls < 1) {
            return text.append(Component.translatable("gui.easyautoreforger.estimate.quick"));
        }
        text.append(Component.translatable(rerolls == 1 ? "gui.easyautoreforger.estimate.rerolls_one"
            : "gui.easyautoreforger.estimate.rerolls", rerolls));
        if (context.rerollCost().materials() > 0) {
            text.append(Component.translatable("gui.easyautoreforger.estimate.cost",
                rerolls * context.rerollCost().materials(), context.materialName(), rerolls * context.rerollCost().sigils()));
        }
        return text;
    }

    private static String formatPercent(double chance) {
        double value = chance * 100;
        return value >= 10 ? String.format(Locale.ROOT, "%.0f%%", value) : String.format(Locale.ROOT, "%.1f%%", value);
    }

    private void refreshOverview() {
        if (overviewList == null) return;
        overviewList.clearWidgets();
        int rowWidth = overviewList.getWidth() - 10;
        List<TargetBuild> saved = working.builds().stream().filter(TargetBuild::isValid).toList();
        for (int index = 0; index < saved.size(); index++) {
            TargetBuild build = saved.get(index);
            int x = overviewList.getX() + 4;
            int y = overviewList.getY() + 4 + index * 26;
            MutableComponent label = Component.empty().append(ReforgeContext.describe(build.categoryId(), build.rarityId()))
                .append(Component.literal(": ").withStyle(ChatFormatting.DARK_GRAY)).append(build.summary());
            Button row = Button.builder(label, button -> {}).bounds(x, y, rowWidth - 28, 20)
                .tooltip(Tooltip.create(Component.translatable("gui.easyautoreforger.overview.edit_hint")))
                .build();
            Button delete = Button.builder(Component.literal("×").withStyle(ChatFormatting.RED), button -> {
                    working.builds().remove(build);
                    refreshOverview();
                })
                .bounds(x + rowWidth - 22, y, 22, 20)
                .tooltip(Tooltip.create(Component.translatable("gui.easyautoreforger.build.delete")))
                .build();
            overviewList.addWidget(row);
            overviewList.addWidget(delete);
        }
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

        boolean dirty = !normalized(working).sameAs(normalized(original));
        Component renderedTitle = dirty ? title.copy().append(Component.literal(" *").withStyle(ChatFormatting.GOLD)) : title;

        if (!builderMode()) {
            graphics.drawString(font, renderedTitle, panel.innerLeft(), panel.y() + 8, GuiTheme.TEXT, false);
            graphics.drawString(font, Component.translatable("gui.easyautoreforger.overview.hint"), panel.innerLeft(),
                panel.y() + 20, GuiTheme.MUTED, false);
            if (working.builds().stream().noneMatch(TargetBuild::isValid)) {
                graphics.drawCenteredString(font, Component.translatable("gui.easyautoreforger.overview.empty"),
                    panel.x() + panel.width() / 2, (paneTop + paneBottom) / 2, GuiTheme.MUTED);
            }
            return;
        }

        graphics.renderItem(context.input(), panel.innerLeft(), panel.y() + 6);
        graphics.drawString(font, renderedTitle, panel.innerLeft() + 20, panel.y() + 6, GuiTheme.TEXT, false);
        int tabsLeft = panel.innerRight() - (buildsHere().size() + 2) * 16 - 10;
        graphics.drawString(font, BuildList.ellipsize(font, context.describe(), tabsLeft - panel.innerLeft() - 20),
            panel.innerLeft() + 20, panel.y() + 17, GuiTheme.MUTED, false);

        // Right pane text (details / "section full"), wrapped above the pane's buttons.
        if (libraryList == null) {
            int textBottom = rollSlider != null ? rollSlider.getY() - 4 : socketSlider != null ? socketSlider.getY() - 4 : paneBottom;
            GuiTheme.section(graphics, rightX - 4, paneTop - 2, rightX + rightWidth + 2, textBottom);
            int y = paneTop + 2;
            for (Component line : detailLines) {
                if (line.getString().isEmpty()) {
                    y += 5; // spacer between groups
                    continue;
                }
                for (FormattedCharSequence wrapped : font.split(FormattedText.composite(line), rightWidth - 4)) {
                    if (y + 9 > textBottom - 2) break;
                    graphics.drawString(font, wrapped, rightX, y, GuiTheme.TEXT, false);
                    y += 10;
                }
            }
        } else if (searchBox != null && searchBox.getValue().isEmpty()) {
            graphics.drawString(font, searchHint, searchBox.getX() + 4, searchBox.getY() + 5, GuiTheme.FAINT, false);
        }
        if (libraryList != null && libraryList.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("gui.easyautoreforger.library.nothing"),
                rightX + rightWidth / 2, paneTop + 40, GuiTheme.MUTED);
        }

        Component cost = Component.translatable("gui.easyautoreforger.build.cost", context.rerollCost().materials(),
            context.materialName(), context.rerollCost().sigils(), context.rerollCost().levels());
        graphics.drawString(font, BuildList.ellipsize(font, cost, panel.innerWidth()), panel.innerLeft(), paneBottom + 4,
            GuiTheme.MUTED, false);
        List<FormattedCharSequence> odds = font.split(oddsLine, panel.innerWidth());
        for (int line = 0; line < Math.min(2, odds.size()); line++) {
            graphics.drawString(font, odds.get(line), panel.innerLeft(), paneBottom + 15 + line * 10, GuiTheme.TEXT, false);
        }
    }

    // --- saving --------------------------------------------------------------------------------

    private static ReforgeSettings normalized(ReforgeSettings settings) {
        ReforgeSettings copy = new ReforgeSettings(settings);
        copy.builds().removeIf(build -> !build.isValid());
        return copy;
    }

    private void onSave() {
        ReforgeAutomation.INSTANCE.applySettings(normalized(working));
        if (minecraft != null && minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.translatable("chat.easyautoreforger.prefix")
                .withStyle(ChatFormatting.DARK_AQUA).append(" ")
                .append(Component.translatable("gui.easyautoreforger.config.saved").withStyle(ChatFormatting.GREEN)), false);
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
