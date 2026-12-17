package dev.bluelgin.slashbladeef.client;

import net.minecraft.world.phys.Vec3;

/** One confirmed impact grammar, with a planar fracture variant for a spatial cut. */
final class ESCombatContacts {
    enum Kind { OPEN, CUT_CLOSE, CHILD, ARM, LAUNCH, HIT, WALL, GUARD, PARRY, BREAK, REFLECT, FADE }

    record Accent(Kind kind, Vec3 position, Vec3 direction, int color, boolean spatial, boolean sword, long born) {
        Accent(Kind kind,Vec3 position,Vec3 direction,int color,boolean spatial,long born) {
            this(kind,position,direction,color,spatial,false,born);
        }
        int duration() {
            return switch (kind) {
                case OPEN, ARM, LAUNCH, HIT -> 5;
                case PARRY -> 4;
                case BREAK, CUT_CLOSE, REFLECT -> 10;
                default -> 7;
            };
        }
    }

    static void draw(ESCombatMesh mesh, Accent a, double age, int quality) {
        double progress = age/a.duration();
        if (progress < 0 || progress >= 1) return;
        double fade = (1-progress)*(1-progress);
        Vec3 axis = a.direction.normalize();
        if (axis.lengthSqr() < .5) axis = new Vec3(0,0,1);
        Vec3 side = ESCombatMesh.perpendicular(axis);
        Vec3 up = axis.cross(side);
        double radius = switch (a.kind) {
            case PARRY, REFLECT -> .18+.86*progress;
            case BREAK -> .27+1.25*progress;
            case GUARD -> .2+.5*progress;
            case OPEN, CUT_CLOSE -> 1.06*(1-progress);
            case CHILD -> .48+.3*progress;
            default -> .12+.5*progress;
        };
        boolean ring = switch (a.kind) {
            case GUARD, PARRY, BREAK, REFLECT, OPEN, CUT_CLOSE -> true;
            default -> false;
        };
        int segments = quality == 0 ? 8 : 16;
        if (ring) {
            for (int i = 0; i < segments; i++) {
                if ((a.kind==Kind.BREAK || a.spatial && a.kind==Kind.PARRY) && i%3==1) continue;
                double angle = i*Math.PI*2/segments;
                double next = angle+Math.PI*2/segments;
                Vec3 ray = side.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
                Vec3 nextRay = side.scale(Math.cos(next)).add(up.scale(Math.sin(next)));
                double width = (a.kind == Kind.PARRY ? .035 : .022)*fade;
                if(a.kind==Kind.GUARD && i>segments*3/4) continue;
                mesh.featheredRibbon(a.position.add(ray.scale(radius)),a.position.add(nextRay.scale(radius)),
                    ray.scale(width),nextRay.scale(width),a.color,.83*fade,.74*fade,0,1,0);
            }
        }
        int shards = a.kind==Kind.FADE || a.kind==Kind.ARM ? 2 : quality==0 ? 2 : 4;
        for (int i=0; i<shards; i++) {
            double angle = i*2.399963;
            Vec3 ray = side.scale(Math.cos(angle)).add(up.scale(Math.sin(angle)));
            double travel = radius*(.45+(i%3)*.23);
            Vec3 start = a.position.add(ray.scale(travel));
            Vec3 end = start.add(ray.scale(.12+fade*.24)).add(axis.scale(a.spatial ? .025 : .16));
            mesh.softRibbon(start,end,axis.scale(.024*fade),0,ESCombatMesh.highlight(a.color),fade,0);
        }
        if(a.kind==Kind.HIT || a.kind==Kind.PARRY) {
            double length=a.kind==Kind.PARRY?.43:.26;
            mesh.softRibbon(a.position.subtract(side.scale(length)),a.position.add(side.scale(length)),
                up.scale(.018*fade),.2,ESCombatMesh.highlight(a.color),fade,0);
        }
        if(a.sword && (a.kind==Kind.GUARD || a.kind==Kind.PARRY || a.kind==Kind.BREAK)) {
            for(int i=-1;i<=1;i+=2) {
                Vec3 start=a.position.add(side.scale(i*.1));
                mesh.softRibbon(start,start.add(axis.scale(.32*progress)).add(side.scale(i*.22)),
                    up.scale(.017*fade),0,a.color,.75*fade,0);
            }
        }
        if (a.kind==Kind.REFLECT || a.kind==Kind.LAUNCH) {
            mesh.softRibbon(a.position,a.position.add(axis.scale(.55+progress*.55)),side.scale(.055),
                0, a.color,.83*fade,0);
        }
    }

    private ESCombatContacts() {}
}
