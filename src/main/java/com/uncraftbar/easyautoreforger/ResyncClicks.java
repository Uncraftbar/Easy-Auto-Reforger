package com.uncraftbar.easyautoreforger;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/**
 * Sends container clicks that the server always answers with a full container resync.
 *
 * <p>Vanilla clicks carry the client's container "state id". When it differs from the server's,
 * the server still performs the click, then calls {@code broadcastFullState()} and sends every
 * slot plus the cursor in one {@code ClientboundContainerSetContentPacket}. Real state ids are
 * 0..32767, so -1 always differs: each click gets exactly one full resync, which serves as the
 * acknowledgement (see {@code ClientPacketListenerMixin}).</p>
 *
 * <p>The click is deliberately not predicted on the client. Apotheosis computes the reforge
 * choices on both sides, but the client uses its own seed, so a predicted click would briefly
 * show three wrong choices. Without prediction the screen only ever shows server results.</p>
 *
 * <p>Version notes: this is the 26.1 form. Since 1.21.5 the packet is a record that carries hashes of the
 * claimed slots and cursor ({@code HashedStack}) instead of item stacks, with a short slot and a byte
 * button; {@code ClickType} is called {@code ContainerInput}. The server-side handling is unchanged.</p>
 */
public final class ResyncClicks {
    private static final int FORCE_FULL_RESYNC_STATE_ID = -1;

    /** A click outside the window with button 2: matches no click handler, so the server only resyncs. */
    public static final int NO_OP_SLOT = -999;
    public static final int NO_OP_BUTTON = 2;

    private ResyncClicks() {}

    /** A click the server answers with a full resync. Returns false if there is no connection to send on. */
    public static boolean send(int containerId, int slot, int button, ContainerInput input, ItemStack carried) {
        return sendWithStateId(containerId, FORCE_FULL_RESYNC_STATE_ID, slot, button, input, carried);
    }

    /**
     * A click with the given state id and no client prediction. With the menu's current state id the
     * server only sends slot updates for what changed (cheaper than a full resync).
     */
    public static boolean sendWithStateId(int containerId, int stateId, int slot, int button, ContainerInput input, ItemStack carried) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return false;
        // The cursor the client claims to hold after the click; no slots are claimed to have changed.
        HashedStack claimedCarried = carried.isEmpty() ? HashedStack.EMPTY
            : HashedStack.create(carried, connection.decoratedHashOpsGenenerator());
        connection.send(new ServerboundContainerClickPacket(containerId, stateId, (short) slot, (byte) button,
            input, new Int2ObjectOpenHashMap<>(), claimedCarried));
        return true;
    }

    /** A menu button (the augmenting table's reroll). The server does not answer it by itself. */
    public static boolean sendButton(int containerId, int buttonId) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return false;
        connection.send(new ServerboundContainerButtonClickPacket(containerId, buttonId));
        return true;
    }

    public static boolean requestResync(int containerId, ItemStack carried) {
        return send(containerId, NO_OP_SLOT, NO_OP_BUTTON, ContainerInput.PICKUP, carried);
    }
}
