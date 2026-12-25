package net.craftproxy.mod.legacy.mc.resources;

/** Minecraft's own resource location with the method names of newer versions. */
public class ResourceLocation extends net.minecraft.util.ResourceLocation {
    public ResourceLocation(String namespace, String path) {
        super(namespace, path);
    }

    public ResourceLocation(String location) {
        super(location);
    }

    public static ResourceLocation of(net.minecraft.util.ResourceLocation location) {
        if (location == null) return null;
        if (location instanceof ResourceLocation own) return own;
        return new ResourceLocation(location.getResourceDomain(), location.getResourcePath());
    }

    public String getNamespace() {
        return getResourceDomain();
    }

    public String getPath() {
        return getResourcePath();
    }
}
