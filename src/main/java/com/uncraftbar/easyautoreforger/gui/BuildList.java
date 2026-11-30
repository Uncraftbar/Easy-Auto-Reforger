package com.uncraftbar.easyautoreforger.gui;

import com.uncraftbar.easyautoreforger.apoth.Affixes;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Left pane of the builder: the target item laid out the way the rarity rolls it. One section per
 * affix type ("Stat 2 / 4"), the affixes picked for it, an "add" row while there is room, and sockets.
 */
public class BuildList extends ObjectSelectionList<BuildList.Row> {
    private static final int ROW_HEIGHT = 22;

    /** What the right-hand pane shows. */
    public sealed interface Focus permits AddAffix, EditAffix, EditSockets, ReplaceAffix {}

    /** Pick a new affix of this type from the library. */
    public record AddAffix(String type) implements Focus {}

    /** Adjust or remove a chosen affix. */
    public record EditAffix(ResourceLocation id) implements Focus {}

    public record EditSockets() implements Focus {}

    /** Augmenting: the affix on the item that gets rerolled. */
    public record ReplaceAffix(ResourceLocation id) implements Focus {}

    private final Font font;
    private final Consumer<Focus> onSelect;

    public BuildList(Minecraft minecraft, int x, int y, int width, int height, Consumer<Focus> onSelect) {
        // 1.20.1 lists take top and bottom instead of a position, and draw a dirt background unless told not to.
        super(minecraft, width, height, y, y + height, ROW_HEIGHT);
        setLeftPos(x);
        setRenderBackground(false);
        setRenderTopAndBottom(false);
        this.font = minecraft.font;
        this.onSelect = onSelect;
    }

    /** Replaces the rows and selects the row for {@code focus} without calling back. */
    public void setRows(List<Row> rows, @Nullable Focus focus) {
        double scroll = getScrollAmount();
        clearEntries();
        Row selected = null;
        for (Row row : rows) {
            addEntry(row);
            if (focus != null && Objects.equals(row.focus(), focus)) selected = row;
        }
        super.setSelected(selected);
        setScrollAmount(scroll);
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

    @Override
    public void setSelected(@Nullable Row row) {
        if (row == null || row.focus() == null) return;
        super.setSelected(row);
        onSelect.accept(row.focus());
    }

    static FormattedCharSequence ellipsize(Font font, Component text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text.getVisualOrderText();
        FormattedText cut = font.substrByWidth(text, Math.max(0, maxWidth - font.width("…")));
        return Language.getInstance().getVisualOrder(FormattedText.composite(cut, Component.literal("…")));
    }

    public abstract static class Row extends ObjectSelectionList.Entry<Row> {
        /** Null for rows that cannot be selected (section headers). */
        @Nullable
        abstract Focus focus();

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            return focus() != null;
        }
    }

    public Row section(Component title, @Nullable String count) {
        return new SectionRow(title, count);
    }

    public Row chosen(ResourceLocation id, Component status, @Nullable Component effect) {
        return new ChosenRow(id, status, effect, new EditAffix(id));
    }

    public Row chosen(ResourceLocation id, Component status, @Nullable Component effect, Focus focus) {
        return new ChosenRow(id, status, effect, focus);
    }

    public Row add(String type) {
        return new AddRow(type, Component.translatable("gui.easyautoreforger.build.add", Affixes.typeName(type)));
    }

    public Row add(String type, Component label) {
        return new AddRow(type, label);
    }

    public Row sockets(Component line, Component hint) {
        return new SocketsRow(line, hint);
    }

    private final class SectionRow extends Row {
        private final Component title;
        @Nullable private final String count;

        SectionRow(Component title, @Nullable String count) {
            this.title = title.copy().withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD);
            this.count = count;
        }

        @Override
        Focus focus() {
            return null;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovering, float partialTick) {
            int countWidth = count == null ? 0 : font.width(count) + 8;
            graphics.drawString(font, ellipsize(font, title, width - 6 - countWidth), left + 2, top + 9, GuiTheme.TEXT, false);
            if (count != null) {
                graphics.drawString(font, count, left + width - 4 - font.width(count), top + 9, GuiTheme.MUTED, false);
            }
            graphics.fill(left + 2, top + 19, left + width - 4, top + 20, 0x50FFFFFF);
        }

        @Override
        public Component getNarration() {
            return title;
        }
    }

    private final class ChosenRow extends Row {
        private final ResourceLocation id;
        private final Component status;
        @Nullable private final Component effect;
        private final Focus focus;

        ChosenRow(ResourceLocation id, Component status, @Nullable Component effect, Focus focus) {
            this.id = id;
            this.status = status;
            this.effect = effect;
            this.focus = focus;
        }

        @Override
        Focus focus() {
            return focus;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovering, float partialTick) {
            if (hovering) graphics.fill(left, top - 1, left + width, top + height - 1, 0x18FFFFFF);
            int statusWidth = font.width(status) + 6;
            graphics.drawString(font, ellipsize(font, Affixes.displayName(id), width - 6 - statusWidth), left + 2, top + 1,
                0xFFFFFFFF, false);
            graphics.drawString(font, status, left + width - 4 - font.width(status), top + 1, GuiTheme.WARNING, false);
            if (effect != null) {
                graphics.drawString(font, ellipsize(font, effect, width - 6), left + 2, top + 11, GuiTheme.MUTED, false);
            }
        }

        @Override
        public Component getNarration() {
            return Affixes.displayName(id);
        }
    }

    private final class AddRow extends Row {
        private final String type;
        private final Component label;

        AddRow(String type, Component label) {
            this.type = type;
            this.label = label;
        }

        @Override
        Focus focus() {
            return new AddAffix(type);
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovering, float partialTick) {
            if (hovering) graphics.fill(left, top - 1, left + width, top + height - 1, 0x18FFFFFF);
            graphics.drawString(font, label, left + 2, top + 6, GuiTheme.ACCENT, false);
        }

        @Override
        public Component getNarration() {
            return label;
        }
    }

    private final class SocketsRow extends Row {
        private final Component line;
        private final Component hint;

        SocketsRow(Component line, Component hint) {
            this.line = line;
            this.hint = hint;
        }

        @Override
        Focus focus() {
            return new EditSockets();
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovering, float partialTick) {
            if (hovering) graphics.fill(left, top - 1, left + width, top + height - 1, 0x18FFFFFF);
            graphics.drawString(font, ellipsize(font, line, width - 6), left + 2, top + 1, 0xFFFFFFFF, false);
            graphics.drawString(font, ellipsize(font, hint, width - 6), left + 2, top + 11, GuiTheme.MUTED, false);
        }

        @Override
        public Component getNarration() {
            return line;
        }
    }
}
