package dev.bluelgin.slashbladeef.geometry;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.combat.ESNativePlayback;
import mods.flammpfeil.slashblade.item.SwordType;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.collider.MultiOBBCollider;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.List;

/** The stock, co-seated openings use the existing five boxes on the visible assembly. */
final class ESNativeClosedCollider extends MultiOBBCollider {
    private final MultiOBBCollider seated;

    ESNativeClosedCollider(boolean broken) {
        super(5, .26, .26, broken ? .6336 : 1.3396, 0,
                broken ? .0281 : -.0369, broken ? -.2675 : -.9735);
        // Measured stock OBJ sheath grip (-.37809, .02430, 0).
        // Y rotation by pi attaches Tool_R -Z to the co-seated Tool_L frame.
        // Half-extents and the EF sweep's sample count remain unchanged.
        seated = new MultiOBBCollider(5, .26, .26, broken ? .6336 : 1.3396, 0,
                broken ? .00380 : -.06120, broken ? -.11059 : .59541);
    }

    private static Joint left(LivingEntityPatch<?> patch, AttackAnimation animation, Joint normal) {
        if (!(patch.getArmature() instanceof HumanoidArmature rig) || normal != rig.toolR
                || !ESNativePlayback.stockSeatedOpening(animation)) return null;
        var stack = patch.getOriginal().getMainHandItem();
        var id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return id != null && "slashblade".equals(id.getNamespace()) && "slashblade".equals(id.getPath())
                && !SwordType.from(stack).contains(SwordType.NOSCABBARD) ? rig.toolL : null;
    }

    @Override public List<Entity> updateAndSelectCollideEntity(LivingEntityPatch<?> patch, AttackAnimation animation,
                                                                float previous, float time, Joint joint, float speed) {
        var left = left(patch, animation, joint);
        return left == null ? super.updateAndSelectCollideEntity(patch, animation, previous, time, joint, speed)
                : seated.updateAndSelectCollideEntity(patch, animation, previous, time, left, speed);
    }

    @OnlyIn(Dist.CLIENT)
    @Override public void draw(PoseStack poses, MultiBufferSource out, LivingEntityPatch<?> patch,
                               AttackAnimation animation, Joint joint, float previous, float time, float partial, float speed) {
        var left = left(patch, animation, joint);
        if (left == null) super.draw(poses, out, patch, animation, joint, previous, time, partial, speed);
        else seated.draw(poses, out, patch, animation, left, previous, time, partial, speed);
    }
}
