package com.uncraftbar.easyautoreforger.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** 18x18 icon button. Icons and tooltip are suppliers so a button can flip between play and stop. */
public class CustomImageButton extends AbstractButton {
    private final Supplier<ResourceLocation> textureNormal;
    private final Supplier<ResourceLocation> textureHover;
    private final Supplier<Component> tooltipText;
    private final OnPress onPress;
    private BooleanSupplier enabled = () -> true;
    private Component lastTooltip;

    public CustomImageButton(int x, int y, int width, int height,
                             Supplier<ResourceLocation> textureNormal, Supplier<ResourceLocation> textureHover,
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
    public void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        active = enabled.getAsBoolean();
        Component tooltip = tooltipText.get();
        if (!tooltip.equals(lastTooltip)) {
            lastTooltip = tooltip;
            setTooltip(Tooltip.create(tooltip));
        }

        ResourceLocation texture = isHoveredOrFocused() && active ? textureHover.get() : textureNormal.get();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        float shade = active ? 1.0F : 0.5F;
        guiGraphics.setColor(shade, shade, shade, alpha);
        guiGraphics.blit(texture, getX(), getY(), 0, 0, width, height, width, height);
        guiGraphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    @Override
    public void onPress() {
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
