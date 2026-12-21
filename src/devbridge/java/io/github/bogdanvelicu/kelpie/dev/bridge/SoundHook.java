package io.github.bogdanvelicu.kelpie.dev.bridge;

import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.SoundManager;

/** Feeds every played sound into {@link EventLog} via vanilla's sound-listener hook (the subtitle one). */
final class SoundHook {
    private SoundHook() {
    }

    static void install(SoundManager manager) {
        //? if >=26.4 {
        SoundEventListener l = (sound, events, range, playing) -> EventLog.onSound(sound);
        //?} else {
        /*SoundEventListener l = (sound, events, range) -> EventLog.onSound(sound);
        *///?}
        manager.addListener(l);
    }
}
