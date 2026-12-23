package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import justfatlard.endermen_nests.chase.Chase;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/**
 * How a chase goes wrong, and where the eye is then: kept by one looked in the eye, until it is
 * killed; let go of by one that is wet or tired of waiting, now and then in pieces; dropped by one killed.
 */
public final class ChaseBroken implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Wild wild = new Wild(context, world);
			BlockPos target = wild.start.offset(400, 0, 0);
			lookedInTheEye(wild, target);
			wet(wild, target);
			rained(wild, target);
			givesUp(wild, target);
			killed(wild, target);
		} finally {
			Wild.done();
		}
		context.waitTicks(10);
	}

	private static void lookedInTheEye(Wild wild, BlockPos target) {
		wild.setOff(target);
		boolean met = wild.until(60, () -> {
			wild.player().lookAt(EntityAnchorArgument.Anchor.EYES, wild.enderman.getEyePosition());
			return wild.enderman.getTarget() == wild.player();
		});
		check(met, "looked in the eye, it did not turn on them; " + wild.whereabouts());
		wild.context.waitTicks(3);
		wild.onServer(server -> {
			check(wild.chase() != null && wild.chase().isKept(), "looked in the eye, it did not call the deal off; " + wild.whereabouts());
			check(wild.eyesAbout() == 0, "looked in the eye, it gave the eye back");
			wild.playerTo(wild.start);
			wild.enderman.kill(wild.level());
		});
		wild.context.waitTicks(5);
		wild.onServer(server -> check(wild.eyesAbout() == 1, "killed for the eye it kept, it dropped " + wild.eyesAbout()));
	}

	private static void wet(Wild wild, BlockPos target) {
		wild.setOff(target);
		wild.onServer(server -> {
			BlockPos feet = wild.enderman.blockPosition();
			for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-1, 0, -1), feet.offset(1, 0, 1))) wild.level().setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
		});
		check(wild.until(20, () -> wild.chase() == null), "standing in water, it kept on; " + wild.whereabouts());
		wild.context.waitTicks(3);
		wild.onServer(server -> check(wild.eyesAbout() == 1, "scattered by water, it let go of " + wild.eyesAbout() + " eyes, not the one it had"));
		wild.onServer(server -> {
			for (BlockPos pos : BlockPos.betweenClosed(wild.start.offset(-60, 0, -60), wild.start.offset(60, 0, 60))) {
				if (!wild.level().getFluidState(pos).isEmpty()) wild.level().setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
			}
		});

		// As a thrown eye breaks now and then, so does one let go of.
		Chase.useBreaks(1);
		wild.setOff(target);
		wild.onServer(server -> wild.level().setBlockAndUpdate(wild.enderman.blockPosition(), Blocks.WATER.defaultBlockState()));
		check(wild.until(20, () -> wild.chase() == null), "standing in water, it kept on; " + wild.whereabouts());
		wild.context.waitTicks(3);
		wild.onServer(server -> check(wild.eyesAbout() == 0, "an eye that was to break came down whole"));
		Chase.useBreaks(0);
	}

	private static void rained(Wild wild, BlockPos target) {
		wild.setOff(target);
		wild.command("weather rain");
		check(wild.until(200, () -> wild.chase() == null), "rained on, it kept on; " + wild.whereabouts());
		wild.context.waitTicks(3);
		wild.onServer(server -> check(wild.eyesAbout() == 1, "scattered by rain, it let go of " + wild.eyesAbout() + " eyes, not the one it had"));
		wild.command("weather clear");
		check(wild.until(200, () -> !wild.level().isRaining()), "the rain never stopped");
	}

	private static void givesUp(Wild wild, BlockPos target) {
		wild.setOff(target);
		Chase.usePatience(80);
		check(wild.until(140, () -> wild.chase() == null), "nobody came, and it never gave up; " + wild.whereabouts());
		wild.context.waitTicks(3);
		wild.onServer(server -> check(wild.eyesAbout() == 1, "tired of waiting, it let go of " + wild.eyesAbout() + " eyes, not the one it had"));
		Chase.usePatience(Chase.PATIENCE);
	}

	private static void killed(Wild wild, BlockPos target) {
		wild.setOff(target);
		wild.onServer(server -> wild.enderman.kill(wild.level()));
		wild.context.waitTicks(5);
		wild.onServer(server -> check(wild.eyesAbout() == 1, "killed on its way, it dropped " + wild.eyesAbout() + " eyes, not the one it had"));
	}
}
