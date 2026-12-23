package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.List;
import java.util.Set;
import justfatlard.endermen_nests.chase.Chase;
import justfatlard.endermen_nests.chase.Trail;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Real country: a generated world's own stronghold, come at by whichever way has the most forest and
 * hill in it, by somebody who does nothing but walk along the trail with their eyes on it. They get
 * there, without once meeting the enderman's eye, and digging straight down where the eye went in
 * strikes the stronghold.
 *
 * <p>It measures how much of the trail is in plain sight on the way, and leaves pictures of it in the
 * run folder. Whether that is enough to follow happily is for somebody playing it to say.
 */
public final class ChaseOutdoors implements FabricClientGameTest {

	private static final int AWAY = 180;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false)
				.adjustSettings(creation -> creation.setSeed("26121212")).create()) {
			Wild wild = new Wild(context, world);
			BlockPos[] stronghold = new BlockPos[1];
			wild.onServer(server -> {
				ServerLevel level = server.overworld();
				stronghold[0] = level.findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED, wild.start, 100, false);
				BlockPos from = hardestWay(level, stronghold[0]);
				level.getChunk(from);
				wild.start = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, from);
				Stage.unharmable(wild.player());
				wild.playerTo(wild.start);
			});
			world.getConnection().waitForChunksDownload();
			context.waitTicks(20);
			wild.onServer(server -> wild.start = level(wild, wild.start));
			wild.ready();
			wild.onServer(server -> {
				wild.enderman.snapTo(Vec3.atBottomCenterOf(level(wild, wild.start.east(5))));
				ServerPlayer player = wild.player();
				var eye = wild.lay(Wild.eyes(1), wild.enderman.blockPosition().west(), player);
				eye.setPos(wild.enderman.position().add(-1, 0.2, 0));
			});
			check(wild.until(300, () -> wild.chase() != null && wild.chase().hops() == 1), "it never set off; " + wild.whereabouts());

			int pulses = 0, motes = 0, seen = 0, blind = 0, fewest = 99, trees = 0, shots = 0, ticks = 0;
			double climbed = 0;
			int[] now = new int[5];
			double[] rose = new double[1];
			boolean[] over = new boolean[1];
			for (; ticks < 4000 && !over[0]; ticks += 4) {
				boolean measure = ticks % 40 == 0;
				wild.onServer(server -> {
					check(wild.chase() != null && !wild.chase().isKept(), "the deal was off, looking only where the trail led; " + wild.whereabouts());
					over[0] = wild.chase().isSinking();
					if (over[0]) return;
					double was = wild.player().getY();
					follow(wild, now, measure);
					rose[0] = Math.abs(wild.player().getY() - was);
				});
				if (over[0]) break;
				climbed += rose[0];
				if (measure && now[0] > 2) {
					pulses++;
					motes += now[0];
					seen += now[1];
					fewest = Math.min(fewest, now[1]);
					if (now[1] < 3) blind++;
					trees += now[2];
					if (pulses % 3 == 2 && shots < 6) context.takeScreenshot("chase-" + ++shots);
					// The rest of the way by day: purple on green is another matter than purple on black.
					if (shots == 3) wild.time("noon", true);
				}
				context.waitTicks(4);
			}
			System.out.println("[chase] " + ticks + " ticks, " + pulses + " looks, " + seen + " of " + motes + " motes in plain sight, fewest " + fewest
				+ ", under 3 in " + blind + ", the enderman itself in sight in " + trees + " and on landing from " + now[4] + " of " + now[3] + " hops" + ", up and down " + (int) climbed + " blocks");
			check(over[0], "following the trail for " + ticks + " ticks did not get there; " + wild.whereabouts());
			check(seen * 4 >= motes * 3, "under three quarters of the trail was in plain sight: " + seen + " of " + motes);
			check(blind * 10 <= pulses, "at " + blind + " of " + pulses + " looks fewer than three motes were in sight");
			wild.onServer(server -> {
				BlockPos mark = wild.chase().target();
				check(Wild.across(mark, stronghold[0]) < 16, "the finish is at " + mark + ", and the stronghold at " + stronghold[0]);
				boolean below = false;
				for (int y = mark.getY(); y > wild.level().getMinY() && !below; y--) {
					below = wild.level().structureManager().getStructureWithPieceAt(mark.atY(y), StructureTags.EYE_OF_ENDER_LOCATED) != null;
				}
				check(below, "digging straight down at " + mark + " strikes no stronghold");
				wild.player().teleportTo(wild.level(), mark.getX() + 6.5, wild.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, mark.getX() + 6, mark.getZ()), mark.getZ() + 0.5,
					Set.of(), 90F, 10F, true);
				wild.player().lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(mark));
			});
			context.waitTicks(30);
			context.takeScreenshot("chase-finish");
			check(wild.until(Chase.SINK + 40, () -> wild.chase() == null), "the finish never ended; " + wild.whereabouts());
		} finally {
			Wild.done();
		}
		context.waitTicks(10);
	}

	private static BlockPos level(Wild wild, BlockPos at) {
		return wild.level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
	}

	/** One step along the trail as the player sees it, looking at it a little way ahead. */
	private static void follow(Wild wild, int[] now, boolean measure) {
		ServerPlayer player = wild.player();
		List<Vec3> path = wild.chase().isStuck() ? Trail.path(wild.level(), player, wild.enderman, wild.chase().target()) : Trail.path(wild.level(), player, wild.enderman);
		now[0] = path.size();
		if (wild.chase().hops() > now[3]) {
			// Just landed somewhere: could they see where it went?
			now[3] = wild.chase().hops();
			if (Trail.inSight(wild.level(), player, wild.enderman.position().add(0, 2, 0))) now[4]++;
		}
		if (path.isEmpty()) return;
		if (measure) {
			System.out.println("[chase] look: " + wild.whereabouts() + ", " + path.size() + " motes from " + (path.isEmpty() ? null : path.getFirst()));
			now[1] = (int) path.stream().filter(mote -> Trail.inSight(wild.level(), player, mote)).count();
			if (now[1] < 3) {
				System.out.println("[chase] blind: " + now[1] + " of " + now[0] + " in sight at " + player.position() + ", eyes in "
					+ wild.level().getBlockState(BlockPos.containing(player.getEyePosition())) + ", ground at " + level(wild, player.blockPosition()).getY()
					+ ", trail " + path);
			}
			now[2] = Trail.inSight(wild.level(), player, wild.enderman.getEyePosition()) ? 1 : 0;
		}
		Vec3 step = path.getFirst().subtract(player.position()).multiply(1, 0, 1).normalize().scale(1.2);
		Vec3 next = player.position().add(step);
		BlockPos ground = level(wild, BlockPos.containing(next));
		// Round a trunk, as anybody walks.
		double y = ground.getY() - path.getFirst().y > 3 ? player.getY() : ground.getY();
		player.teleportTo(wild.level(), next.x, y, next.z, Set.of(), player.getYRot(), player.getXRot(), false);
		player.lookAt(EntityAnchorArgument.Anchor.EYES, path.get(Math.min(3, path.size() - 1)));
	}

	/** Of sixteen ways to come at it over dry land, the one with the most forest and the most up and down. */
	private static BlockPos hardestWay(ServerLevel level, BlockPos to) {
		var generator = level.getChunkSource().getGenerator();
		var random = level.getChunkSource().randomState();
		BlockPos best = null;
		double hardest = -1;
		for (int way = 0; way < 16; way++) {
			double angle = way * Math.PI / 8;
			double hard = 0;
			int last = 0;
			for (int out = AWAY; out >= 20 && hard >= 0; out -= 20) {
				BlockPos at = to.offset((int) (Math.cos(angle) * out), 0, (int) (Math.sin(angle) * out));
				int high = generator.getFirstFreeHeight(at.getX(), at.getZ(), Heightmap.Types.OCEAN_FLOOR_WG, level, random);
				if (high <= generator.getSeaLevel()) hard = -1;
				else hard += Math.abs(high - last) * (out == AWAY ? 0 : 1) + (level.getBiome(at.atY(high)).is(BiomeTags.IS_FOREST) ? 10 : 0);
				last = high;
			}
			if (hard > hardest) {
				hardest = hard;
				best = to.offset((int) (Math.cos(angle) * AWAY), 0, (int) (Math.sin(angle) * AWAY));
			}
		}
		check(best != null, "no dry way in to the stronghold at " + to);
		System.out.println("[chase] from " + best + " to " + to + ", hardness " + hardest);
		return best;
	}
}
