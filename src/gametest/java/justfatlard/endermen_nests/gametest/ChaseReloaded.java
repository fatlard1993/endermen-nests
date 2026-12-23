package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.UUID;
import justfatlard.endermen_nests.chase.Chase;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enderman;

/** A world saved and opened again in the middle of a chase: the enderman is where it was, with the eye, and leads on. */
public final class ChaseReloaded implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try {
			TestWorldSave save;
			UUID[] who = new UUID[1];
			BlockPos[] at = new BlockPos[2];
			try (TestSingleplayerContext world = context.worldBuilder().create()) {
				Wild wild = new Wild(context, world);
				at[1] = wild.start.offset(400, 0, 0);
				wild.setOff(at[1]);
				wild.onServer(server -> {
					who[0] = wild.enderman.getUUID();
					at[0] = wild.enderman.blockPosition();
				});
				save = world.getWorldSave();
			}
			context.waitTicks(10);
			// It has its target already: a second search would send it somewhere else.
			Chase.useSearch((level, from) -> from.offset(-400, 0, 0));
			try (TestSingleplayerContext world = save.open()) {
				Wild wild = new Wild(context, world);
				wild.context.waitTicks(40);
				wild.onServer(server -> {
					check(wild.level().getEntity(who[0]) instanceof Enderman, "the enderman was gone when the world was opened again");
					wild.enderman = (Enderman) wild.level().getEntity(who[0]);
					check(wild.leading() && at[1].equals(wild.chase().target()), "it forgot where it was going; " + wild.whereabouts());
					check(wild.enderman.blockPosition().equals(at[0]), "it did not wait at " + at[0] + "; " + wild.whereabouts());
					check(wild.enderman.getAttributeValue(Attributes.WAYPOINT_TRANSMIT_RANGE) > 0, "it is off the locator bar since the world was opened again");
					wild.playerTo(at[0].west(5));
				});
				check(wild.until(100, () -> wild.chase() != null && wild.chase().hops() == 2), "it did not lead on; " + wild.whereabouts());
				wild.onServer(server -> wild.enderman.kill(wild.level()));
				wild.context.waitTicks(5);
				wild.onServer(server -> check(wild.eyesAbout() == 1, "after the world was opened again it had " + wild.eyesAbout() + " eyes, not one"));
			}
		} finally {
			Wild.done();
		}
		context.waitTicks(10);
	}
}
