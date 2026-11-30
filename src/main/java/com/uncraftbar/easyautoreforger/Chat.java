package com.uncraftbar.easyautoreforger;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** Client-only chat lines and sounds shared by the reforging and augmenting loops. */
final class Chat {
    private Chat() {}

    static void message(Component message) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        player.displayClientMessage(Component.translatable("chat.easyautoreforger.prefix")
            .withStyle(ChatFormatting.DARK_AQUA).append(" ").append(message), false);
    }

    static void error(Component message) {
        message(message.copy().withStyle(ChatFormatting.RED));
    }

    static Component bullet(Component message) {
        return Component.literal(" • ").withStyle(ChatFormatting.DARK_GRAY).append(message.copy().withStyle(ChatFormatting.GRAY));
    }

    static Component limitText(int maxRerolls) {
        return maxRerolls > 0
            ? Component.translatable("chat.easyautoreforger.limit", maxRerolls)
            : Component.translatable("chat.easyautoreforger.limit.none");
    }

    static void playSound(boolean success) {
        Minecraft.getInstance().getSoundManager().play(success
            ? SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.0F)
            : SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS, 1.0F));
    }
}
