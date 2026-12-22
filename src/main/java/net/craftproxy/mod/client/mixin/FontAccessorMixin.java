package net.craftproxy.mod.client.mixin;

import net.minecraft.client.gui.Font;
//? if <1.21.9 {
/*import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.Identifier;
*///?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

//? if <1.21.9 {
/*import java.util.function.Function;
*///?}

/** Glyph lookup of Minecraft's font, which {@code UiFont} passes on to. */
@Mixin(Font.class)
public interface FontAccessorMixin {
    //? if >=1.21.9 {
    @Accessor("provider")
    Font.Provider craftproxy$provider();
    //?} else {
    /*@Accessor("fonts")
    Function<Identifier, FontSet> craftproxy$fonts();
    *///?}
}
