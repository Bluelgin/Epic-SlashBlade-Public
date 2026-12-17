package dev.bluelgin.slashbladeef.combat.ability.sword;

import net.minecraft.world.phys.Vec3;

/** Only nonpiercing detached basic flight can be safely returned through
 * the pinned native tick. Mounted, forced, embedded or piercing hits
 * are intercepted, never teleported into an unchecked new flight. */
public final class SwordReflection {
    public static final int MAX_REFLECTIONS=2;
    private SwordReflection(){}
    public static boolean eligible(SwordKind kind,SwordKind.Phase phase,int pierce,boolean noClip,
                                   int prior,boolean nativeCollision,Vec3 motion){
        if(kind!=SwordKind.BASIC||phase!=SwordKind.Phase.FLIGHT||pierce!=0||noClip
                ||prior<0||prior>=MAX_REFLECTIONS||!nativeCollision||motion==null)return false;
        double sq=motion.lengthSqr();
        return Double.isFinite(sq)&&sq>=.01&&sq<=256;
    }
    public static Vec3 reversed(Vec3 motion){return motion.scale(-.8);}
}
