package dev.bluelgin.slashbladeef.combat;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import yesman.epicfight.skill.dodge.DodgeSkill;
import yesman.epicfight.skill.dodge.StepSkill;

/** Learnable EF DODGE slot skill with an ESB identity. */
public final class ESBladeStepSkill extends StepSkill {
    public ESBladeStepSkill(DodgeSkill.Builder builder) {
        super(builder);
    }

    // Until custom choreography is accepted, reuse EF's installed Step icon.
    @OnlyIn(Dist.CLIENT)
    @Override
    public ResourceLocation getSkillTexture() {
        return new ResourceLocation("epicfight", "textures/gui/skills/dodge/step.png");
    }
}
