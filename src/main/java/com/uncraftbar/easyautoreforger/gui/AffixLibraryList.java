package com.uncraftbar.easyautoreforger.gui;

import com.uncraftbar.easyautoreforger.apoth.Affixes;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;

/**
 * Right pane of the builder while adding an affix: every affix of the chosen type that can roll on
 * the item in the table, with how often it shows up in a reforge choice and what it does (value at a
 * 50% roll plus Apotheosis' [min - max] range). Clicking one adds it to the build.
 */
public class AffixLibraryList extends ObjectSelectionList<AffixLibraryList.AffixRow> {
    private static final int ROW_HEIGHT = 24;

    private final Font font;
    private final Consumer<Affixes.LibraryEntry> onPick;
    @Nullable private ToDoubleFunction<ResourceLocation> rate;

    public AffixLibraryList(Minecraft minecraft, int x, int y, int width, int height, Consumer<Affixes.LibraryEntry> onPick) {
        // 1.20.1 lists take top and bottom instead of a position, and draw a dirt background unless told not to.
        super(minecraft, width, height, y, y + height, ROW_HEIGHT);
        setLeftPos(x);
        setRenderBackground(false);
        setRenderTopAndBottom(false);
        this.font = minecraft.font;
        this.onPick = onPick;
    }

    /** @param rate chance shown next to each affix (per reforge choice, or per augment reroll); null hides it */
    public void setEntries(List<Affixes.LibraryEntry> entries, @Nullable ToDoubleFunction<ResourceLocation> rate) {
        this.rate = rate;
        clearEntries();
        entries.forEach(entry -> addEntry(new AffixRow(entry)));
        setScrollAmount(0);
    }

    public boolean isEmpty() {
        return children().isEmpty();
    }

    @Override
    public int getRowWidth() {
        return width - 14;
    }

    @Override
    protected int getScrollbarPosition() {
        return getLeft() + width - 7;
    }

    /** The dark list panel with thin separator lines that 1.21 lists draw by default. */
    @Override
    protected void renderBackground(GuiGraphics graphics) {
        GuiTheme.listBackground(graphics, getLeft(), getTop(), getRight(), getBottom());
    }

    /** Thin accent frame instead of vanilla's white box with a black fill. */
    @Override
    protected void renderSelection(GuiGraphics graphics, int top, int width, int height, int outerColor, int innerColor) {
        int left = getLeft() + (this.width - width) / 2;
        int right = getLeft() + (this.width + width) / 2;
        graphics.fill(left, top - 2, right, top + height + 2, 0x2850C878);
        graphics.fill(left, top - 2, right, top - 1, GuiTheme.ACCENT);
        graphics.fill(left, top + height + 1, right, top + height + 2, GuiTheme.ACCENT);
        graphics.fill(left, top - 2, left + 1, top + height + 2, GuiTheme.ACCENT);
        graphics.fill(right - 1, top - 2, right, top + height + 2, GuiTheme.ACCENT);
    }

    static String percent(double rate) {
        double value = rate * 100;
        if (value <= 0) return "0%";
        if (value < 1) return "<1%";
        return String.format(Locale.ROOT, "%.0f%%", value);
    }

    public final class AffixRow extends ObjectSelectionList.Entry<AffixRow> {
        private final Affixes.LibraryEntry entry;

        AffixRow(Affixes.LibraryEntry entry) {
            this.entry = entry;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovering, float partialTick) {
            if (hovering) graphics.fill(left, top - 2, left + width, top + height - 2, 0x22FFFFFF);
            String rate = this.rate();
            int rateWidth = rate.isEmpty() ? 0 : font.width(rate) + 6;
            Component title = entry.name().copy().withStyle(ChatFormatting.WHITE)
                .append(Component.literal(" ").append(entry.suffix()).withStyle(ChatFormatting.DARK_GRAY));
            graphics.drawString(font, BuildList.ellipsize(font, title, width - 6 - rateWidth), left + 2, top, GuiTheme.TEXT, false);
            if (!rate.isEmpty()) {
                graphics.drawString(font, rate, left + width - 4 - font.width(rate), top, GuiTheme.ACCENT, false);
            }
            Component detail = entry.effect() != null ? entry.effect()
                : Component.literal(entry.id().getPath()).withStyle(ChatFormatting.DARK_GRAY);
            graphics.drawString(font, BuildList.ellipsize(font, detail, width - 6), left + 2, top + 10, GuiTheme.MUTED, false);
        }

        private String rate() {
            return AffixLibraryList.this.rate == null ? "" : percent(AffixLibraryList.this.rate.applyAsDouble(entry.id()));
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (button != 0) return false;
            onPick.accept(entry);
            return true;
        }

        @Override
        public Component getNarration() {
            return Component.translatable("narrator.select", entry.name());
        }
    }
}
