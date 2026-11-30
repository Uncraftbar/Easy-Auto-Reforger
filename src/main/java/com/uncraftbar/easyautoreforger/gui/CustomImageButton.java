package com.uncraftbar.easyautoreforger.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** 18x18 icon button. Icons and tooltip are suppliers so a button can flip between play and stop. */
public class CustomImageButton extends AbstractButton {
    private final Supplier<Identifier> textureNormal;
    private final Supplier<Identifier> textureHover;
    private final Supplier<Component> tooltipText;
    private final OnPress onPress;
    private BooleanSupplier enabled = () -> true;
    private Component lastTooltip;

    public CustomImageButton(int x, int y, int width, int height,
                             Supplier<Identifier> textureNormal, Supplier<Identifier> textureHover,
                             Supplier<Component> tooltipText, OnPress onPress) {
        super(x, y, width, height, Component.empty());
        this.textureNormal = textureNormal;
        this.textureHover = textureHover;
        this.tooltipText = tooltipText;
        this.onPress = onPress;
    }

    /** Re-evaluated every frame; a disabled button is drawn darker and ignores clicks. */
    public CustomImageButton enabledWhen(BooleanSupplier enabled) {
        this.enabled = enabled;
        return this;
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        active = enabled.getAsBoolean();
        Component tooltip = tooltipText.get();
        if (!tooltip.equals(lastTooltip)) {
            lastTooltip = tooltip;
            setTooltip(Tooltip.create(tooltip));
        }

        Identifier texture = isHoveredOrFocused() && active ? textureHover.get() : textureNormal.get();
        float shade = active ? 1.0F : 0.5F;
        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, getX(), getY(), 0.0F, 0.0F, width, height, width, height,
            ARGB.colorFromFloat(alpha, shade, shade, shade));
    }

    @Override
    public void onPress(InputWithModifiers input) {
        active = enabled.getAsBoolean();
        if (active) onPress.onPress(this);
    }

    @Override
    public void playDownSound(SoundManager handler) {
        if (active) handler.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {
        defaultButtonNarrationText(narrationElementOutput);
    }

    @FunctionalInterface
    public interface OnPress {
        void onPress(CustomImageButton button);
    }
}
