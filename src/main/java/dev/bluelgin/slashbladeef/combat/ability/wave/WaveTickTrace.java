package dev.bluelgin.slashbladeef.combat.ability.wave;

/** A trace of actual native tick contacts, not a speculative damage executor.
 * Allows a deferred clash only when neither native wave has already processed
 * a later contact or changed its snapshotted flight. Unknowns fail closed. */
public final class WaveTickTrace {
    private final long tick;
    private final WaveGeometry.V start,motion;
    private double latest=-1;
    private boolean uncertain,complete;
    public WaveTickTrace(long tick,WaveGeometry.V start,WaveGeometry.V motion){
        this.tick=tick;this.start=start;this.motion=motion;
        uncertain=!start.finite()||!motion.finite();
    }
    public void contact(double t){
        if(complete||!Double.isFinite(t)||t<0||t>1){uncertain=true;return;}
        latest=Math.max(latest,t);
    }
    public void uncertain(){uncertain=true;}
    public void complete(){complete=true;}
    public boolean active(){return !complete;}
    public boolean permits(long tick,WaveGeometry.V expectedStart,WaveGeometry.V expectedMotion,WaveGeometry.V actualEnd,double time){
        return complete&&!uncertain&&this.tick==tick&&Double.isFinite(time)&&time>=0&&time<=1
                &&latest<=time+1e-7&&expectedStart.finite()&&expectedMotion.finite()&&actualEnd.finite()
                &&start.sub(expectedStart).length()<1e-6&&motion.sub(expectedMotion).length()<1e-6
                &&actualEnd.sub(start.add(motion)).length()<1e-5;
    }
}
