package dev.bluelgin.slashbladeef.combat;

import com.mojang.logging.LogUtils;
import jp.nyatla.nymmd.MmdMotionPlayer;
import jp.nyatla.nymmd.MmdPmdModel_BasicClass;
import jp.nyatla.nymmd.MmdVmdMotion_BasicClass;
import jp.nyatla.nymmd.types.MmdMatrix;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.locating.IModFile;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Reads only the installed, pinned Resharped .65 assets and bakes actual EF clips. */
final class ESNativeClipSource {
    private static final float FPS = 30F;
    private static final float BODY_SCALE = 2F / 16F;
    static final String MODEL = "assets/slashblade/model/pa/alex.pmd";
    static final String BODY = "assets/slashblade/model/pa/player_motion.vmd";
    private static final String[] CHANNELS = {"body", "torso", "head", "right arm", "left arm", "right leg", "left leg"};
    record Range(int start, int end) {}
    // Native registry addresses (not copied animation keyframes).
    static final Map<String, Range> RANGES = Map.ofEntries(
            Map.entry("combo_a1", new Range(1, 41)),
            Map.entry("combo_a2", new Range(100, 151)),
            Map.entry("combo_c", new Range(400, 459)),
            Map.entry("combo_c_end", new Range(459, 488)),
            Map.entry("combo_a3", new Range(200, 218)),
            Map.entry("combo_a3_end", new Range(218, 230)),
            Map.entry("combo_a3_end2", new Range(230, 281)),
            Map.entry("combo_a3_end3", new Range(281, 306)),
            Map.entry("combo_a4", new Range(500, 576)),
            Map.entry("combo_a4_end", new Range(576, 608)),
            Map.entry("combo_a4_ex", new Range(800, 839)),
            Map.entry("combo_a4_ex_end", new Range(839, 877)),
            Map.entry("combo_a4_ex_end2", new Range(877, 894)),
            Map.entry("combo_a5ex", new Range(900, 1013)),
            Map.entry("combo_a5ex_end", new Range(1013, 1061)),
            Map.entry("combo_b1", new Range(700, 720)),
            Map.entry("combo_b1_end", new Range(720, 743)),
            Map.entry("combo_b1_end2", new Range(743, 764)),
            Map.entry("combo_b1_end3", new Range(764, 787)),
            Map.entry("combo_b2", new Range(710, 720)),
            Map.entry("combo_b3", new Range(710, 720)),
            Map.entry("combo_b4", new Range(710, 720)),
            Map.entry("combo_b5", new Range(710, 720)),
            Map.entry("combo_b6", new Range(710, 720)),
            Map.entry("combo_b7", new Range(710, 764)),
            Map.entry("combo_b7_end", new Range(764, 787)),
            Map.entry("combo_b_end", new Range(720, 743)),
            Map.entry("combo_b_end2", new Range(743, 764)),
            Map.entry("combo_b_end3", new Range(764, 787)),
            Map.entry("aerial_rave_a1", new Range(1100, 1122)),
            Map.entry("aerial_rave_a1_end", new Range(1122, 1132)),
            Map.entry("aerial_rave_a2", new Range(1200, 1210)),
            Map.entry("aerial_rave_a2_end", new Range(1210, 1231)),
            Map.entry("aerial_rave_a2_end2", new Range(1231, 1241)),
            Map.entry("aerial_rave_a3", new Range(1300, 1328)),
            Map.entry("aerial_rave_a3_end", new Range(1328, 1338)),
            Map.entry("aerial_rave_b3", new Range(1400, 1437)),
            Map.entry("aerial_rave_b3_end", new Range(1437, 1443)),
            Map.entry("aerial_rave_b4", new Range(1500, 1537)),
            Map.entry("aerial_rave_b4_end", new Range(1537, 1547)),
            Map.entry("upperslash", new Range(1600, 1659)),
            Map.entry("upperslash_end", new Range(1659, 1693)),
            Map.entry("upperslash_jump", new Range(1700, 1713)),
            Map.entry("upperslash_jump_end", new Range(1713, 1717)),
            Map.entry("aerial_cleave", new Range(1800, 1812)),
            Map.entry("aerial_cleave_loop", new Range(1812, 1817)),
            Map.entry("aerial_cleave_landing", new Range(1816, 1859)),
            Map.entry("aerial_cleave_end", new Range(1859, 1886)),
            Map.entry("rapid_slash", new Range(2000, 2019)),
            Map.entry("rapid_slash_quick", new Range(2000, 2001)),
            Map.entry("rapid_slash_end", new Range(2019, 2054)),
            Map.entry("rapid_slash_end2", new Range(2054, 2073)),
            Map.entry("rising_star", new Range(2100, 2137)),
            Map.entry("rising_star_end", new Range(2137, 2147)));
    private static final Set<String> GROUND_REST = Set.of(
            "combo_a1", "combo_a2", "combo_c_end", "combo_a3_end3", "combo_a4_end", "combo_a4_ex_end2",
            "combo_a5ex_end", "combo_b1_end3", "combo_b7_end", "combo_b_end3",
            "upperslash_end", "aerial_cleave_end", "rapid_slash_end2");

    private ESNativeClipSource() {}
    static boolean available() { return Installed.ASSETS != null; }

    private static final class Installed {
        static final Assets ASSETS = load();
        private static Assets load() {
            try {
                var mod = ModList.get().getModFileById("slashblade");
                if (mod == null || mod.getMods().stream().noneMatch(info ->
                        "slashblade".equals(info.getModId()) && "1.9.65".equals(info.getVersion().toString()))) return null;
                var file = mod.getFile();
                byte[] body = read(file, BODY, "339addd939a7d7ec11facb43df0afa9785a3d488bc1bf15c9956f8fde204b850");
                byte[] model = read(file, MODEL, "143eb49595af95110f183e4ecdc2b2b5cb58ca41198cdda838f7ac3f5888e202");
                byte[] props = read(file, "assets/slashblade/combostate/motion.vmd", "e19477361b5d2dd61d15cb2477a1464645531d2e4730af87ee78220e85a68733");
                byte[] holder = read(file, "assets/slashblade/model/bladeholder.pmd", "99e51e3d9f3cfd0f8c790c2f181bf653eb660ff45997cbac7975de8c641535d7");
                return new Assets(model, body, holder, props);
            } catch (Exception | LinkageError failure) {
                LogUtils.getLogger().warn("Unsupported installed SlashBlade motion; using compatibility presentation: {}",
                        failure.getMessage());
                return null;
            }
        }
        private static byte[] read(IModFile file, String path, String sha) throws Exception {
            byte[] value = Files.readAllBytes(file.findResource(path));
            if (!sha.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value))))
                throw new IllegalArgumentException(path);
            return value;
        }
    }

    static final class Track {
        final ResourceLocation id;
        final Range range;
        final float duration;
        final boolean draw, standby, groundRest, loop;
        Quaternionf returnGuide, drawGuide;

        Track(String id, Range range, float duration, boolean draw, boolean standby) {
            this.id = new ResourceLocation("slashblade", id);
            this.range = range;
            this.duration = duration;
            this.draw = draw;
            this.standby = standby;
            this.groundRest = GROUND_REST.contains(id);
            this.loop = "aerial_cleave_loop".equals(id);
        }

        static Track standby() { return new Track("standby", new Range(0, 0), 1F, false, true); }

        float source(float t) {
            float offset = t * FPS;
            int span = range.end - range.start;
            if (loop && span > 0) offset %= span;
            return range.start + Math.min(span, offset);
        }
        float returnStart() { return duration - Math.min(duration * .55F, .45F); }
        float returnEnd() { return duration - Math.min(duration * .16F, .10F); }
        float returnWeight(float t) { return groundRest ? ease((t - returnStart()) / (returnEnd() - returnStart())) : 0F; }
        float drawWeight(float t) { return draw ? 1F - ease(t / .10F) : 0F; }
        ESNativePlayback play(float t, boolean linked) {
            float back = returnWeight(t), entry = drawWeight(t);
            Quaternionf guide = entry > back ? drawGuide : returnGuide;
            return new ESNativePlayback(id, source(t), t, standby, standby ? 1F : Math.max(entry, back),
                    linked, guide == null ? null : new Quaternionf(guide));
        }
    }

    static AnimationClip bake(AnimationAccessor<?> accessor, String state, float duration, boolean draw, float... contacts) {
        if (!available() || !RANGES.containsKey(state)) return null;
        try {
            var track = new Track(state, RANGES.get(state), duration, draw, false);
            var clip = bake(Armatures.BIPED.get(), track, Installed.ASSETS, contacts);
            ESNativePlayback.register(accessor, track);
            return clip;
        } catch (Exception failure) {
            ESNativePlayback.remove(accessor);
            LogUtils.getLogger().error("Could not bake installed SlashBlade clip " + state, failure);
            return null;
        }
    }

    static AnimationClip bake(HumanoidArmature rig, Track track, Assets assets, float... contacts) throws Exception {
        var times = new TreeSet<Float>();
        for (int i = 0; i / 120F < track.duration; i++) times.add(i / 120F);
        times.add(track.duration);
        for (float t : contacts) if (t > 0 && t < track.duration) times.add(t);
        if (track.groundRest) {
            times.add(track.returnStart());
            times.add(track.returnEnd());
            times.add(track.duration - .05F);
        }
        if (track.draw) times.add(.10F);
        var sampler = new Sampler(rig, assets);
        // A4 is authored with a separate blade turn, not the arm's rotation.
        // Keep other proven move timings/rendering unchanged until audited.
        var holder = "combo_a4".equals(track.id.getPath()) && assets.holder != null
                ? ESNativePropMotion.fromBytes(assets.holder, assets.props) : null;
        var rest = ESNativeStanding.pose(rig);
        var returnOrigin = track.groundRest ? sampler.pose(track.source(track.returnStart())) : null;
        if (returnOrigin != null) track.returnGuide = guide(rig, returnOrigin);
        if (track.draw) track.drawGuide = guide(rig, sampler.pose(track.source(.10F)));
        var clips = new HashMap<String, List<Keyframe>>();
        for (float t : times) {
            // Once the co-seated return reaches the final handoff segment,
            // one fixed start pose owns it. Don't reselect Slerp's shortest
            // hemisphere from a different, moving EF left wrist each sample.
            float weight = Math.max(track.returnWeight(t), track.drawWeight(t));
            var current = returnOrigin != null && t >= track.returnStart()
                    ? returnOrigin : sampler.pose(track.source(t));
            if (weight > 0F) current = weight >= 1F ? complete(rest, current)
                    : Pose.interpolatePose(current, complete(rest, current), weight);
            if (holder != null) {
                var prop = holder.sample(track.source(t));
                if (prop != null && !prop.seated()) aimStockBlade(rig, current, sampler.rootTurn, prop);
            }
            current.getJointTransformData().forEach((name, value) ->
                    clips.computeIfAbsent(name, key -> new ArrayList<>()).add(new Keyframe(t, value.copy())));
        }
        return clip(clips, track.duration);
    }

    private static void aimStockBlade(HumanoidArmature rig, Pose pose, Quaternionf sourceRoot,
                                      ESNativePropMotion.Sample prop) {
        var key = pose.get(rig.toolR.getName());
        var local = key.rotation();
        var world = guide(rig, pose, rig.toolR);
        // Vanilla LayerMainBlade and PlayerAnimator use Rz(pi) on opposite
        // sides of the body rotation when expressed in EF model coordinates.
        // sourceRoot already embodies that conjugation. +90 converts the OBJ
        // -X shaft into EF's Tool_R -Z (the renderer's correction is -90).
        var desired = new Quaternionf(sourceRoot)
                .mul(prop.bladeAxis().getUnnormalizedRotation(new Quaternionf()).normalize())
                .rotateY((float) (Math.PI / 2D)).normalize();
        var bindWorld = new Quaternionf(world).mul(local).normalize();
        var converted = bindWorld.invert().mul(desired).normalize().conjugate();
        float exposed = ease((prop.separation() - .014F) / (.55F - .014F));
        local.slerp(converted, exposed).normalize();
    }

    private static Pose complete(Pose value, Pose structure) {
        var full = new Pose();
        structure.getJointTransformData().keySet().forEach(name -> full.putJointData(name,
                value.orElseEmpty(name).copy()));
        return full;
    }

    static AnimationClip stationary(HumanoidArmature rig, Pose pose) {
        var tracks = new HashMap<String, List<Keyframe>>();
        visit(rig.rootJoint, j -> {
            var v = pose.orElseEmpty(j.getName());
            tracks.put(j.getName(), List.of(new Keyframe(0F, v.copy()), new Keyframe(1F, v.copy())));
        });
        return clip(tracks, 1F);
    }

    private static void visit(Joint joint, java.util.function.Consumer<Joint> consumer) {
        consumer.accept(joint);
        for (Joint child : joint.getSubJoints()) visit(child, consumer);
    }

    private static AnimationClip clip(Map<String, List<Keyframe>> keys, float duration) {
        var clip = new AnimationClip();
        keys.forEach((name, samples) -> clip.addJointTransform(name, new TransformSheet(samples)));
        clip.setClipTime(duration);
        clip.setBaked();
        return clip;
    }

    private static Quaternionf guide(HumanoidArmature rig, Pose source) {
        return guide(rig, source, rig.toolL);
    }

    private static Quaternionf guide(HumanoidArmature rig, Pose source, Joint joint) {
        return convert(rig.getBoundTransformFor(source, joint)).getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    private static float ease(float t) {
        float c = Math.min(1F, Math.max(0F, t));
        return c * c * (3F - 2F * c);
    }

    record Assets(byte[] model, byte[] motion, byte[] holder, byte[] props) {
        Assets(byte[] model, byte[] motion) { this(model, motion, null, null); }
    }

    static final class Sampler {
        private final HumanoidArmature rig;
        private final Joint[] keys;
        private final Matrix4f[] bind;
        private final Quaternionf rootTurn = new Quaternionf();
        private final MmdMotionPlayer player = new MmdMotionPlayer() {
            @Override protected void onUpdateSkinningMatrix(MmdMatrix[] matrices) {}
        };

        Sampler(HumanoidArmature rig, Assets assets) throws Exception {
            this.rig = rig;
            this.keys = new Joint[] {rig.rootJoint, rig.torso, rig.head, rig.armR, rig.armL, rig.thighR, rig.thighL};
            this.bind = new Matrix4f[keys.length];
            for (int i = 0; i < keys.length; i++) bind[i] = convert(rig.getBoundTransformFor(Pose.EMPTY_POSE, keys[i]));
            player.setPmd(new MmdPmdModel_BasicClass(new ByteArrayInputStream(assets.model), name -> null) {});
            player.setVmd(new MmdVmdMotion_BasicClass(new ByteArrayInputStream(assets.motion)) {});
            for (var channel : CHANNELS) if (player.getBoneByName(channel) == null)
                throw new IllegalArgumentException("Missing body channel " + channel);
        }

        Pose pose(float frame) throws Exception {
            player.updateMotion(frame * 1000F / FPS);
            var wanted = new IdentityHashMap<Joint, Matrix4f>();
            var root = player.getBoneByName(CHANNELS[0]);
            var q = root.m_vec4Rotate;
            rootTurn.set((float) -q.x, (float) q.y, (float) -q.z, (float) q.w).normalize();
            // Local cosmetic horizontal travel cannot be different from entity position.
            var base = new Matrix4f().translation(0, sat((float) -root.m_vec3Position.y * BODY_SCALE, .27F), 0)
                    .rotate(rootTurn);
            wanted.put(keys[0], new Matrix4f(base).mul(bind[0]));
            for (int i = 1; i < keys.length; i++) {
                var part = player.getBoneByName(CHANNELS[i]);
                var r = part.m_vec4Rotate;
                var p = part.m_vec3Position;
                var turn = new Quaternionf((float) r.x, (float) -r.y, (float) -r.z, (float) r.w).normalize();
                var pivot = bind[i].getTranslation(new Vector3f())
                        .add((float) p.x * BODY_SCALE, (float) -p.y * BODY_SCALE, (float) -p.z * BODY_SCALE);
                wanted.put(keys[i], new Matrix4f(base).translate(pivot).rotate(turn)
                        .rotate(bind[i].getNormalizedRotation(new Quaternionf())));
            }
            var pose = ESNativeRigRetarget.solve(rig, wanted::get);
            if (pose == null) throw new IllegalStateException("Invalid body pose at source frame " + frame);
            return pose;
        }
    }

    private static float sat(float x, float limit) { return Math.max(-limit, Math.min(limit, x)); }
    private static Matrix4f convert(OpenMatrix4f m) {
        return new Matrix4f(m.m00, m.m01, m.m02, m.m03, m.m10, m.m11, m.m12, m.m13,
                m.m20, m.m21, m.m22, m.m23, m.m30, m.m31, m.m32, m.m33);
    }
}
