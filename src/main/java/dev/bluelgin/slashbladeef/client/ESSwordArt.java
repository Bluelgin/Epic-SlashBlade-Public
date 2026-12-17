package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.combat.ability.sword.SwordKind;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordNetwork;
import net.minecraft.world.phys.Vec3;

/** Energy over the native model. Native renderer owns custom models, textures and embed poses. */
final class ESSwordArt {
    static void draw(ESCombatMesh mesh, SwordNetwork.Marker marker, Vec3 origin, Vec3 forward,
                     Vec3[] history, int samples, double time, int quality, boolean core) {
        SwordKind kind = marker.state().kind();
        boolean flight = marker.phase() == SwordKind.Phase.FLIGHT;
        boolean armed = marker.phase() == SwordKind.Phase.ARMED;
        boolean anchored = marker.phase() == SwordKind.Phase.EMBEDDED || marker.phase() == SwordKind.Phase.GROUNDED;
        int color = marker.color() & 0xffffff;
        Vec3 side = ESCombatMesh.perpendicular(forward);
        Vec3 normal = forward.cross(side);
        double roll=Math.toRadians(marker.roll());
        side=side.scale(Math.cos(roll)).add(normal.scale(Math.sin(roll)));
        normal=forward.cross(side);
        if (anchored) {
            if (core) mesh.softRibbon(origin, origin.add(normal.scale(.26)), side.scale(.024), 0, color, .65, 0);
            return;
        }
        double reach = switch (kind) {
            case BASIC -> .55;
            case SPIRAL -> .42;
            case STORM -> .58;
            case BLISTERING -> .49;
            case HEAVY_RAIN -> .72;
        };
        double width=switch(kind) {
            case BASIC -> .044;
            case SPIRAL -> .052;
            case STORM -> .041;
            case BLISTERING -> .037;
            case HEAVY_RAIN -> .058;
        };
        Vec3 root=origin.subtract(forward.scale(.07));
        Vec3 shoulder=origin.add(forward.scale(reach*.62));
        Vec3 tip=origin.add(forward.scale(reach));
        Vec3 guard=origin.subtract(forward.scale(.16));
        if (!core) {
            // Long blade faces and a needle tip retain a weapon silhouette.
            mesh.featheredRibbon(root,shoulder,side.scale(width),side.scale(width*.72),color,.28,.22,0,.65f,0);
            mesh.featheredRibbon(shoulder,tip,side.scale(width*.72),Vec3.ZERO,color,.22,0,.65f,1,0);
            mesh.featheredRibbon(root,tip,normal.scale(width*.45),Vec3.ZERO,color,.22,0,0,1,0);
            return;
        }
        mesh.softRibbon(root,tip,normal.scale(.012),0,ESCombatMesh.highlight(color),.74,.12);
        mesh.softRibbon(guard.subtract(side.scale(width*1.7)),guard.add(side.scale(width*1.7)),
            forward.scale(.014),1,color,.51,.51);
        mesh.softRibbon(guard,guard.subtract(forward.scale(.16)),normal.scale(.016),.55,color,.42,.08);
        if (flight) {
            Vec3 start = origin;
            int limit = switch (kind) {
                case BASIC, STORM -> 5;
                case SPIRAL -> 4;
                case BLISTERING -> 3;
                case HEAVY_RAIN -> 7;
            };
            int count = Math.min(samples, quality==0 ? 2 : quality==1 ? Math.min(4,limit) : limit);
            double trailWidth = kind==SwordKind.HEAVY_RAIN ? .09 : kind==SwordKind.BLISTERING ? .042 : .067;
            for (int i = 0; i < count; i++) {
                Vec3 end = history[i];
                double fade = 1 - i / (double)count;
                if (start.distanceToSqr(end) > .0001) {
                    Vec3 cross = ESCombatMesh.perpendicular(start.subtract(end).normalize());
                    mesh.softRibbon(start, end, cross.scale(trailWidth*fade), .64, color, .61*fade, .24*fade);
                    if (quality >= 1)
                        mesh.softRibbon(start,end,start.subtract(end).normalize().cross(cross).scale(trailWidth*.75*fade),
                            .45,color,.49*fade,0);
                }
                start = end;
            }
        } else {
            // Carrier/target placement and detach remain entirely native.
            double cadence = .5+.5*Math.sin(time*.45 + marker.state().index()*1.37);
            Vec3 start = origin.subtract(forward.scale(reach*.43));
            Vec3 end = origin.add(forward.scale(reach*(armed ? 1.32 : 1)));
            double alpha = armed ? .89 : .28+.36*cadence;
            mesh.softRibbon(start, end, side.scale(.045), .05, ESCombatMesh.highlight(color), alpha, alpha*.48);
            if (quality > 0) {
                Vec3 offset = switch (kind) {
                    case SPIRAL -> side;
                    case STORM -> forward;
                    case BLISTERING -> normal;
                    case HEAVY_RAIN -> side.add(normal).normalize();
                    default -> normal;
                };
                Vec3 transverse = kind == SwordKind.STORM ? side : forward;
                mesh.softRibbon(origin.add(offset.scale(.28)), origin.subtract(offset.scale(.28)),
                    transverse.scale(.046), .4, color, .64, .12);
                if (quality>=2 && (kind==SwordKind.SPIRAL || kind==SwordKind.HEAVY_RAIN)) {
                    Vec3 rear=origin.subtract(forward.scale(.29));
                    mesh.softRibbon(rear.add(side.scale(.20)),rear.add(normal.scale(.18)),
                        forward.scale(.024),.4,color,.57,.18);
                    mesh.softRibbon(rear.subtract(side.scale(.20)),rear.subtract(normal.scale(.18)),
                        forward.scale(.024),.4,color,.57,.18);
                }
            }
        }
    }

    private ESSwordArt() {}
}
