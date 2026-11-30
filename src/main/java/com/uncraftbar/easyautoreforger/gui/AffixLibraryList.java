package com.uncraftbar.easyautoreforger.gui;

import com.uncraftbar.easyautoreforger.apoth.Affixes;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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
    @Nullable private ToDoubleFunction<Identifier> rate;

    public AffixLibraryList(Minecraft minecraft, int x, int y, int width, int height, Consumer<Affixes.LibraryEntry> onPick) {
        super(minecraft, width, height, y, ROW_HEIGHT);
        updateSizeAndPosition(width, height, x, y);
        centerListVertically = false;
        this.font = minecraft.font;
        this.onPick = onPick;
    }

    /** @param rate chance shown next to each affix (per reforge choice, or per augment reroll); null hides it */
    public void setEntries(List<Affixes.LibraryEntry> entries, @Nullable ToDoubleFunction<Identifier> rate) {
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
    protected int scrollBarX() {
        return getX() + width - 7;
    }

    /** Thin accent frame instead of vanilla's white box with a black fill. */
    @Override
    protected void extractSelection(GuiGraphicsExtractor graphics, AffixRow entry, int outlineColor) {
        BuildList.selectionFrame(graphics, entry.getX(), entry.getY(), entry.getX() + entry.getWidth(), entry.getY() + entry.getHeight());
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
        public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovering, float partialTick) {
            int left = getContentX();
            int top = getContentY();
            int width = getContentWidth();
            int height = getContentHeight();
            if (hovering) graphics.fill(left, top - 2, left + width, top + height - 2, 0x22FFFFFF);
            String rate = this.rate();
            int rateWidth = rate.isEmpty() ? 0 : font.width(rate) + 6;
            Component title = entry.name().copy().withStyle(ChatFormatting.WHITE)
                .append(Component.literal(" ").append(entry.suffix()).withStyle(ChatFormatting.DARK_GRAY));
            graphics.text(font, BuildList.ellipsize(font, title, width - 6 - rateWidth), left + 2, top, GuiTheme.TEXT, false);
            if (!rate.isEmpty()) {
                graphics.text(font, rate, left + width - 4 - font.width(rate), top, GuiTheme.ACCENT, false);
            }
            Component detail = entry.effect() != null ? entry.effect()
                : Component.literal(entry.id().getPath()).withStyle(ChatFormatting.DARK_GRAY);
            graphics.text(font, BuildList.ellipsize(font, detail, width - 6), left + 2, top + 10, GuiTheme.MUTED, false);
        }

        private String rate() {
            return AffixLibraryList.this.rate == null ? "" : percent(AffixLibraryList.this.rate.applyAsDouble(entry.id()));
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (event.button() != 0) return false;
            onPick.accept(entry);
            return true;
        }

        @Override
        public Component getNarration() {
            return Component.translatable("narrator.select", entry.name());
        }
    }
}
