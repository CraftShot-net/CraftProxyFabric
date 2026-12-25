package net.craftproxy.mod.legacy.mc.client.multiplayer.resolver;

public record ServerAddress(String address) {
    public static ServerAddress parseString(String address) {
        return new ServerAddress(address);
    }
}
