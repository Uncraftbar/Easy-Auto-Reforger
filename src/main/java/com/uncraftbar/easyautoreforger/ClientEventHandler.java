package com.uncraftbar.easyautoreforger;

import com.mojang.blaze3d.platform.InputConstants;
import com.uncraftbar.easyautoreforger.apoth.AugmentTable;
import com.uncraftbar.easyautoreforger.apoth.ReforgeSimulation;
import com.uncraftbar.easyautoreforger.apoth.ReforgeTable;
import com.uncraftbar.easyautoreforger.config.ClientConfig;
import com.uncraftbar.easyautoreforger.gui.AugmentScreen;
import com.uncraftbar.easyautoreforger.gui.BuilderScreen;
import com.uncraftbar.easyautoreforger.gui.CustomImageButton;
import com.uncraftbar.easyautoreforger.gui.GuiTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.Slot;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** Adds the ⚙/▶ buttons to the reforging table, draws match highlights, and guards input while running. */
public final class ClientEventHandler {
    private static final Identifier CONFIG_ICON = icon("config_button");
    private static final Identifier CONFIG_ICON_HOVER = icon("config_button_highlighted");
    private static final Identifier PLAY_ICON = icon("play_button");
    private static final Identifier PLAY_ICON_HOVER = icon("play_button_highlighted");
    private static final Identifier STOP_ICON = icon("stop_button");
    private static final Identifier STOP_ICON_HOVER = icon("stop_button_highlighted");

    private static final int BUTTON_SIZE = 18;
    private static final int BUTTON_GAP = 2;
    private static final int EDGE_PADDING = 6;
    private static final int HIGHLIGHT = 0x50C878;

    private final ReforgeAutomation automation = ReforgeAutomation.INSTANCE;
    @Nullable private CustomImageButton configButton;
    @Nullable private CustomImageButton toggleButton;

    private static Identifier icon(String name) {
        return Identifier.fromNamespaceAndPath(EasyAutoReforgerMod.MODID, "gui/" + name + ".png");
    }

    @SubscribeEvent
    public void onScreenInit(ScreenEvent.Init.Post event) {
        configButton = null;
        toggleButton = null;
        AugmentTable augment = AugmentTable.of(event.getScreen());
        if (augment != null) {
            addAugmentButtons(event, augment);
            return;
        }
        ReforgeTable table = ReforgeTable.of(event.getScreen());
        if (table == null) return;

        ClientConfig.Config config = ClientConfig.load();
        ClientConfig.ButtonLocation location = config.parsedButtonLocation();
        if (location == ClientConfig.ButtonLocation.NONE) return;

        // Both top corners of the reforge texture are plain background.
        int x = location == ClientConfig.ButtonLocation.TOP_LEFT
            ? table.guiLeft() + EDGE_PADDING
            : table.guiLeft() + table.guiWidth() - EDGE_PADDING - BUTTON_SIZE;
        x += config.buttonOffsetX;
        // The reforge GUI is 266 px tall; on short windows its top is off-screen, so keep the buttons visible.
        int y = Math.max(2, table.guiTop() + EDGE_PADDING) + config.buttonOffsetY;

        Minecraft minecraft = Minecraft.getInstance();
        configButton = new CustomImageButton(x, y, BUTTON_SIZE, BUTTON_SIZE,
            () -> CONFIG_ICON, () -> CONFIG_ICON_HOVER,
            () -> Component.translatable(automation.isRunning()
                ? "gui.easyautoreforger.button.config_running" : "gui.easyautoreforger.button.config"),
            button -> minecraft.setScreen(new BuilderScreen(minecraft.screen)))
            .enabledWhen(() -> !automation.isRunning());
        toggleButton = new CustomImageButton(x, y + BUTTON_SIZE + BUTTON_GAP, BUTTON_SIZE, BUTTON_SIZE,
            () -> automation.isRunning() ? STOP_ICON : PLAY_ICON,
            () -> automation.isRunning() ? STOP_ICON_HOVER : PLAY_ICON_HOVER,
            () -> Component.translatable(automation.isRunning()
                ? "gui.easyautoreforger.button.stop" : "gui.easyautoreforger.button.start"),
            button -> automation.toggle());
        event.addListener(configButton);
        event.addListener(toggleButton);
    }

    /**
     * Augmenting table: the free strip at the bottom left, next to Apotheosis' Upgrade/Reroll buttons.
     * The rest of its top half is the item, sigils, affix list and description.
     */
    private void addAugmentButtons(ScreenEvent.Init.Post event, AugmentTable table) {
        ClientConfig.Config config = ClientConfig.load();
        if (config.parsedButtonLocation() == ClientConfig.ButtonLocation.NONE) return;
        int x = table.guiLeft() + 7 + config.buttonOffsetX;
        int y = table.guiTop() + 109 + config.buttonOffsetY;
        AugmentAutomation augment = AugmentAutomation.INSTANCE;
        Minecraft minecraft = Minecraft.getInstance();
        configButton = new CustomImageButton(x, y, BUTTON_SIZE, BUTTON_SIZE,
            () -> CONFIG_ICON, () -> CONFIG_ICON_HOVER,
            () -> Component.translatable(augment.isRunning()
                ? "gui.easyautoreforger.button.config_running" : "gui.easyautoreforger.button.augment_config"),
            button -> minecraft.setScreen(new AugmentScreen(minecraft.screen)))
            .enabledWhen(() -> !augment.isRunning());
        toggleButton = new CustomImageButton(x + BUTTON_SIZE + BUTTON_GAP, y, BUTTON_SIZE, BUTTON_SIZE,
            () -> augment.isRunning() ? STOP_ICON : PLAY_ICON,
            () -> augment.isRunning() ? STOP_ICON_HOVER : PLAY_ICON_HOVER,
            () -> Component.translatable(augment.isRunning()
                ? "gui.easyautoreforger.button.augment_stop" : "gui.easyautoreforger.button.augment_start"),
            button -> augment.toggle());
        event.addListener(configButton);
        event.addListener(toggleButton);
    }

    /**
     * Runs inside the container's translated pose, so coordinates are relative to the GUI's top-left corner.
     * NeoForge deprecated this event in 26.1.2 for {@code ScreenEvent.Render.Foreground}, which only exists in
     * later 26.1.2 builds; this one is still fired by every 26.1.2 build, so it keeps older NeoForge working.
     */
    @SuppressWarnings("removal")
    @SubscribeEvent
    public void onContainerForeground(ContainerScreenEvent.Render.Foreground event) {
        AugmentTable augment = AugmentTable.of(event.getContainerScreen());
        if (augment != null) {
            drawStatus(event.getGuiGraphics(), AugmentAutomation.INSTANCE.statusLine(), AugmentAutomation.INSTANCE.isRunning(),
                augment.guiTop(), augment.guiWidth());
            return;
        }
        ReforgeTable table = ReforgeTable.of(event.getContainerScreen());
        if (table == null) return;
        GuiGraphicsExtractor graphics = event.getGuiGraphics();
        Minecraft minecraft = Minecraft.getInstance();

        float pulse = 0.8F + 0.2F * Mth.sin((minecraft.level == null ? 0 : minecraft.level.getGameTime()) * 0.3F);
        int frameColor = ((int) (pulse * 255) << 24) | HIGHLIGHT;
        for (int index = 0; index < ReforgeTable.CHOICE_COUNT; index++) {
            if (!automation.isHighlighted(table, index)) continue;
            Slot slot = table.choiceSlot(index);
            graphics.fill(slot.x - 1, slot.y - 1, slot.x + 17, slot.y + 17, 0x5550C878);
            outline(graphics, slot.x - 4, slot.y - 4, slot.x + 20, slot.y + 20, frameColor);
            outline(graphics, slot.x - 3, slot.y - 3, slot.x + 19, slot.y + 19, frameColor);
        }

        drawStatus(graphics, automation.statusLine(), automation.isRunning(), table.guiTop(), table.guiWidth());
    }

    /** Status line just above the GUI, but never above the top of the screen (GUI-relative coordinates). */
    private static void drawStatus(GuiGraphicsExtractor graphics, @Nullable Component status, boolean running, int guiTop, int guiWidth) {
        if (status == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        int textY = Math.max(3, guiTop - 11) - guiTop;
        int textWidth = minecraft.font.width(status);
        int textX = (guiWidth - textWidth) / 2;
        graphics.fill(textX - 3, textY - 2, textX + textWidth + 3, textY + 10, 0xB0000000);
        graphics.text(minecraft.font, status, textX, textY, running ? GuiTheme.WARNING : GuiTheme.TEXT, false);
    }

    private static void outline(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom, int color) {
        graphics.fill(left, top, right, top + 1, color);
        graphics.fill(left, bottom - 1, right, bottom, color);
        graphics.fill(left, top, left + 1, bottom, color);
        graphics.fill(right - 1, top, right, bottom, color);
    }

    private boolean runningHere(@Nullable net.minecraft.client.gui.screens.Screen screen) {
        return (automation.isRunning() && ReforgeTable.isReforgingScreen(screen))
            || (AugmentAutomation.INSTANCE.isRunning() && AugmentTable.isAugmentingScreen(screen));
    }

    /** While a loop runs, clicks other than our two buttons would race the loop's own clicks. */
    @SubscribeEvent
    public void onMouseClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!runningHere(event.getScreen())) return;
        double mouseX = event.getMouseX();
        double mouseY = event.getMouseY();
        if (toggleButton != null && toggleButton.isMouseOver(mouseX, mouseY)) return;
        if (configButton != null && configButton.isMouseOver(mouseX, mouseY)) return;
        event.setCanceled(true);
    }

    /**
     * LOW priority so a mod that already consumed the key (for example a focused search field) wins.
     * While running, swallow keys that would move items (hotbar swaps, drop); Escape and the
     * inventory key still close the table, which stops the loop.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        boolean reforging = ReforgeTable.isReforgingScreen(event.getScreen());
        boolean augmenting = AugmentTable.isAugmentingScreen(event.getScreen());
        if (!reforging && !augmenting) return;
        InputConstants.Key key = InputConstants.getKey(event.getKeyEvent());
        if (Keybindings.TOGGLE.isActiveAndMatches(key)) {
            if (reforging) {
                automation.toggle();
            } else {
                AugmentAutomation.INSTANCE.toggle();
            }
            event.setCanceled(true);
            return;
        }
        if (!runningHere(event.getScreen())) return;
        if (event.getKeyCode() == GLFW.GLFW_KEY_ESCAPE) return;
        if (Minecraft.getInstance().options.keyInventory.isActiveAndMatches(key)) return;
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ReforgeSimulation.clearCache();
    }

    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post event) {
        automation.clientTick();
        AugmentAutomation.INSTANCE.clientTick();
        Minecraft minecraft = Minecraft.getInstance();
        while (Keybindings.OPEN_CONFIG.consumeClick()) {
            if (minecraft.screen == null && minecraft.player != null) {
                minecraft.setScreen(new BuilderScreen(null));
            }
        }
    }
}
