package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.init.DefaultResources;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.UUID;
import java.util.WeakHashMap;

/** Actual corrected native blade anchors, sampled after the native OBJ scale.
 * Coordinates are renderer-parent space, NOT world-space gameplay hit positions.
 * This path is independent of the legacy trail enable switch and supports SA poses. */
public final class ESWavePoseClient {
    public record Point(float x,float y,float z){
        private static Point of(Vector3f p){return new Point(p.x,p.y,p.z);}
        private boolean finite(){return Float.isFinite(x)&&Float.isFinite(y)&&Float.isFinite(z);}
    }
    public record Sample(UUID owner,long session,int stage,float entityAge,boolean localFirstPersonCamera,
                         Point grip,Point edgeStart,Point tip){}
    private record Stored(ItemStack stack,Sample sample){}
    private record Capture(Player owner,ItemStack stack,ESWaveTimeline.Cue cue,
                           BladeModelCalibration.Anchors anchors,boolean broken,Matrix4f inverseParent,float age){}
    private static final ThreadLocal<Capture> ACTIVE=new ThreadLocal<>();
    private static final WeakHashMap<Player,Stored> SAMPLES=new WeakHashMap<>();
    private ESWavePoseClient(){}
    /** Scoped nesting, including an untracked nested renderer. */
    static Scope begin(LivingEntity entity,ItemStack stack,ISlashBladeState state,PoseStack matrices,float partial){
        Capture before=ACTIVE.get();ACTIVE.remove();
        if(entity instanceof Player player){
            var cue=ESWaveTimeline.latest(player.getUUID());
            if(cue!=null&&cue.kind()!=ESWaveTimeline.Kind.CANCEL){
                var model=state.getModel().orElse(DefaultResources.resourceDefaultModel);
                var anchors=BladeModelCalibration.forModel(model,BladeModelManager.getInstance().getModel(model));
                if(anchors!=null){
                    Matrix4f inverse=new Matrix4f(matrices.last().pose()).invert();
                    ACTIVE.set(new Capture(player,stack,cue,anchors,state.isBroken(),inverse,player.tickCount+partial));
                }
            }
        }
        return new Scope(before);
    }
    static final class Scope implements AutoCloseable{
        private final Capture before;
        private Scope(Capture before){this.before=before;}
        @Override public void close(){if(before==null)ACTIVE.remove();else ACTIVE.set(before);}
    }
    static void capture(PoseStack matrices){
        Capture c=ACTIVE.get();if(c==null)return;
        var a=c.anchors();float tip=c.broken()?a.brokenTipX():a.tipX();
        float near=a.mouthX()+(tip-a.mouthX())*.14f;
        Matrix4f m=new Matrix4f(c.inverseParent()).mul(matrices.last().pose());
        Point grip=Point.of(m.transformPosition(a.gripX(),a.gripY(),a.gripZ(),new Vector3f()));
        Point start=Point.of(m.transformPosition(near,a.gripY(),a.gripZ(),new Vector3f()));
        Point end=Point.of(m.transformPosition(tip,a.gripY(),a.gripZ(),new Vector3f()));
        if(!grip.finite()||!start.finite()||!end.finite())return;
        boolean camera=Minecraft.getInstance().player==c.owner()&&Minecraft.getInstance().options.getCameraType().isFirstPerson();
        SAMPLES.put(c.owner(),new Stored(c.stack(),new Sample(c.owner().getUUID(),c.cue().session(),c.cue().stage(),
                c.age(),camera,grip,start,end)));
    }
    /** Fresh frame only; camera flag is a hint, not an explicit first-person render pass. */
    public static Sample latest(Player owner){
        if(owner.level()!=Minecraft.getInstance().level)return null;
        Stored s=SAMPLES.get(owner);if(s==null||s.stack()!=owner.getMainHandItem()
                ||Math.abs(owner.tickCount-s.sample().entityAge())>2)return null;
        var cue=ESWaveTimeline.latest(owner.getUUID());
        return cue!=null&&cue.session()==s.sample().session()?s.sample():null;
    }
}
