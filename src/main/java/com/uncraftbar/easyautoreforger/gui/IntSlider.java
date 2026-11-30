package com.uncraftbar.easyautoreforger.gui;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Vanilla slider over a whole-number range, with a label built from the current value. */
public class IntSlider extends AbstractSliderButton {
    private final int min;
    private final int max;
    private final IntFunction<Component> label;
    private final IntConsumer onChange;
    private int current;

    public IntSlider(int x, int y, int width, int height, int min, int max, int value,
                     IntFunction<Component> label, IntConsumer onChange) {
        super(x, y, width, height, Component.empty(), 0);
        this.min = min;
        this.max = Math.max(min + 1, max);
        this.label = label;
        this.onChange = onChange;
        setIntValue(value);
    }

    public int intValue() {
        return current;
    }

    public void setIntValue(int value) {
        current = Mth.clamp(value, min, max);
        this.value = (current - min) / (double) (max - min);
        updateMessage();
    }

    @Override
    protected void updateMessage() {
        setMessage(label.apply(current));
    }

    @Override
    protected void applyValue() {
        int next = (int) Math.round(min + value * (max - min));
        if (next != current) {
            current = next;
            onChange.accept(current);
        }
    }
}
