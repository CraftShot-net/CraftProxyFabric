package net.craftproxy.mod.client.mixin;

// Forge 1.20.1 runs client commands that are typed, but sends clicked ones (chat links) to the server.
// The links below screenshots and uploads run /craftproxy commands, so those are run here as well.
// Other mods' commands are left alone.

//? if forge {
/*import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraftforge.client.ClientCommandHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPacketListener.class)
public abstract class ForgeClickedCommandMixin {

    @Inject(method = "sendUnsignedCommand", at = @At("HEAD"), cancellable = true)
    private void craftproxy$runClientCommand(String command, CallbackInfoReturnable<Boolean> cir) {
        if (command.startsWith("craftproxy ") && ClientCommandHandler.runCommand(command)) cir.setReturnValue(true);
    }
}
*///?}
