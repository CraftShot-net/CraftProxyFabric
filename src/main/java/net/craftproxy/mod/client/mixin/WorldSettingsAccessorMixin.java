package net.craftproxy.mod.client.mixin;

// Before 26.2 a world's "allow commands" could only be chosen when creating it.

//? if >=1.13 && <26.2 {
/*import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PrimaryLevelData.class)
public interface WorldSettingsAccessorMixin {
    @Accessor("settings")
    LevelSettings craftproxy$getSettings();

    @Accessor("settings")
    void craftproxy$setSettings(LevelSettings settings);
}
*///?}
