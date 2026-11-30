package com.uncraftbar.easyautoreforger;

import com.uncraftbar.easyautoreforger.gui.BuilderScreen;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;

/** Client-only wiring. Only loaded on the client, so a dedicated server never touches client classes. */
final class ClientSetup {
    private ClientSetup() {}

    static void init(IEventBus modEventBus) {
        modEventBus.addListener(Keybindings::register);
        MinecraftForge.EVENT_BUS.register(new ClientEventHandler());
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
            () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> new BuilderScreen(parent)));
        startDevSelfTest();
    }

    /**
     * The end-to-end self test lives in a package that the release jar excludes, so it is looked
     * up reflectively and only when {@code -Deasyautoreforger.devtest} is set (Gradle dev runs).
     */
    private static void startDevSelfTest() {
        String mode = System.getProperty("easyautoreforger.devtest");
        if (mode == null || mode.isBlank()) return;
        try {
            Class.forName("com.uncraftbar.easyautoreforger.dev.DevSelfTest")
                .getMethod("start", String.class)
                .invoke(null, mode);
        } catch (ReflectiveOperationException exception) {
            EasyAutoReforgerMod.LOGGER.error("Dev self test requested but not available", exception);
        }
    }
}
