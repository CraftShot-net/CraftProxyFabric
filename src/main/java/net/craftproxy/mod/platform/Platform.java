package net.craftproxy.mod.platform;

import net.craftproxy.mod.CraftProxy;
//? if fabric {
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
//?}
//? if neoforge {
/*import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
*///?}
//? if forge {
/*import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;
*///?}

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.List;

/** What the mod needs to know from its mod loader. Events are in the {@code client.platform} package. */
public final class Platform {
    /** Loader name as Modrinth spells it. */
    //? if fabric {
    public static final String LOADER = "fabric";
    //?} else if neoforge {
    //public static final String LOADER = "neoforge";
    //?} else {
    //public static final String LOADER = "forge";
    //?}

    private Platform() {
    }

    public static Path configDir() {
        //? if fabric {
        return FabricLoader.getInstance().getConfigDir();
        //?} else {
        //return FMLPaths.CONFIGDIR.get();
        //?}
    }

    public static boolean isModLoaded(String modId) {
        //? if fabric {
        return FabricLoader.getInstance().isModLoaded(modId);
        //?} else {
        //return ModList.get().isLoaded(modId);
        //?}
    }

    public static boolean isDevelopment() {
        //? if fabric {
        return FabricLoader.getInstance().isDevelopmentEnvironment();
        //?} else {
        //return !FMLLoader.isProduction();
        //?}
    }

    /** Version of a loaded mod (or {@code minecraft}), or {@code null} when it is not loaded. */
    public static String versionOf(String modId) {
        //? if fabric {
        return FabricLoader.getInstance().getModContainer(modId)
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse(null);
        //?} else {
        /*return ModList.get().getModContainerById(modId)
                .map(container -> container.getModInfo().getVersion().toString())
                .orElse(null);
        *///?}
    }

    /** The file this mod was loaded from, or {@code null} when it is nested in another jar, e.g. a modpack bundle. */
    public static Path ownFile() {
        //? if fabric {
        ModContainer mod = FabricLoader.getInstance().getModContainer(CraftProxy.MOD_ID).orElse(null);
        if (mod == null) return null;
        ModOrigin origin = mod.getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH) return null;
        List<Path> paths = origin.getPaths();
        Path file = paths.size() == 1 ? paths.get(0) : null;
        //?} else {
        /*var info = ModList.get().getModFileById(CraftProxy.MOD_ID);
        Path file = info == null ? null : info.getFile().getFilePath();
        *///?}
        if (file == null || file.getFileSystem() != FileSystems.getDefault()) return null;
        return file.toAbsolutePath();
    }
}
