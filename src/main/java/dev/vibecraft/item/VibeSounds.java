package dev.vibecraft.item;

import dev.vibecraft.mod.VibeCraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Our own sound events with subtitles. sounds.json builds them from the game's samples at other pitches. */
public final class VibeSounds {
    static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, VibeCraft.MOD_ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> MODE_ON = sound("mode_on"), MODE_OFF = sound("mode_off"), SLASH = sound("slash"), BEAM = sound("beam"), BOLT = sound("bolt"),
            TELEPORT = sound("teleport"), PULSE = sound("pulse"), GRAB = sound("grab"), BARRIER = sound("barrier"), FORGE = sound("forge"), WAYPOINT = sound("waypoint");

    private VibeSounds() {}

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String name) { return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, name))); }
}
