package com.uncraftbar.easyautoreforger;

import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

/**
 * Easy Auto Reforger: client-side automation for the Apotheosis reforging table.
 * A server never needs it; on a dedicated server it loads but does nothing (Forge 1.20.1's
 * {@code @Mod} cannot be limited to the client, so the client code sits behind a dist check).
 */
@Mod(EasyAutoReforgerMod.MODID)
public class EasyAutoReforgerMod {
    public static final String MODID = "easyautoreforger";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EasyAutoReforgerMod() {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientSetup.init(FMLJavaModLoadingContext.get().getModEventBus());
        }
    }
}
