package justfatlard.endermen_nests.mixin;

import justfatlard.endermen_nests.adoption.NestAnchor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {

	/** The game asks only whether the anchor works, never for whom. */
	@Inject(method = "findRespawnPositionAndUseSpawnBlock", at = @At("HEAD"), cancellable = true)
	private void endermenNests$familyOnly(boolean died, TeleportTransition.PostTeleportTransition then,
			CallbackInfoReturnable<TeleportTransition> cir) {
		TeleportTransition elsewhere = NestAnchor.elsewhere((ServerPlayer) (Object) this, died, then);
		if (elsewhere != null) cir.setReturnValue(elsewhere);
	}
}
