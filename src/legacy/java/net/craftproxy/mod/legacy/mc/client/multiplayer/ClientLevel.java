package net.craftproxy.mod.legacy.mc.client.multiplayer;

import net.minecraft.client.multiplayer.WorldClient;

public record ClientLevel(WorldClient world) {
    /** Leaves the world like the "Disconnect" button. */
    public void disconnect() {
        world.sendQuittingDisconnectingPacket();
        net.minecraft.client.Minecraft.getMinecraft().loadWorld(null);
    }
}
