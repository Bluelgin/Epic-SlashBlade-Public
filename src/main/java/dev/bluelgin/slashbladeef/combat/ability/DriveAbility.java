package dev.bluelgin.slashbladeef.combat.ability;

import net.minecraft.resources.ResourceLocation;

/** Known native active arts, not a weapon classification. */
public final class DriveAbility {
    private DriveAbility() {}
    public static boolean isHorizontal(ResourceLocation id) {
        return id != null && "slashblade".equals(id.getNamespace()) && "drive_horizontal".equals(id.getPath());
    }

    public static boolean isNativeArt(ResourceLocation id) {
        return id!=null&&"slashblade".equals(id.getNamespace())
                &&("drive_horizontal".equals(id.getPath())||"drive_vertical".equals(id.getPath())
                ||"wave_edge".equals(id.getPath()));
    }
}
