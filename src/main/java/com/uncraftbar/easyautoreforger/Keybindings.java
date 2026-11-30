package com.uncraftbar.easyautoreforger;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

public final class Keybindings {
    /** Shown as {@code key.category.easyautoreforger.auto_reforger} in the controls screen. */
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
        Identifier.fromNamespaceAndPath(EasyAutoReforgerMod.MODID, "auto_reforger"));

    /** Start/stop inside the reforging table (same default key as Easy Auto Cycler, different screen). */
    public static final KeyMapping TOGGLE = new KeyMapping("key.easyautoreforger.toggle",
        KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY);

    /** Opens the filter screen from anywhere in game. Unbound by default; the table has a ⚙ button. */
    public static final KeyMapping OPEN_CONFIG = new KeyMapping("key.easyautoreforger.open_config",
        KeyConflictContext.IN_GAME, InputConstants.UNKNOWN, CATEGORY);

    private Keybindings() {}

    static void register(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE);
        event.register(OPEN_CONFIG);
    }
}
