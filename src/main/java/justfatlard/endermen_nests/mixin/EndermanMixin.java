package justfatlard.endermen_nests.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import justfatlard.endermen_nests.chase.Chases;
import justfatlard.endermen_nests.resident.Nesting;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Enderman.class)
public abstract class EndermanMixin {

	/** A nest enderman's or a baby's own doings, or a chase's, on the server's tick. */
	@Inject(method = "customServerAiStep", at = @At("TAIL"))
	private void endermenNests$keep(ServerLevel level, CallbackInfo ci) {
		Nesting.tick((Enderman) (Object) this, level);
		Chases.tick((Enderman) (Object) this, level);
	}

	/** One leading somebody to a stronghold does so by day as by night. */
	@ModifyExpressionValue(method = "customServerAiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;isBrightOutside()Z"))
	private boolean endermenNests$byDay(boolean bright) {
		return bright && !Chases.isBusy((Enderman) (Object) this);
	}

	/** Nor does it despawn with somebody's eye of ender, however far behind they are. */
	@ModifyReturnValue(method = "requiresCustomPersistence", at = @At("RETURN"))
	private boolean endermenNests$waits(boolean persists) {
		return persists || Chases.isBusy((Enderman) (Object) this);
	}

	/** A baby takes no target: not one it sees, not one that hits it, not one anything hands it. */
	@Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
	private void endermenNests$meek(LivingEntity target, CallbackInfo ci) {
		if (target != null && Nesting.isBaby((Enderman) (Object) this)) ci.cancel();
	}

	/** A nest's endermen do not mind somebody they know looking at them. */
	@ModifyReturnValue(method = "isBeingStaredBy", at = @At("RETURN"))
	private boolean endermenNests$knows(boolean stared, Player player) {
		return stared && !Nesting.letsLook((Enderman) (Object) this, player);
	}

	/** An anchor it was given is dropped as the stack it came as, not as the block it shows in its arms. */
	@Inject(method = "dropCustomDeathLoot", at = @At("HEAD"))
	private void endermenNests$notTwice(ServerLevel level, DamageSource source, boolean byPlayer, CallbackInfo ci) {
		Enderman self = (Enderman) (Object) this;
		if (Nesting.keeper(self) != null && Nesting.keeper(self).hasAnchor()) self.setCarriedBlock(null);
	}
}
