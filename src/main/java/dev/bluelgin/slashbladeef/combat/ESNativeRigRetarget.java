package dev.bluelgin.slashbladeef.combat;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.api.utils.math.Vec3f;
import yesman.epicfight.model.armature.HumanoidArmature;

/**
 * Installed-action world transforms -> EF joint-local animation transforms.
 * Only Root can translate. The rest skeleton owns the position of every other socket.
 */
public final class ESNativeRigRetarget {
    private static final float EPS = 1.0e-6F;

    private ESNativeRigRetarget() {}

    public static Pose solve(HumanoidArmature rig, Function<Joint, Matrix4f> sourceWorld) {
        return solve(rig, sourceWorld, Map.of());
    }

    /** Optional model-space grasp (Tool_R/L) and foot (Knee_R/L) objectives. */
    public static Pose solve(HumanoidArmature rig, Function<Joint, Matrix4f> sourceWorld,
                             Map<Joint, Matrix4f> objectives) {
        if (rig == null || sourceWorld == null || objectives == null || rig.rootJoint == null) return null;
        for (var o : objectives.entrySet()) {
            Joint j = o.getKey();
            if (j == null || !(j == rig.toolR || j == rig.toolL || j == rig.kneeR || j == rig.kneeL)
                    || !valid(o.getValue())) return null;
        }
        var nodes = new IdentityHashMap<Joint, Node>();
        if (!build(rig.rootJoint, null, nodes, sourceWorld)) return null;
        if (!fit(nodes, rig.armR, rig.handR, rig.toolR, objectives, true)
                || !fit(nodes, rig.armL, rig.handL, rig.toolL, objectives, true)
                || !fit(nodes, rig.thighR, rig.legR, rig.kneeR, objectives, false)
                || !fit(nodes, rig.thighL, rig.legL, rig.kneeL, objectives, false)) return null;
        var pose = new Pose();
        for (Node n : nodes.values()) {
            // EF's OpenMatrix4f uses the inverse of JOML's quaternion convention.
            pose.putJointData(n.joint.getName(), new JointTransform(
                    new Vec3f(n.translation.x, n.translation.y, n.translation.z),
                    new Quaternionf(n.rotation).conjugate(), new Vec3f(1, 1, 1)));
        }
        return pose;
    }

    private static boolean build(Joint joint, Node parent, Map<Joint, Node> nodes,
                                 Function<Joint, Matrix4f> sourceWorld) {
        if (joint == null || nodes.containsKey(joint)) return false;
        var bind = copy(joint.getLocalTransform());
        if (!valid(bind)) return false;
        var source = sourceWorld.apply(joint);
        if (source != null && !valid(source) || parent == null && source == null) return false;
        var node = new Node(joint, parent, bind, source == null ? null : new Matrix4f(source));
        nodes.put(joint, node);
        if (source != null) {
            Matrix4f parentBind = node.parentBind();
            node.rotation.set(rot(parentBind)).invert().mul(rot(source)).normalize();
            if (parent == null) {
                parentBind.invert().transformPosition(source.getTranslation(node.translation));
            }
        }
        node.refresh();
        if (!node.world.isFinite()) return false;
        for (Joint child : joint.getSubJoints()) {
            if (!build(child, node, nodes, sourceWorld)) return false;
        }
        return true;
    }

    private static boolean fit(Map<Joint, Node> nodes, Joint proximal, Joint distal, Joint endpoint,
                               Map<Joint, Matrix4f> objectives, boolean hand) {
        Node base = nodes.get(proximal), middle = nodes.get(distal), end = nodes.get(endpoint);
        if (base == null || middle == null || end == null || middle.parent != base || end.parent != (hand ? middle : base))
            return false;
        Matrix4f explicit = objectives.get(endpoint);
        if (explicit == null && base.source == null) return true;
        Vector3f initial = tipPosition(middle, end, hand);
        Quaternionf initialRotation = rot(end.world);
        Vector3f target;
        if (explicit != null) {
            target = explicit.getTranslation(new Vector3f());
            if (!fitExplicit(nodes, base, middle, end, target, hand)) return false;
            if (hand) aim(nodes, end, rot(explicit));
            return true;
        }

        // Import a little of the source's drifting endpoint, never its disconnected socket.
        // The per-bone corrections use small shortest arcs and have no pole flip at extension.
        var displacement = base.source.getTranslation(new Vector3f())
                .sub(base.world.getTranslation(new Vector3f())).mul(.22F);
        float length = displacement.length();
        float limit = hand ? .055F : .06F;
        if (!Float.isFinite(length)) return false;
        if (length < EPS) return true;
        if (length > limit) displacement.mul(limit / length);
        target = initial.add(displacement);
        steer(nodes, middle, tipPosition(middle, end, hand), target, .145F);
        steer(nodes, base, tipPosition(middle, end, hand), target, .10F);
        if (hand) aim(nodes, end, initialRotation);
        return end.world.isFinite();
    }

    /** Project onto the exact reachable circle, preserving the current bend direction. */
    private static boolean fitExplicit(Map<Joint, Node> nodes, Node base, Node middle,
                                       Node end, Vector3f requested, boolean hand) {
        var root = base.world.getTranslation(new Vector3f());
        var elbow = middle.world.getTranslation(new Vector3f());
        var tip = tipPosition(middle, end, hand);
        float a = root.distance(elbow), b = elbow.distance(tip);
        if (!Float.isFinite(a + b) || Math.min(a, b) < EPS) return false;
        var axis = new Vector3f(requested).sub(root);
        float distance = axis.length();
        if (!Float.isFinite(distance)) return false;
        if (distance < EPS) axis.set(tip).sub(root);
        if (axis.lengthSquared() < EPS * EPS) axis.set(elbow).sub(root);
        axis.normalize();
        distance = Math.max(Math.abs(a - b) + EPS, Math.min(a + b - EPS, distance));
        var pole = new Vector3f(elbow).sub(root);
        pole.fma(-pole.dot(axis), axis);
        if (pole.lengthSquared() < EPS * EPS) {
            // Choose a bind-local axis rather than an arbitrary changing world normal.
            pole.set(0, 0, 1);
            base.world.transformDirection(pole);
            pole.fma(-pole.dot(axis), axis);
            if (pole.lengthSquared() < EPS * EPS) {
                pole.set(1, 0, 0);
                base.world.transformDirection(pole);
                pole.fma(-pole.dot(axis), axis);
            }
        }
        if (pole.lengthSquared() < EPS * EPS) return false;
        pole.normalize();
        float along = (a * a - b * b + distance * distance) / (2 * distance);
        float height = (float) Math.sqrt(Math.max(0, a * a - along * along));
        var targetMiddle = new Vector3f(root).fma(along, axis).fma(height, pole);
        var targetTip = new Vector3f(root).fma(distance, axis);
        steer(nodes, base, elbow, targetMiddle, (float) Math.PI);
        steer(nodes, middle, tipPosition(middle, end, hand), targetTip, (float) Math.PI);
        return end.world.isFinite();
    }

    private static Vector3f tipPosition(Node middle, Node end, boolean hand) {
        if (hand) return end.world.getTranslation(new Vector3f());
        // EF's Knee is a sibling control of Leg, not a foot child.
        // Use a virtual tip one lower-leg length along the actual Leg axis.
        float length = middle.bind.getTranslation(new Vector3f()).length();
        return middle.world.transformPosition(new Vector3f(0, length, 0));
    }

    private static void steer(Map<Joint, Node> nodes, Node pivot, Vector3f oldEnd, Vector3f goal,
                              float limit) {
        var origin = pivot.world.getTranslation(new Vector3f());
        var from = oldEnd.sub(origin);
        var to = new Vector3f(goal).sub(origin);
        if (Math.min(from.lengthSquared(), to.lengthSquared()) < EPS * EPS) return;
        from.normalize();
        to.normalize();
        float dot = Math.max(-1, Math.min(1, from.dot(to)));
        if (dot > 1 - EPS) return;
        var axis = from.cross(to, new Vector3f());
        if (axis.lengthSquared() < EPS * EPS) {
            from.cross(Math.abs(from.x) < .8F ? new Vector3f(1,0,0) : new Vector3f(0,1,0), axis);
        }
        axis.normalize();
        float angle = Math.min(limit, (float) Math.acos(dot));
        aim(nodes, pivot, new Quaternionf().rotationAxis(angle, axis).mul(rot(pivot.world)));
    }

    private static void aim(Map<Joint, Node> nodes, Node node, Quaternionf worldRotation) {
        node.rotation.set(rot(node.parentBind())).invert().mul(worldRotation).normalize();
        refresh(nodes, node);
    }

    private static void refresh(Map<Joint, Node> nodes, Node node) {
        node.refresh();
        for (Joint child : node.joint.getSubJoints()) refresh(nodes, nodes.get(child));
    }

    private static Matrix4f copy(OpenMatrix4f m) {
        // Avoid the shared scratch buffer of EF's Mojang converter: both
        // integrated server and client can be loading animations concurrently.
        return new Matrix4f().set(m.m00,m.m01,m.m02,m.m03, m.m10,m.m11,m.m12,m.m13,
                m.m20,m.m21,m.m22,m.m23, m.m30,m.m31,m.m32,m.m33);
    }

    private static Quaternionf rot(Matrix4f matrix) {
        return matrix.getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    private static boolean valid(Matrix4f matrix) {
        if (matrix == null || !matrix.isFinite() || Math.abs(matrix.m03()) > EPS
                || Math.abs(matrix.m13()) > EPS || Math.abs(matrix.m23()) > EPS
                || Math.abs(matrix.m33() - 1) > EPS) return false;
        var x = new Vector3f(matrix.m00(), matrix.m01(), matrix.m02());
        var y = new Vector3f(matrix.m10(), matrix.m11(), matrix.m12());
        var z = new Vector3f(matrix.m20(), matrix.m21(), matrix.m22());
        if (Math.min(Math.min(x.lengthSquared(), y.lengthSquared()), z.lengthSquared()) < EPS) return false;
        x.normalize(); y.normalize(); z.normalize();
        return Math.abs(x.dot(y)) < .025F && Math.abs(x.dot(z)) < .025F && Math.abs(y.dot(z)) < .025F
                && x.cross(y, new Vector3f()).dot(z) > .99F;
    }

    private static final class Node {
        final Joint joint;
        final Node parent;
        final Matrix4f bind;
        final Matrix4f source;
        final Matrix4f world = new Matrix4f();
        final Vector3f translation = new Vector3f();
        final Quaternionf rotation = new Quaternionf();

        Node(Joint joint, Node parent, Matrix4f bind, Matrix4f source) {
            this.joint = joint;
            this.parent = parent;
            this.bind = bind;
            this.source = source;
        }

        Matrix4f parentBind() {
            return parent == null ? new Matrix4f(bind) : new Matrix4f(parent.world).mul(bind);
        }

        void refresh() {
            if (parent == null) world.set(bind);
            else world.set(parent.world).mul(bind);
            world.translate(translation).rotate(rotation);
        }
    }
}
