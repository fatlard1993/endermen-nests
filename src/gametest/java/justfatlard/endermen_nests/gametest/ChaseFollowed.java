package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import justfatlard.endermen_nests.chase.Chase;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;

/**
 * Led there: it waits where it is until somebody catches up, waits a little for the rest of a group,
 * keeps to it in daylight, and over the stronghold puts the eye in the ground and is any enderman again.
 */
public final class ChaseFollowed implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			Wild wild = new Wild(context, world);
			waits(wild);
			group(wild);
			arrives(wild);
		} finally {
			Wild.done();
		}
		context.waitTicks(10);
	}

	/** By day, in the open, where any other enderman would be blinking about. */
	private static void waits(Wild wild) {
		wild.setOff(wild.start.offset(400, 0, 0));
		wild.time("noon", true);
		BlockPos[] at = new BlockPos[1];
		wild.onServer(server -> {
			at[0] = wild.enderman.blockPosition();
			check(Wild.across(at[0], wild.player().blockPosition()) > Chase.CAUGHT_UP, "it only went to " + at[0] + ", still beside the player");
			// Long enough since it last had a target for daylight to drive it off.
			wild.enderman.tickCount = 5000;
		});
		wild.context.waitTicks(300);
		wild.onServer(server -> {
			check(wild.leading(), "it gave up on somebody who had not caught up; " + wild.whereabouts());
			check(wild.enderman.blockPosition().equals(at[0]), "it did not wait at " + at[0] + " for somebody to catch up; " + wild.whereabouts());
			check(wild.enderman.requiresCustomPersistence(), "it may despawn with somebody's eye while they catch up");
			wild.playerTo(at[0].west(6));
		});
		check(wild.until(100, () -> wild.chase() != null && wild.chase().hops() == 2), "somebody caught up and it did not hop on; " + wild.whereabouts());
		wild.time("midnight", false);
	}

	private static void group(Wild wild) {
		wild.setOff(wild.start.offset(400, 0, 0));
		FakePlayer[] friend = new FakePlayer[1];
		wild.onServer(server -> {
			friend[0] = FakePlayer.get(wild.level(), new GameProfile(new UUID(7, 7), "Friend"));
			friend[0].snapTo(wild.enderman.getX() - 5, wild.enderman.getY(), wild.enderman.getZ(), 0F, 90F);
			wild.level().addNewPlayer(friend[0]);
		});
		// The friend, who threw nothing, has caught up; the one who threw the eye is near enough not to be waited for.
		check(wild.until(100, () -> wild.chase().hops() == 2), "somebody who threw no eye caught up, and it did not hop on; " + wild.whereabouts());
		// Now one of the two is with it, and the other well behind.
		wild.onServer(server -> friend[0].snapTo(wild.enderman.getX() - 5, wild.enderman.getY(), wild.enderman.getZ(), 0F, 90F));
		wild.context.waitTicks(Chase.WAIT_FOR_OTHERS - 60);
		wild.onServer(server -> check(wild.chase().hops() == 2, "it left one of the group behind without a wait; " + wild.whereabouts()));
		check(wild.until(120, () -> wild.chase().hops() == 3), "it waited on for one of a group and never went on with the other; " + wild.whereabouts());
		wild.onServer(server -> friend[0].discard());
		wild.context.waitTicks(5);
	}

	private static void arrives(Wild wild) {
		BlockPos target = wild.start.offset(90, 0, 20);
		wild.setOff(target);
		for (int hop = 0; hop < 12; hop++) {
			boolean[] over = new boolean[1];
			wild.onServer(server -> {
				over[0] = wild.chase() == null || wild.chase().isSinking();
				if (!over[0]) wild.playerTo(wild.enderman.blockPosition().west(4));
			});
			if (over[0]) break;
			int[] hops = new int[1];
			wild.onServer(server -> hops[0] = wild.chase().hops());
			wild.until(60, () -> wild.chase() == null || wild.chase().isSinking() || wild.chase().hops() > hops[0]);
		}
		wild.onServer(server -> {
			check(wild.chase() != null && wild.chase().isSinking(), "led all the way, and nothing happened there; " + wild.whereabouts());
			check(Wild.across(wild.enderman.blockPosition(), target) <= Chase.THERE, "it stopped short of " + target + "; " + wild.whereabouts());
			check(Wild.across(wild.chase().target(), target) < 1, "the eye went into the ground at " + wild.chase().target() + ", not over " + target);
			check(wild.level().getBlockState(wild.chase().target()).isAir() && !wild.level().getBlockState(wild.chase().target().below()).isAir(),
				"the eye went in at " + wild.chase().target() + ", which is not on top of the ground");
		});
		check(wild.until(Chase.SINK + 40, () -> wild.chase() == null), "the finish never ended; " + wild.whereabouts());
		wild.onServer(server -> {
			check(wild.eyesAbout() == 0, "the eye was spent on the way, and there are " + wild.eyesAbout() + " about");
			check(!wild.enderman.isRemoved() && !wild.enderman.requiresCustomPersistence(), "it is not any enderman again; " + wild.whereabouts());
		});
	}
}
