package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.bluelgin.slashbladeef.combat.ESComboPhaseRuntime;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Record the index actually requested by .65 after its offset correction.
 * Do not infer it from player/world age or count successful attacks. Calling
 * the consumer remains entirely up to the native timeline.
 */
@Mixin(value = ComboState.TimeLineTickAction.class, remap = false)
abstract class ESNativeTimelineMixin {
    @WrapOperation(method = "accept(Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/Map;getOrDefault(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 1, allow = 1, remap = false)
    @SuppressWarnings("unchecked")
    private Object es$observeNativeSlot(Map<?, ?> entries, Object key, Object fallback,
                                        Operation<Object> original, LivingEntity user) {
        Object selected = original.call(entries, key, fallback);
        if (selected == fallback || !(user instanceof ServerPlayer player)
                || !(key instanceof Integer tick) || !(selected instanceof Consumer<?>)
                || !ESCoreMotionConfig.fullNativeActionsEnabled()) return selected;
        return ESComboPhaseRuntime.withTimeline(player, tick, (Consumer<LivingEntity>) selected);
    }
}
