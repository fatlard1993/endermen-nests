package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * An enderman home with a block looks for where its nest grows next without going over the whole of a
 * warren for it, and without stopping the server to make the land its far rooms are on; and what it
 * finds is every spot a look at each block of the nest finds, no more and no fewer.
 */
public final class GrowsWithoutStalling implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			bands();
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				NestLayout nest = Stage.build(level, NestKind.WARREN, session.player().blockPosition().offset(0, 40, 40), 777L);
				Enderman resident = Stage.residents(level, nest).getFirst();
				Set<BlockPos> want = everyBlock(level, nest);
				List<BlockPos> found = Stage.keeper(resident).growthSpots(level);
				check(want.size() > 5, "only " + want.size() + " spots to grow at: the scene is wrong");
				check(found.size() == want.size() && want.equals(new HashSet<>(found)), "a warren grows at " + found.size() + " spots, not the " + want.size() + " it has");

				BlockPos far = new BlockPos(200_000, 120, 8);
				level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(far), 2);
				level.getChunkSource().tick(() -> false, false);
				check(level.isLoaded(far) && !made(level, far), "the far land is not on its way, so this shows nothing");
				BlockPos here = session.player().blockPosition().above(20);
				Enderman away = Nesting.spawnResident(level, here, new NestLayout(NestKind.DEN, far, 99L), null, level.getRandom());
				Keeper keeper = Stage.keeper(away);
				check(keeper != null && keeper.nest() != null, "no resident of the far nest: the scene is wrong");
				boolean none = keeper.growthSpots(level).isEmpty();
				away.discard();
				check(!made(level, far), "looking for where a far nest grows stopped the server to make the land");
				check(none, "a nest on land not there has somewhere to grow");
			});
			System.out.println("[endermen-nests test] PASSED GrowsWithoutStalling");
		});
	}

	/** Dens and warrens of every size: the bands hold every growing spot, and are a small part of the nest. */
	private static void bands() {
		for (long seed = 0; seed < 12; seed++) {
			NestLayout nest = new NestLayout(seed % 4 == 0 ? NestKind.DEN : NestKind.WARREN, new BlockPos(500, 60, -500), seed * 7919L + 13, Integer.MAX_VALUE, (int) (seed % 3) * 20);
			BoundingBox box = nest.box();
			Set<BlockPos> looked = new HashSet<>();
			for (int y = box.minY(); y <= box.maxY(); y++) nest.bandsAt(y, looked::add);
			long size = 0;
			for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
				size++;
				check(!nest.growth(pos.getX(), pos.getY(), pos.getZ()) || looked.contains(pos), "nest " + seed + " grows at " + pos.toShortString() + ", which is not in a band");
			}
			check(looked.size() < size / 5, "nest " + seed + " has " + looked.size() + " of its " + size + " blocks looked at");
		}
	}

	/** The rule as it reads: the lowest height with an empty spot that rests on something, and the one above it. */
	private static Set<BlockPos> everyBlock(ServerLevel level, NestLayout nest) {
		BoundingBox box = nest.box();
		Set<BlockPos> spots = new HashSet<>();
		int lowest = Integer.MAX_VALUE;
		for (int y = box.minY(); y <= box.maxY() && (spots.isEmpty() || y <= lowest + 1); y++) {
			for (BlockPos pos : BlockPos.betweenClosed(box.minX(), y, box.minZ(), box.maxX(), y, box.maxZ())) {
				if (!nest.growth(pos.getX(), y, pos.getZ()) || !level.getBlockState(pos).isAir() || !rests(level, pos)) continue;
				lowest = Math.min(lowest, y);
				spots.add(pos.immutable());
			}
		}
		return spots;
	}

	private static boolean rests(ServerLevel level, BlockPos pos) {
		BlockPos below = pos.below();
		if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return true;
		if (!level.getBlockState(below).isSolid()) return false;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if (level.getBlockState(pos.relative(side)).isFaceSturdy(level, pos.relative(side), side.getOpposite())) return true;
		}
		return false;
	}

	private static boolean made(ServerLevel level, BlockPos at) {
		return level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null;
	}
}
