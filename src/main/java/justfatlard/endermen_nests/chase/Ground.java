package justfatlard.endermen_nests.chase;

import justfatlard.endermen_nests.Land;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** The land's own surface, where somebody walks: under the trees, not on them. Only for chunks already loaded. */
final class Ground {

	private Ground() {}

	static boolean loaded(ServerLevel level, int x, int z) {
		return Land.here(level, x, z);
	}

	/** The block to stand in over the ground at a column, or on its water. */
	static BlockPos at(ServerLevel level, BlockPos column) {
		return new BlockPos(column.getX(), height(level, column.getX(), column.getZ()), column.getZ());
	}

	static int height(ServerLevel level, int x, int z) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
		while (pos.getY() > level.getMinY() && overhead(level.getBlockState(pos))) pos.move(0, -1, 0);
		return pos.getY() + 1;
	}

	/** Part of a tree, or the space under its branches. */
	private static boolean overhead(BlockState state) {
		return state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES) || !state.is(BlockTags.ENTITIES_CAN_TELEPORT_TO) && state.getFluidState().isEmpty();
	}

	/** Over everything at a column, trees and all. */
	static int top(ServerLevel level, int x, int z) {
		return level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
	}
}
