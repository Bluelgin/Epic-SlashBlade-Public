package dev.bluelgin.slashbladeef.combat.ability.wave;

import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import java.util.List;
import java.util.function.Predicate;
import static dev.bluelgin.slashbladeef.combat.ability.wave.WaveBudget.Pool;
import static dev.bluelgin.slashbladeef.combat.ability.wave.WaveBudget.Work;

/** Native projectile owns the event, target selector, actual hurt and hit effects.
 * Fixed-orientation translating ribbon CCD; static entity boxes and block voxel
 * boxes. Only confirmed ribbon contacts may select an entity for native hurt. */
public final class WaveCollision {
    private static final double MAX_STEP=16;
    private static final int MAX_CANDIDATES=256,MAX_BLOCKS_PER_WAVE=1024,MAX_VOXELS_PER_WAVE=256;
    private static final double WALL_EPS=.00001;
    private WaveCollision(){}
    public record Result(boolean supported,EntityHitResult hit,double fraction){}
    public record WallContact(BlockHitResult hit,Vec3 centerEnd,double fraction){}
    record WallScan(boolean supported,WallContact contact){}
    private record Sweep(WaveGeometry.Shape shape,WaveGeometry.Frame frame,WaveMeshSweep.Prepared mesh,
                         Vec3 start,Vec3 delta,AABB bounds){}
    private static WaveGeometry.V v(Vec3 p){return new WaveGeometry.V(p.x,p.y,p.z);}
    private static Vec3 v(WaveGeometry.V p){return new Vec3(p.x(),p.y(),p.z());}
    public static WaveGeometry.Shape shape(EntityDrive drive){
        WaveDefinition definition=drive instanceof WaveAccess access&&access.esb$isManagedWave()
                ?access.esb$waveState().definition():WaveDefinition.DEFAULT;
        return definition.shape(drive.getBaseSize(),drive.getRotationRoll());
    }
    private static Sweep prepare(EntityDrive drive,Vec3 start,Vec3 end){
        if(!v(start).finite()||!v(end).finite()||start.distanceToSqr(end)>MAX_STEP*MAX_STEP)return null;
        try{
            var shape=shape(drive);
            Vec3 direction=drive.getDeltaMovement();
            if(direction.lengthSqr()<1e-12)direction=drive.getLookAngle();
            var frame=WaveGeometry.frame(v(direction),shape.roll());
            var mesh=drive instanceof WaveAccess access&&access.esb$isManagedWave()
                    ?access.esb$preparedMesh(shape,frame):WaveMeshSweep.mesh(shape,frame);
            Vec3 delta=end.subtract(start);
            AABB broad=new AABB(start.add(v(mesh.bounds().min())),start.add(v(mesh.bounds().max()))).expandTowards(delta);
            return new Sweep(shape,frame,mesh,start,delta,broad);
        }catch(IllegalArgumentException invalid){return null;}
    }
    private static WaveGeometry.Box relative(AABB box,Vec3 origin){
        return new WaveGeometry.Box(new WaveGeometry.V(box.minX-origin.x,box.minY-origin.y,box.minZ-origin.z),
                new WaveGeometry.V(box.maxX-origin.x,box.maxY-origin.y,box.maxZ-origin.z));
    }
    private static boolean unobstructed(EntityDrive drive,Vec3 a,Vec3 b){
        return a.distanceToSqr(b)<1e-12||drive.level().clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,drive)).getType()==HitResult.Type.MISS;
    }
    static boolean loaded(EntityDrive drive,AABB broad){
        for(int x=((int)Math.floor(broad.minX))>>4;x<=(((int)Math.floor(broad.maxX))>>4);x++)
            for(int z=((int)Math.floor(broad.minZ))>>4;z<=(((int)Math.floor(broad.maxZ))>>4);z++)
                if(!drive.level().hasChunkAt(new BlockPos(x*16,(int)drive.getY(),z*16)))return false;
        return true;
    }
    private static double fraction(Vec3 start,Vec3 delta,Vec3 hit){
        return delta.lengthSqr()<1e-12?0:Math.max(0,Math.min(1,hit.subtract(start).dot(delta)/delta.lengthSqr()));
    }
    private static WallContact wall(BlockHitResult hit,Vec3 start,Vec3 delta,double t){
        return hit==null?null:new WallContact(hit,start.add(delta.scale(t)),t);
    }
    public static WallContact wallContact(EntityDrive drive,Vec3 start,Vec3 end,BlockHitResult nativeHit){
        return scanWall(drive,start,end,nativeHit,Pool.COMBAT).contact();
    }
    /** Actual collision shape boxes, not just a center ray. Keep original block
     * position for Forge; center travel limit is stored separately. */
    static WallScan scanWall(EntityDrive drive,Vec3 start,Vec3 end,BlockHitResult nativeHit,Pool pool){
        if(drive.isNoClip())return new WallScan(true,null);
        Vec3 delta=end.subtract(start);
        BlockHitResult nativeBlock=nativeHit.getType()==HitResult.Type.BLOCK?nativeHit:null;
        WallContact best=wall(nativeBlock,start,delta,nativeBlock==null?0:fraction(start,delta,nativeBlock.getLocation()));
        Sweep sweep=prepare(drive,start,end);
        if(sweep==null)return new WallScan(false,best);
        // Neighbor margin covers vanilla tall fence/wall shapes; never load a chunk.
        AABB bounds=sweep.bounds().inflate(1.001);
        if(!loaded(drive,bounds))return new WallScan(false,best);
        int x0=(int)Math.floor(bounds.minX),x1=(int)Math.floor(bounds.maxX),
                y0=Math.max(drive.level().getMinBuildHeight(),(int)Math.floor(bounds.minY)),
                y1=Math.min(drive.level().getMaxBuildHeight()-1,(int)Math.floor(bounds.maxY)),
                z0=(int)Math.floor(bounds.minZ),z1=(int)Math.floor(bounds.maxZ);
        if(y1<y0)return new WallScan(true,best);
        if(!(drive.level() instanceof ServerLevel level))return new WallScan(false,best);
        int voxels=0,visited=0;
        BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
        var collisionContext=CollisionContext.of(drive);
        AABB expandedSweep=sweep.bounds().inflate(WALL_EPS);
        // Walk only already-loaded sections. All-air sections cannot contain any
        // collision shape; still include the neighboring margin for tall blocks.
        // Charge a unit for each section lookup and actual block visits.
        for(int cx=x0>>4;cx<=x1>>4;cx++)for(int cz=z0>>4;cz<=z1>>4;cz++){
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            if(chunk==null)return new WallScan(false,best);
            int xa=Math.max(x0,cx*16),xb=Math.min(x1,cx*16+15);
            int za=Math.max(z0,cz*16),zb=Math.min(z1,cz*16+15);
            for(int sy=y0>>4;sy<=y1>>4;sy++){
                if(!WaveBudget.take(drive,pool,Work.BLOCKS,1))return rayFallback(drive,sweep,best,pool);
                int sectionIndex=level.getSectionIndexFromSectionY(sy);
                if(sectionIndex<0||sectionIndex>=chunk.getSections().length)return new WallScan(false,best);
                var section=chunk.getSection(sectionIndex);
                if(section.hasOnlyAir())continue;
                int ya=Math.max(y0,sy*16),yb=Math.min(y1,sy*16+15);
                int count=(xb-xa+1)*(yb-ya+1)*(zb-za+1);
                if(count>MAX_BLOCKS_PER_WAVE-visited||!WaveBudget.take(drive,pool,Work.BLOCKS,count))
                    return rayFallback(drive,sweep,best,pool);
                visited+=count;
                for(int x=xa;x<=xb;x++)for(int y=ya;y<=yb;y++)for(int z=za;z<=zb;z++){
            pos.set(x,y,z);
            var state=section.getBlockState(x&15,y&15,z&15);
            if(state.isAir())continue;
            var voxel=state.getCollisionShape(drive.level(),pos,collisionContext);
            if(voxel.isEmpty())continue;
            var boxes=voxel.toAabbs();
            if(boxes.size()>MAX_VOXELS_PER_WAVE-voxels)return rayFallback(drive,sweep,best,pool);
            voxels+=boxes.size();
            for(AABB local:boxes){
                AABB box=local.move(x,y,z);
                if(!box.inflate(WALL_EPS).intersects(expandedSweep))continue;
                if(!WaveBudget.take(drive,pool,Work.TRIANGLES,sweep.mesh().triangles().size()))
                    return rayFallback(drive,sweep,best,pool);
                var hit=WaveMeshSweep.first(sweep.mesh().triangles(),v(delta),relative(box.inflate(WALL_EPS),start));
                if(hit==null||best!=null&&hit.time()>=best.fraction()-1e-8)continue;
                Vec3 point=nearest(box,start.add(v(hit.point())));
                BlockHitResult result=new BlockHitResult(point,face(box,point),pos.immutable(),hit.time()<=1e-8);
                best=wall(result,start,delta,hit.time());
            }
                }
            }
        }
        return new WallScan(true,best);
    }
    private static Direction face(AABB b,Vec3 p){
        double[] distances={Math.abs(p.x-b.minX),Math.abs(p.x-b.maxX),Math.abs(p.y-b.minY),
                Math.abs(p.y-b.maxY),Math.abs(p.z-b.minZ),Math.abs(p.z-b.maxZ)};
        Direction[] dirs={Direction.WEST,Direction.EAST,Direction.DOWN,Direction.UP,Direction.NORTH,Direction.SOUTH};
        int best=0;for(int i=1;i<distances.length;i++)if(distances[i]<distances[best])best=i;return dirs[best];
    }
    private static Vec3 nearest(AABB box,Vec3 at){
        return new Vec3(Math.max(box.minX,Math.min(box.maxX,at.x)),Math.max(box.minY,Math.min(box.maxY,at.y)),
                Math.max(box.minZ,Math.min(box.maxZ,at.z)));
    }
    private static WallScan rayFallback(EntityDrive drive,Sweep sweep,WallContact best,Pool pool){
        WaveBudget.fallback(drive);
        // A clash must not discard another wave based on incomplete earlier-contact information.
        if(pool==Pool.CLASH)return new WallScan(false,best);
        var samples=WaveGeometry.samples(sweep.shape(),sweep.frame());
        if(!WaveBudget.take(drive,pool,Work.RAYS,samples.size()*2))return new WallScan(false,best);
        Vec3 start=sweep.start(),delta=sweep.delta();
        for(var sample:samples){
            Vec3 a=start.add(v(sample.center())),b=a.add(delta);
            var first=drive.level().clip(new ClipContext(start,a,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,drive));
            if(first.getType()==HitResult.Type.BLOCK)return new WallScan(false,wall(first,start,delta,0));
            var hit=drive.level().clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,drive));
            if(hit.getType()!=HitResult.Type.BLOCK)continue;
            double t=fraction(a,delta,hit.getLocation());
            if(best==null||t<best.fraction())best=wall(hit,start,delta,t);
        }
        return new WallScan(false,best);
    }
    public static Result find(EntityDrive drive,Vec3 start,Vec3 end,Predicate<Entity> eligible){
        return find(drive,start,end,eligible,Pool.COMBAT);
    }
    static Result find(EntityDrive drive,Vec3 start,Vec3 end,Predicate<Entity> eligible,Pool pool){
        Sweep sweep=prepare(drive,start,end);
        if(sweep==null)return new Result(false,null,0);
        AABB broad=sweep.bounds().inflate(WaveMeshSweep.HIT_PADDING+WALL_EPS);
        if(!loaded(drive,broad))return new Result(false,null,0);
        List<Entity> candidates=drive.level().getEntities(drive,broad,eligible);
        var triangles=sweep.mesh().triangles();
        if(candidates.size()>MAX_CANDIDATES||!WaveBudget.take(drive,pool,Work.TRIANGLES,candidates.size()*triangles.size())){
            WaveBudget.fallback(drive);return new Result(false,null,0);
        }
        Vec3 delta=sweep.delta();var movement=v(delta);
        double best=Double.POSITIVE_INFINITY;Entity chosen=null;Vec3 point=null;
        boolean clip=!drive.isNoClip();
        for(Entity entity:candidates){
            AABB box=entity.getBoundingBox();
            var bounds=relative(box,start).expanded(WaveMeshSweep.HIT_PADDING);
            var query=WaveMeshSweep.QueryBox.of(bounds);
            for(var triangle:triangles){
                double t=triangle.time(movement,query);
                if(!Double.isFinite(t)||t>best||(t==best&&chosen!=null&&entity.getId()>=chosen.getId()))continue;
                var witness=triangle.point(movement,bounds,t);
                if(witness==null)continue;
                Vec3 at=start.add(v(witness)),nearest=nearest(box,at);
                if(clip){
                    if(!WaveBudget.take(drive,pool,Work.RAYS,2)){
                        WaveBudget.fallback(drive);return new Result(false,null,0);
                    }
                    if(!unobstructed(drive,at,nearest)||!unobstructed(drive,start.add(delta.scale(t)),at))continue;
                }
                best=t;chosen=entity;point=nearest;
            }
        }
        return new Result(true,chosen==null?null:new EntityHitResult(chosen,point),chosen==null?0:best);
    }
}
