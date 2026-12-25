package net.craftproxy.mod.platform;

//? if forge && >=1.13 {
/*import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.platform.ForgeClient;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

// Forge entrypoint. A dedicated server loads this class too, so client code stays behind the check.
@Mod(CraftProxy.MOD_ID)
public final class ForgeEntrypoint {
    public ForgeEntrypoint() {
        // Only the host needs the mod: never mark a server as incompatible because one side lacks it.
        ModLoadingContext.get().registerExtensionPoint(IExtensionPoint.DisplayTest.class,
                () -> new IExtensionPoint.DisplayTest(() -> IExtensionPoint.DisplayTest.IGNORESERVERONLY, (version, fromServer) -> true));

        if (FMLEnvironment.dist == Dist.CLIENT) ForgeClient.register(FMLJavaModLoadingContext.get().getModEventBus());
    }
}
*///?}
