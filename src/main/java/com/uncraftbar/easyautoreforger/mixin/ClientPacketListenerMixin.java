package com.uncraftbar.easyautoreforger.mixin;

import com.uncraftbar.easyautoreforger.AugmentAutomation;
import com.uncraftbar.easyautoreforger.ReforgeAutomation;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    /**
     * TAIL runs only on the main thread, after vanilla applied every slot and the cursor item
     * (the first, off-thread call returns early via ensureRunningOnSameThread).
     */
    @Inject(method = "handleContainerContent", at = @At("TAIL"))
    private void easyAutoReforger$afterContainerContent(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        ReforgeAutomation.INSTANCE.onContainerContent(packet.getContainerId());
        AugmentAutomation.INSTANCE.onContainerContent(packet.getContainerId());
    }
}
