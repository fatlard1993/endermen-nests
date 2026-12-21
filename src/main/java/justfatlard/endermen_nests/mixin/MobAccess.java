package justfatlard.endermen_nests.mixin;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A nest enderman's goals are put on a vanilla enderman when it loads, so they are reached from outside. */
@Mixin(Mob.class)
public interface MobAccess {
	@Accessor("goalSelector")
	GoalSelector endermenNests$goals();

	@Accessor("targetSelector")
	GoalSelector endermenNests$targets();

	@Accessor("persistenceRequired")
	void endermenNests$setPersistenceRequired(boolean required);

	@Invoker("registerGoals")
	void endermenNests$registerGoals();
}
