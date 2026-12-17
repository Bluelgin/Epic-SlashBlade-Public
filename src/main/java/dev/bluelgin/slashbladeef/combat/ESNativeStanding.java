package dev.bluelgin.slashbladeef.combat;

import org.joml.Quaternionf;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;

/** A single fitted rest pose, not EF's cyclic Uchigatana stance. */
public final class ESNativeStanding {
    private static AnimationAccessor<StaticAnimation> idle;
    private ESNativeStanding() {}

    static void registerInto(AnimationBuilder builder) {
        idle = builder.nextAccessor("biped/source/standby", Standing::new);
    }

    public static AnimationAccessor<StaticAnimation> accessor() { return idle; }

    static Pose pose(HumanoidArmature rig) {
        // Physical rest is project-authored: head upright, hands below the
        // elbows, asymmetric weight and an unraised left hip/sheath hand.
        var pose = new Pose();
        apply(rig.rootJoint, pose, -3, 0, 1);
        apply(rig.torso, pose, 2, -2, 0);
        apply(rig.chest, pose, 1, 5, -1);
        apply(rig.head, pose, 0, -2, 0);
        apply(rig.armR, pose, -5, 0, -4);
        apply(rig.armL, pose, -12, 0, 6);
        apply(rig.handR, pose, 8, 0, 0);
        apply(rig.handL, pose, 12, 0, 0);
        apply(rig.thighR, pose, -4, 0, 3);
        apply(rig.thighL, pose, 4, 0, -3);
        apply(rig.legR, pose, 3, 0, 0);
        apply(rig.legL, pose, 1, 0, 0);
        return pose;
    }

    private static void apply(Joint j, Pose pose, float x, float y, float z) {
        float deg = (float) (Math.PI / 180D);
        pose.putJointData(j.getName(), yesman.epicfight.api.animation.JointTransform.rotation(
                new Quaternionf().rotationXYZ(x * deg, y * deg, z * deg).conjugate()));
    }

    private static final class Standing extends StaticAnimation {
        Standing(AnimationAccessor<StaticAnimation> accessor) { super(.08F, true, accessor, Armatures.BIPED); }
        @Override public void loadAnimation() {
            var rig = Armatures.BIPED.get();
            animationClip = ESNativeClipSource.stationary(rig, pose(rig));
            if (ESNativeClipSource.available()) ESNativePlayback.register(getAccessor(), ESNativeClipSource.Track.standby());
        }
    }
}
