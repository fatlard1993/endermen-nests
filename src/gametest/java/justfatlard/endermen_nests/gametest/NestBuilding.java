package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.NestPiece;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.EntityTypes;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Dens and warrens as the readme describes them, built through the piece worldgen places: built
 * only of blocks endermen can pick up, a way in from outside to every stash, each stash a barrel
 * carrying its hoard unrolled, a warren with exactly one treasure barrel, and the residents inside,
 * at home and holding something. On an island eight deep a warren's rooms go on it, into it, through
 * it and out under it, each one walked to from the door; on one thirty deep, as most are, a warren's
 * well goes down through it to rooms hanging underneath, walked to down the well's ramp. And the same nest built a chunk at a time
 * comes out block for block the nest built in one go, since worldgen builds it a chunk at a time.
 */
public final class NestBuilding implements FabricClientGameTest {
	/** How deep the island under each nest is: thin, as the outer islands' edges are. */
	private static final int ISLAND = 8;

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> session.onServer(server -> {
			ServerLevel level = server.overworld();
			Player player = session.player();
			BlockPos here = player.blockPosition().above(40);
			int warrens = 0;
			int largest = 0;
			int dug = 0;
			int hanging = 0;
			for (int i = 0; i < 6; i++) {
				NestKind kind = i % 2 == 0 ? NestKind.DEN : NestKind.WARREN;
				long seed = 20261212L + i * 7919L;
				// Each on the same spot, cleared after: a colony is too wide to set six side by side.
				NestLayout layout = Stage.build(level, kind, here, seed, ISLAND);
				String what = kind.id + " " + i;
				walls(level, layout, what);
				stashes(level, layout, player, what);
				reachable(level, layout, what);
				headroom(level, layout, what);
				residents(level, layout, what);
				if (kind == NestKind.WARREN) {
					warrens++;
					check(layout.chambers.size() >= 3, what + " has " + layout.chambers.size() + " chambers, not a hall and two rooms or more");
					largest = Math.max(largest, layout.chambers.size());
					for (NestLayout.Chamber c : layout.chambers) {
						if (layout.hangs(c)) {
							hanging++;
							check(!level.getBlockState(c.center().below()).isAir(), what + "'s hanging chamber at " + c.center() + " has nothing under its floor");
						} else if (c.center().getY() < here.getY()) dug++;
					}
				} else {
					check(layout.chambers.size() == 1, what + " has " + layout.chambers.size() + " chambers, not one");
				}
				Stage.clear(level, layout.box().inflatedBy(6));
			}
			check(warrens == 3, "built " + warrens + " warrens");
			check(largest >= 10, "the biggest warren built has " + largest + " chambers, which is no colony");
			check(dug > 0 && hanging > 0, "the warrens have " + dug + " chambers dug lower and " + hanging + " hanging under the island");
			// High enough for the well's room to hang over y 2, where the End's world ends.
			through(level, here.atY(110));
			chunkByChunk(level, here.offset(-30, 0, 40));
		}));
	}

	/**
	 * Built only of what endermen can carry: every block of it but the stash barrels is
	 * {@code enderman_holdable}, eight kinds at least, no hole in a wall and no sand or gravel
	 * hanging over air.
	 */
	private static void walls(ServerLevel level, NestLayout layout, String what) {
		Map<Block, Integer> kinds = new HashMap<>();
		BoundingBox box = layout.box();
		for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			BlockState state = level.getBlockState(pos);
			if (layout.cell(pos.getX(), pos.getY(), pos.getZ()) == NestLayout.Cell.SHELL) {
				check(!state.isAir(), what + " has a hole in its wall at " + pos);
				kinds.merge(state.getBlock(), 1, Integer::sum);
			}
			if (state.isAir() || state.is(Blocks.BARREL)) continue;
			// The island it stands on, round it.
			if (state.is(Blocks.END_STONE) && layout.cell(pos.getX(), pos.getY(), pos.getZ()) == NestLayout.Cell.OUTSIDE) continue;
			check(state.is(BlockTags.ENDERMAN_HOLDABLE), what + " has " + state + " at " + pos + ", which no enderman could have carried");
			check(!(state.getBlock() instanceof FallingBlock) || !level.getBlockState(pos.below()).isAir(),
				what + " has " + state + " over air at " + pos);
		}
		check(kinds.size() >= 8, what + "'s walls are only " + kinds.keySet());
	}

	/** Each stash a barrel, carrying its hoard unrolled, that rolls to something. */
	private static void stashes(ServerLevel level, NestLayout layout, Player player, String what) {
		int treasure = 0;
		for (NestLayout.Stash stash : layout.stashes) {
			check(level.getBlockState(stash.pos()).is(Blocks.BARREL), what + " has " + level.getBlockState(stash.pos()) + " for a stash");
			BarrelBlockEntity barrel = (BarrelBlockEntity) level.getBlockEntity(stash.pos());
			check(stash.loot().equals(barrel.getLootTable()), what + "'s barrel carries " + barrel.getLootTable());
			if (stash.loot().equals(NestKind.WARREN_HOARD)) treasure++;
			barrel.unpackLootTable(player);
			check(!barrel.isEmpty(), what + "'s stash rolled to nothing");
		}
		check(!layout.stashes.isEmpty() && layout.stashes.size() <= layout.chambers.size(),
			what + " has " + layout.stashes.size() + " stashes in " + layout.chambers.size() + " chambers");
		check(treasure == (layout.kind == NestKind.WARREN ? 1 : 0), what + " has " + treasure + " treasure barrels");
	}

	/**
	 * Every stash, and the middle of every chamber's floor, can be walked to from outside the way in:
	 * through two-high gaps over solid floor, a step up or down at a time.
	 */
	private static void reachable(ServerLevel level, NestLayout layout, String what) {
		int y = layout.origin.getY() + 1;
		BlockPos start = layout.origin.relative(layout.entrance, layout.hall() + 2).atY(y);
		check(open(level, start), what + " has no open ground outside its way in at " + start);
		Set<BlockPos> seen = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		queue.add(start);
		seen.add(start);
		BoundingBox box = layout.box().inflatedBy(3);
		while (!queue.isEmpty()) {
			BlockPos at = queue.poll();
			for (Direction d : Direction.Plane.HORIZONTAL) {
				for (int dy = -1; dy <= 1; dy++) {
					BlockPos next = at.relative(d).above(dy);
					if (!box.isInside(next) || seen.contains(next) || !open(level, next)) continue;
					seen.add(next);
					queue.add(next);
				}
			}
		}
		for (NestLayout.Stash stash : layout.stashes) {
			boolean beside = false;
			for (Direction d : Direction.Plane.HORIZONTAL) beside |= seen.contains(stash.pos().relative(d));
			check(beside, what + "'s stash at " + stash.pos() + " cannot be walked to from outside");
		}
		for (NestLayout.Chamber c : layout.chambers) {
			check(seen.contains(c.center().above()), what + "'s chamber at " + c.center() + " cannot be walked to from outside");
		}
	}

	/**
	 * Room for an enderman, 2.9 blocks tall, over at least half of every chamber's floor: a dome
	 * low enough to keep them to a strip down the middle is a nest they cannot live in.
	 */
	private static void headroom(ServerLevel level, NestLayout layout, String what) {
		for (NestLayout.Chamber chamber : layout.chambers) {
			int y = chamber.center().getY() + 1;
			int floor = 0;
			int tall = 0;
			for (int x = chamber.center().getX() - chamber.radius(); x <= chamber.center().getX() + chamber.radius(); x++) {
				for (int z = chamber.center().getZ() - chamber.radius(); z <= chamber.center().getZ() + chamber.radius(); z++) {
					double flat = Math.pow(x - chamber.center().getX(), 2) + Math.pow(z - chamber.center().getZ(), 2);
					if (flat > Math.pow(chamber.radius() - 0.5, 2) || layout.cell(x, y, z) != NestLayout.Cell.ROOM) continue;
					floor++;
					boolean clear = true;
					for (int dy = 0; dy < 3; dy++) {
						BlockPos pos = new BlockPos(x, y + dy, z);
						clear &= level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
					}
					if (clear) tall++;
				}
			}
			check(tall * 2 >= floor, what + "'s chamber at " + chamber.center() + " has enderman headroom over " + tall + " of "
				+ floor + " floor squares");
		}
	}

	private static boolean open(ServerLevel level, BlockPos pos) {
		return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
			&& level.getBlockState(pos.above()).isAir()
			&& !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty();
	}

	/** The residents the layout asks for, at home, holding something, staying put. */
	private static void residents(ServerLevel level, NestLayout layout, String what) {
		List<Enderman> found = Stage.residents(level, layout);
		check(found.size() == layout.residents.size(), what + " has " + found.size() + " residents, not " + layout.residents.size());
		int least = layout.kind == NestKind.DEN ? 2 : 4;
		check(found.size() >= least, what + " has only " + found.size() + " residents");
		for (Enderman r : found) {
			check(layout.origin.equals(Stage.keeper(r).home()), what + "'s resident calls " + Stage.keeper(r).home() + " home");
			check(r.isPersistenceRequired(), what + "'s resident would despawn");
			check(r.getCarriedBlock() != null, what + "'s resident is holding nothing");
			check(r.hasHome() && r.getHomePosition().equals(layout.origin), what + "'s resident has no home to keep to");
		}
		float grown = (float) layout.residents.size() / layout.population();
		check(grown >= 0.5F && grown <= 0.7F, what + " is " + Math.round(grown * 100) + "% grown, not about 60%");
		List<Enderman> young = Stage.babies(level, layout);
		check(young.size() == layout.young.size() && !young.isEmpty(), what + " has " + young.size() + " young, not " + layout.young.size());
		for (Enderman b : young) {
			check(layout.origin.equals(Stage.keeper(b).home()) && b.hasHome(), what + "'s young one calls " + Stage.keeper(b).home() + " home");
			check(b.isPersistenceRequired(), what + "'s young one would despawn");
			check(b.getType() == EntityTypes.ENDERMAN, what + "'s young one is a " + b.getType() + ", not an enderman");
			check(Math.abs(b.getBbHeight() - EntityTypes.ENDERMAN.getHeight() / 2) < 0.01, what + "'s young one is " + b.getBbHeight() + " tall");
		}
	}

	/** A warren on an island as thick as most outer ones, its well sunk right through to rooms hanging under it. */
	private static void through(ServerLevel level, BlockPos at) {
		NestLayout layout = Stage.build(level, NestKind.WARREN, at, 20300807L, DEEP);
		String what = "the warren on an island " + DEEP + " deep";
		check(!layout.wells.isEmpty(), what + " sank no well");
		NestLayout.Well well = layout.wells.getFirst();
		check(well.bottom() < at.getY() - DEEP, what + "'s well comes out at " + well.bottom() + ", above the underside at " + (at.getY() - DEEP));
		walls(level, layout, what);
		reachable(level, layout, what);
		headroom(level, layout, what);
		residents(level, layout, what);
		long hanging = layout.chambers.stream().filter(layout::hangs).count();
		check(hanging > 0, what + " has no room hanging under it");
		for (NestLayout.Chamber c : layout.chambers) {
			if (layout.hangs(c)) check(!level.getBlockState(c.center().below()).isAir(), what + "'s hanging chamber at " + c.center() + " has nothing under its floor");
		}
		Stage.clear(level, layout.box().inflatedBy(6));
	}

	/** How deep most outer islands are under a nest. */
	private static final int DEEP = 30;

	/**
	 * Worldgen lays a nest down a chunk at a time, each chunk with a random of its own. Built that
	 * way it has to come out the same as built in one go.
	 */
	private static void chunkByChunk(ServerLevel level, BlockPos at) {
		NestKind kind = NestKind.WARREN;
		long seed = 20300807L;
		NestLayout whole = Stage.build(level, kind, at, seed, ISLAND);
		// Counted now: clearing the ground for the second one sends every enderman near it away.
		int young = Stage.babies(level, whole).size();
		int grown = Stage.residents(level, whole).size();
		BlockPos elsewhere = at.offset(whole.box().getXSpan() + 8, 0, 0);
		NestLayout pieced = new NestLayout(kind, elsewhere, seed, Integer.MAX_VALUE, ISLAND);
		BoundingBox box = pieced.box();
		Stage.island(level, pieced);
		NestPiece piece = new NestPiece(pieced);
		int chunks = 0;
		for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
			for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
				ChunkPos chunk = new ChunkPos(cx, cz);
				BoundingBox slice = new BoundingBox(chunk.getMinBlockX(), box.minY(), chunk.getMinBlockZ(),
					chunk.getMaxBlockX(), box.maxY(), chunk.getMaxBlockZ());
				piece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(),
					RandomSource.create(cx * 31L + cz), slice, chunk, elsewhere);
				chunks++;
			}
		}
		check(chunks > 1, "the warren fits in one chunk, which tests nothing");
		int dx = elsewhere.getX() - at.getX();
		BoundingBox wb = whole.box();
		for (BlockPos pos : BlockPos.betweenClosed(wb.minX(), wb.minY(), wb.minZ(), wb.maxX(), wb.maxY(), wb.maxZ())) {
			BlockState a = level.getBlockState(pos);
			BlockState b = level.getBlockState(pos.offset(dx, 0, 0));
			check(a.equals(b), "built a chunk at a time, the warren has " + b + " where it has " + a + " built whole, at " + pos);
		}
		check(young > 0 && young == Stage.babies(level, pieced).size(), "a warren built chunk by chunk has different young");
		check(grown > 0 && grown == Stage.residents(level, pieced).size(),
			"built a chunk at a time, the warren has a different number of residents");
	}
}
