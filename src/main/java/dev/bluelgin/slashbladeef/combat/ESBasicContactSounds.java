package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Sound assets only; Epic Fight remains the sole playback authority. */
public final class ESBasicContactSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, SlashBladeEpicFightBridge.MOD_ID);
    private static final RegistryObject<SoundEvent> LIGHT = add("basic.contact_light");
    private static final RegistryObject<SoundEvent> FINISH = add("basic.contact_finish");

    private ESBasicContactSounds() {}

    public static void register(IEventBus bus) { SOUNDS.register(bus); }
    public static SoundEvent get(boolean finisher) {
        return (finisher ? FINISH : LIGHT).get();
    }

    private static RegistryObject<SoundEvent> add(String id) {
        return SOUNDS.register(id, () -> SoundEvent.createVariableRangeEvent(
                new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, id)));
    }
}
