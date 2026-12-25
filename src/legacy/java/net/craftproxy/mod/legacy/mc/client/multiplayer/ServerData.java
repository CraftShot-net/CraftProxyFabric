package net.craftproxy.mod.legacy.mc.client.multiplayer;

public final class ServerData {
    public final String name;
    public final String ip;

    public ServerData(String name, String ip, boolean lan) {
        this.name = name;
        this.ip = ip;
    }
}
