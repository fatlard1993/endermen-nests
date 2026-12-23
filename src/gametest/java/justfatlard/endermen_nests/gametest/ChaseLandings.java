package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.List;
import justfatlard.endermen_nests.chase.Chase;
import justfatlard.endermen_nests.chase.Trail;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Awkward country: it hops clean over water it could not stand in, and past water too wide for that
 * points the way until somebody has crossed, or gives their eye back; it never loads the ground
 * ahead of anybody; and the trail keeps to the ground, up hill and under trees.
 */
public final class ChaseLandings implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Wild wild = new Wild(context, world);
			trail(wild);
			pastItsEyes(wild);
			water(wild);
		} finally {
			Wild.done();
		}
		context.waitTicks(10);
	}

	private static void fill(Wild wild, BlockPos from, BlockPos to, Block block) {
		for (BlockPos pos : BlockPos.betweenClosed(from, to)) wild.level().setBlock(pos, block.defaultBlockState(), 2);
	}

	private static void trail(Wild wild) {
		wild.ready();
		wild.onServer(server -> {
			BlockPos start = wild.start;
			// A hill in three steps, and a tree in the way on top of it.
			for (int step = 1; step <= 3; step++) {
				fill(wild, start.offset(-4 - step * 4, step - 1, -3), start.offset(-24, step - 1, 3), Blocks.STONE);
			}
			BlockPos tree = start.offset(-19, 3, 0);
			fill(wild, tree, tree.above(5), Blocks.OAK_LOG);
			fill(wild, tree.offset(-2, 4, -2), tree.offset(2, 5, 2), Blocks.OAK_LEAVES);
			fill(wild, tree.above(4), tree.above(5), Blocks.OAK_LOG);
			Vec3 from = Vec3.atBottomCenterOf(start);
			List<Vec3> path = Trail.path(wild.level(), from, Vec3.atBottomCenterOf(start.offset(-24, 3, 0)));
			check(path.size() >= 12, "a trail of " + path.size() + " motes over 24 blocks");
			check(path.getFirst().distanceTo(from) < 4, "the trail starts " + path.getFirst().distanceTo(from) + " blocks from whoever it is for");
			for (Vec3 mote : path) {
				int column = start.getX() - (int) Math.floor(mote.x);
				int ground = start.getY() + (column >= 16 ? 3 : column >= 12 ? 2 : column >= 8 ? 1 : 0);
				double over = mote.y - ground;
				check(over > 0 && over < 2, "the trail is " + over + " blocks over the ground " + column + " blocks along");
			}
			fill(wild, start.offset(-24, 0, -3), start.offset(-8, 9, 3), Blocks.AIR);
		});
	}

	/** Behind a wall the trail is raised to be seen over it, which is how it would come in line with the enderman's face. */
	private static void pastItsEyes(Wild wild) {
		wild.ready();
		wild.onServer(server -> {
			BlockPos start = wild.start;
			fill(wild, start.offset(8, 0, -8), start.offset(8, 1, 8), Blocks.STONE);
			for (int off = 11; off <= 15; off++) {
				wild.enderman.snapTo(start.getX() + off + 0.5, start.getY(), start.getZ() + 0.5, 0F, 0F);
				Vec3 eyes = wild.player().getEyePosition();
				Vec3 face = wild.enderman.getEyePosition().subtract(eyes);
				check(Trail.inSight(wild.level(), wild.player(), wild.enderman.getEyePosition()), "the wall hides the enderman's face, so there is nothing here to test");
				for (List<Vec3> path : List.of(Trail.path(wild.level(), wild.player(), wild.enderman), Trail.path(wild.level(), wild.player(), wild.enderman, start.east(60)))) {
					check(path.size() >= 3, "only " + path.size() + " motes of a trail left, " + off + " blocks from the enderman");
					for (Vec3 mote : path) {
						// Enderman.isBeingStaredBy's own sum.
						check(mote.subtract(eyes).normalize().dot(face.normalize()) <= 1 - 0.025 / face.length(),
							"looking at the trail at " + mote.subtract(Vec3.atBottomCenterOf(start)) + " is looking the enderman in the eye from " + off + " blocks off");
					}
				}
			}
			fill(wild, start.offset(8, 0, -8), start.offset(8, 1, 8), Blocks.AIR);
		});
	}

	private static void water(Wild wild) {
		// A channel right across its way, 40 wide: past any short hop, within a long one.
		wild.onServer(server -> fill(wild, wild.start.offset(12, -1, -50), wild.start.offset(52, -1, 50), Blocks.WATER));
		wild.setOff(wild.start.offset(400, 0, 0));
		wild.onServer(server -> {
			int over = wild.enderman.getBlockX() - wild.start.getX();
			check(over > 52, "with 40 blocks of water ahead it hopped to " + over + " along; " + wild.whereabouts());
		});

		wild.context.runOnClient(client -> {
			client.options.renderDistance().set(5);
			client.options.simulationDistance().set(5);
		});
		// And a sea, with land beyond it within its longest hop, but too far from anybody to be running.
		wild.onServer(server -> {
			fill(wild, wild.start.offset(12, -1, -80), wild.start.offset(89, -1, 80), Blocks.WATER);
		});
		Chase.useSearch((level, at) -> wild.start.offset(400, 0, 0));
		wild.ready();
		wild.onServer(server -> wild.playerTo(wild.start.west(20)));
		check(wild.until(400, () -> !wild.level().isPositionEntityTicking(wild.start.offset(91, 0, 0))), "the far shore never stopped running");
		BlockPos beyond = wild.start.offset(91, 0, 0);
		wild.onServer(server -> {
			check(!wild.level().isPositionEntityTicking(beyond), "the land beyond the sea is running, so there is nothing here to test");
			wild.throwEyes(1);
		});
		check(wild.until(200, () -> wild.chase() != null && wild.chase().target() != null), "it never took the eye; " + wild.whereabouts());
		wild.context.waitTicks(100);
		wild.onServer(server -> {
			check(wild.leading() && wild.chase().isStuck(), "at the shore of a sea it gave up, or is not pointing over it; " + wild.whereabouts());
			check(wild.enderman.getBlockX() < wild.start.getX() + 12, "it went out to sea, or over it to land nobody is near; " + wild.whereabouts());
			// The far shore put back past its longest hop, now that it will run.
			fill(wild, wild.start.offset(90, -1, -80), wild.start.offset(100, -1, 80), Blocks.WATER);
			wild.playerTo(wild.start.offset(76, 0, 0));
		});
		// Somebody across the water, with land by them: it comes over to them.
		check(wild.until(150, () -> wild.chase() == null || wild.enderman.getBlockX() > wild.start.getX() + 100),
			"somebody crossed the water, and it neither came after them nor gave them their eye back; " + wild.whereabouts());
		wild.onServer(server -> check(wild.chase() != null || wild.eyesAbout() == 1, "it gave up on somebody at sea and kept their eye; " + wild.whereabouts()));

		// A stronghold under that sea: whoever gets over it has the finish, with nowhere for the enderman to stand.
		BlockPos under = wild.start.offset(50, 0, 0);
		Chase.useSearch((level, at) -> under);
		wild.ready();
		wild.onServer(server -> wild.throwEyes(1));
		check(wild.until(200, () -> wild.chase() != null && wild.chase().isStuck()), "it found somewhere to land at sea; " + wild.whereabouts());
		wild.onServer(server -> {
			wild.level().setBlock(under.offset(4, -1, 0), Blocks.LILY_PAD.defaultBlockState(), 2);
			wild.playerTo(under.offset(4, 0, 0));
		});
		check(wild.until(60, () -> wild.chase() != null && wild.chase().isSinking()), "somebody got over the stronghold by sea, and there was no finish; " + wild.whereabouts());
	}
}
