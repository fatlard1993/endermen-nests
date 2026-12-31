package justfatlard.endermen_nests;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Land that can be read this moment. The game's own checks also say yes to land still being made, and reading that stops the server until it is. */
public final class Land {
	private Land() {}

	public static boolean here(ServerLevel level, BlockPos pos) {
		return here(level, pos.getX(), pos.getZ());
	}

	public static boolean here(ServerLevel level, int x, int z) {
		return level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
	}

	/** With this many blocks on every side. Changing a block reads the ones beside it, so that wants 1. */
	public static boolean around(ServerLevel level, BlockPos pos, int reach) {
		for (int x = pos.getX() - reach >> 4; x <= pos.getX() + reach >> 4; x++) {
			for (int z = pos.getZ() - reach >> 4; z <= pos.getZ() + reach >> 4; z++) {
				if (level.getChunkSource().getChunkNow(x, z) == null) return false;
			}
		}
		return true;
	}
}
