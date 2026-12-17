package dev.bluelgin.slashbladeef.combat;

import com.mojang.logging.LogUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import jp.nyatla.nymmd.MmdException;
import jp.nyatla.nymmd.MmdMotionPlayer;
import jp.nyatla.nymmd.MmdPmdModel_BasicClass;
import jp.nyatla.nymmd.MmdVmdMotion_BasicClass;
import jp.nyatla.nymmd.types.MmdMatrix;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Read the installed Resharped .65 holder, never a distributed animation copy. */
public final class ESNativePropMotion {
    private static final float NATIVE_MOTION_SCALE = 0.125F;
    private static final float FRAME_TO_MILLISECONDS = 1000.0F / 30.0F;
    private static final String HOLDER = "assets/slashblade/model/bladeholder.pmd";
    private static final String MOTION = "assets/slashblade/combostate/motion.vmd";
    private static final String HOLDER_SHA = "99e51e3d9f3cfd0f8c790c2f181bf653eb660ff45997cbac7975de8c641535d7";
    private static final String MOTION_SHA = "e19477361b5d2dd61d15cb2477a1464645531d2e4730af87ee78220e85a68733";

    public record Sample(Matrix4f relative, Matrix4f bladeAxis, float separation) {
        public boolean seated() { return separation <= .002F; }
    }

    private ESNativePropMotion() {}

    public static Sample sample(float frame) {
        Sampler installed = Installed.SAMPLER;
        if (installed == null) return null;
        try {
            return installed.sample(frame);
        } catch (MmdException failure) {
            return null;
        }
    }

    private static final class Installed {
        static final Sampler SAMPLER = load();
        private static Sampler load() {
            try {
                var info = ModList.get().getModFileById("slashblade");
                if (info == null) return null;
                var file = info.getFile();
                return fromBytes(Files.readAllBytes(file.findResource(HOLDER)),
                        Files.readAllBytes(file.findResource(MOTION)));
            } catch (IOException | MmdException | RuntimeException failure) {
                LogUtils.getLogger().warn("Using ordinary rendering: installed SlashBlade holder could not be read.", failure);
                return null;
            }
        }
    }

    public static Sampler fromBytes(byte[] holder, byte[] motion) throws IOException, MmdException {
        if (!HOLDER_SHA.equals(hash(holder)) || !MOTION_SHA.equals(hash(motion)))
            throw new IOException("Unsupported SlashBlade holder or motion asset");
        return new Sampler(holder, motion);
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static final class Sampler {
        private final MmdMotionPlayer player = new MmdMotionPlayer() {
            @Override protected void onUpdateSkinningMatrix(MmdMatrix[] matrices) {}
        };
        private final int blade;
        private final int sheath;
        private final float maxFrame;
        private float lastFrame = Float.NaN;
        private Sample last;

        private Sampler(byte[] holder, byte[] motion) throws MmdException, IOException {
            // NyMMD's reader requires all source bytes available up front.
            player.setPmd(new MmdPmdModel_BasicClass(new ByteArrayInputStream(holder), name -> null) {});
            var vmd = new MmdVmdMotion_BasicClass(new ByteArrayInputStream(motion)) {};
            player.setVmd(vmd);
            blade = player.getBoneIndexByName("hardpointA");
            sheath = player.getBoneIndexByName("hardpointB");
            maxFrame = vmd.getMaxFrame();
            if (blade < 0 || sheath < 0 || !Float.isFinite(maxFrame) || maxFrame <= 0)
                throw new IOException("Incomplete SlashBlade holder");
        }

        public Sample sample(float frame) throws MmdException {
            if (!Float.isFinite(frame) || frame < 0 || frame > maxFrame + 1.0F) return null;
            if (frame == lastFrame) return last;
            player.updateMotion(Math.min(frame, maxFrame) * FRAME_TO_MILLISECONDS);
            // Relative transform cancels the common native 180-degree layer
            // basis. Native blade OBJ scale is applied once in LayerMainBlade.
            // The installed layer reflects X before AND after its
            // absolute holder transform. Keep the change of basis on both sides.
            Matrix4f a = reflectX(matrix(player._skinning_mat[blade]));
            Matrix4f b = reflectX(matrix(player._skinning_mat[sheath]));
            Matrix4f relative = new Matrix4f(b).invert().mul(a);
            lastFrame = frame;
            if (!relative.isFinite()) return last = null;
            var offset = relative.getTranslation(new Vector3f());
            var rot = relative.getNormalizedRotation(new Quaternionf());
            if (!offset.isFinite() || !rot.isFinite()) return last = null;
            float angle = (float) (2 * Math.acos(Math.min(1, Math.abs(rot.w))));
            return last = new Sample(relative, a, Math.max(offset.length(), .25F * angle));
        }
    }

    private static Matrix4f reflectX(Matrix4f source) {
        return new Matrix4f().scaling(-1, 1, 1).mul(source).scale(-1, 1, 1);
    }

    private static Matrix4f matrix(MmdMatrix m) {
        // Same coefficient order as SlashBlade's VectorHelper.matrix4fFromArray.
        return new Matrix4f((float)m.m00, (float)m.m01, (float)m.m02, (float)m.m03,
                (float)m.m10, (float)m.m11, (float)m.m12, (float)m.m13,
                (float)m.m20, (float)m.m21, (float)m.m22, (float)m.m23,
                (float)m.m30 * NATIVE_MOTION_SCALE, (float)m.m31 * NATIVE_MOTION_SCALE,
                (float)m.m32 * NATIVE_MOTION_SCALE, (float)m.m33);
    }
}
