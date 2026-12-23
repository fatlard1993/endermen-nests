package justfatlard.endermen_nests.chase;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Where the next hop comes down: dry ground nearer the stronghold, a short way on where it can be, by
 * the way that climbs or drops least and is in sight of whoever follows, and farther only over water or whatever else has no footing.
 * Never past chunks that are loaded and running, so never where nobody has got to yet.
 */
final class Landing {

	private Landing() {}

	/** How far a hop goes, the first that it can. */
	static final int HOP = 24;
	private static final int[] SHORT = {HOP, 18, 12};
	private static final int[] OVER = {34, 46, 60, 76, 92};
	private static final int[] TURNS = {0, 12, -12, 24, -24, 36, -36, 50, -50};
	/** Every hop is at least this much nearer: never back and forth, nor sidling along a shore it could cross. */
	private static final double GAIN = 8;
	/** Up or down this much costs nothing; past it, a block for a block of ground gained. */
	private static final int EASY = 4;
	/** Stands this far off the stronghold's column, so it is not in the way of the finish. */
	private static final int BESIDE = 3;

	/** A landing its follower can see is worth going this much less far for: in a wood, a shorter hop. */
	private static final int SEEN = 14;

	static @Nullable BlockPos find(ServerLevel level, Enderman self, Player follower, Vec3 base, BlockPos target) {
		double left = Chase.across(base, target);
		if (left <= HOP + BESIDE) {
			BlockPos beside = beside(level, self, base, target);
			if (beside != null) return beside;
		}
		BlockPos best = null;
		double most = Double.NEGATIVE_INFINITY;
		for (int reach : SHORT) {
			for (int turn : TURNS) {
				BlockPos spot = ahead(level, self, base, target, left, reach, turn);
				if (spot == null) continue;
				double gained = left - Chase.across(Vec3.atBottomCenterOf(spot), target) - Math.max(0, Math.abs(spot.getY() - base.y) - EASY);
				if (gained + SEEN > most && Trail.inSight(level, follower, Vec3.atBottomCenterOf(spot).add(0, 2, 0))) gained += SEEN;
				if (gained > most) {
					most = gained;
					best = spot;
				}
			}
		}
		if (best != null) return best;
		for (int reach : OVER) {
			for (int turn : TURNS) {
				BlockPos spot = ahead(level, self, base, target, left, reach, turn);
				if (spot != null) return spot;
			}
		}
		return null;
	}

	private static @Nullable BlockPos ahead(ServerLevel level, Enderman self, Vec3 base, BlockPos target, double left, int reach, int turn) {
		if (reach > left + BESIDE) return null;
		double way = Math.atan2(target.getZ() + 0.5 - base.z, target.getX() + 0.5 - base.x) + Math.toRadians(turn);
		BlockPos spot = near(level, self, (int) Math.floor(base.x + Math.cos(way) * reach), (int) Math.floor(base.z + Math.sin(way) * reach));
		return spot != null && Chase.across(Vec3.atBottomCenterOf(spot), target) <= left - GAIN ? spot : null;
	}

	/** On the near side of the column first, so it is between nobody and the spot. */
	private static @Nullable BlockPos beside(ServerLevel level, Enderman self, Vec3 base, BlockPos target) {
		double back = Math.atan2(base.z - target.getZ() - 0.5, base.x - target.getX() - 0.5);
		for (int turn = 0; turn < 360; turn += 45) {
			BlockPos spot = stand(level, self, (int) Math.floor(target.getX() + 0.5 + Math.cos(back + Math.toRadians(turn)) * BESIDE),
				(int) Math.floor(target.getZ() + 0.5 + Math.sin(back + Math.toRadians(turn)) * BESIDE));
			if (spot != null) return spot;
		}
		return null;
	}

	/** A spot at a column or within two of it: in a wood, most columns have a branch in the way. */
	private static @Nullable BlockPos near(ServerLevel level, Enderman self, int x, int z) {
		for (int r = 0; r <= 2; r++) {
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
					BlockPos spot = stand(level, self, x + dx, z + dz);
					if (spot != null) return spot;
				}
			}
		}
		return null;
	}

	/** The ground at a column, if an enderman can stand on it, dry, and would go on ticking there. */
	static @Nullable BlockPos stand(ServerLevel level, Enderman self, int x, int z) {
		if (!Ground.loaded(level, x, z) || !level.isPositionEntityTicking(new BlockPos(x, self.getBlockY(), z))) return null;
		BlockPos spot = new BlockPos(x, Ground.height(level, x, z), z);
		BlockState floor = level.getBlockState(spot.below());
		if (!floor.is(BlockTags.ENTITIES_CAN_TELEPORT_TO) || !floor.getFluidState().isEmpty() || floor.is(BlockTags.ENDERMAN_DOES_NOT_TELEPORT_TO)) return null;
		if (!level.getWorldBorder().isWithinBounds(spot) || level.isRainingAt(spot)) return null;
		var body = self.getDimensions(self.getPose()).makeBoundingBox(Vec3.atBottomCenterOf(spot));
		return level.noCollision(self, body) && !level.containsAnyLiquid(body) ? spot : null;
	}
}
