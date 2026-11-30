package com.uncraftbar.easyautoreforger.filter;

import net.minecraft.network.chat.Component;

import java.util.Locale;

/** Which of the three reforge choices may count as a match. Every reroll still pays for the cheapest choice. */
public enum ChoiceScope {
    /** Any of the three choices, even if taking it needs more materials than are in the table. */
    ANY,
    /** Only choices the player can take right now. */
    AFFORDABLE,
    /** Only the first (cheapest) choice. */
    CHEAPEST;

    public Component label() {
        return Component.translatable("gui.easyautoreforger.scope." + name().toLowerCase(Locale.ROOT));
    }

    public Component tooltip() {
        return Component.translatable("gui.easyautoreforger.scope." + name().toLowerCase(Locale.ROOT) + ".tooltip");
    }

    public static ChoiceScope parse(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ignored) {
            return ANY;
        }
    }
}
