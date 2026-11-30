package com.uncraftbar.easyautoreforger;

import com.mojang.logging.LogUtils;
import com.uncraftbar.easyautoreforger.gui.BuilderScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Easy Auto Reforger: client-side automation for the Apotheosis reforging table.
 * Loaded on the client only; a server never needs it.
 */
@Mod(value = EasyAutoReforgerMod.MODID, dist = Dist.CLIENT)
public class EasyAutoReforgerMod {
    public static final String MODID = "easyautoreforger";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EasyAutoReforgerMod(IEventBus modEventBus, ModContainer container) {
        modEventBus.addListener(Keybindings::register);
        NeoForge.EVENT_BUS.register(new ClientEventHandler());
        container.registerExtensionPoint(IConfigScreenFactory.class, (modContainer, parent) -> new BuilderScreen(parent));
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
            LOGGER.error("Dev self test requested but not available", exception);
        }
    }
}
