package justfatlard.endermen_nests.mixin;

import justfatlard.endermen_nests.resident.Nesting;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enderman;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Enderman.class)
public abstract class EndermanMixin {

	/** A nest enderman's or a baby's own doings, on the server's tick. */
	@Inject(method = "customServerAiStep", at = @At("TAIL"))
	private void endermenNests$keep(ServerLevel level, CallbackInfo ci) {
		Nesting.tick((Enderman) (Object) this, level);
	}

	/** A baby takes no target: not one it sees, not one that hits it, not one anything hands it. */
	@Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
	private void endermenNests$meek(LivingEntity target, CallbackInfo ci) {
		if (target != null && Nesting.isBaby((Enderman) (Object) this)) ci.cancel();
	}
}
