package net.craftproxy.mod.legacy.mc.sounds;

import net.craftproxy.mod.legacy.mc.core.Holder;

public final class SoundEvents {
    public static final Holder<SoundEvent> UI_BUTTON_CLICK = new Holder<>(new SoundEvent("gui.button.press"));
    public static final Holder<SoundEvent> NOTE_BLOCK_PLING = new Holder<>(new SoundEvent("note.pling"));
    public static final Holder<SoundEvent> NOTE_BLOCK_BELL = new Holder<>(new SoundEvent("note.pling"));

    private SoundEvents() {
    }
}
