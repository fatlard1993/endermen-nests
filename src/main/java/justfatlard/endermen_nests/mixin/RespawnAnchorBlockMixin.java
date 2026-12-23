package justfatlard.endermen_nests.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import justfatlard.endermen_nests.adoption.Adoptions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RespawnAnchorBlock.class)
public abstract class RespawnAnchorBlockMixin extends Block {

	private RespawnAnchorBlockMixin(Properties properties) {
		super(properties);
	}

	/** An anchor a nest placed works where it stands, in the End as anywhere. */
	@ModifyReturnValue(method = "canSetSpawn", at = @At("RETURN"))
	private static boolean endermenNests$placedByNest(boolean works, ServerLevel level, BlockPos pos) {
		return works || Adoptions.of(level).isNestAnchor(pos);
	}

	/** A new anchor where a nest's stood is nobody's, until the nest says it placed it. */
	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
		super.onPlace(state, level, pos, old, moved);
		if (level instanceof ServerLevel server && !old.is(this)) Adoptions.of(server).forget(pos);
	}
}
