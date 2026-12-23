package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.gamerules.GameRules;

/**
 * An enderman only passing by takes family's anchor in as one of the nest would, and goes on its
 * way after. With mob griefing off it sets nothing down, and brings the anchor back.
 */
public final class AnchorPassedOn implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);
			session.onServer(server -> {
				den.befriend(den.player().getUUID(), Tier.FAMILY);
				den.resident.setNoAi(true);
				den.resident.snapTo(den.nest.origin.getX() + 0.5, den.nest.origin.getY() + 1, den.nest.origin.getZ() + 0.5, 0F, 0F);
				// The one that does the dealing, from here on.
				den.resident = EntityTypes.ENDERMAN.create(den.end(), EntitySpawnReason.COMMAND);
				den.resident.snapTo(den.pad.getX() + 0.5, den.pad.getY(), den.pad.getZ() + 0.5, 0F, 0F);
				den.end().addFreshEntity(den.resident);
				den.ready();
				server.overworld().getGameRules().set(GameRules.MOB_GRIEFING, false, server);
				den.throwIn(Den.named(1));
			});
			check(den.until(100, () -> Nesting.keeper(den.resident) != null && Stage.keeper(den.resident).hasAnchor()), "an enderman passing by left an anchor lying");
			check(den.until(900, () -> den.givenBack() == 1), "with mob griefing off, family's anchor never came back");
			session.onServer(server -> {
				check(den.standing().isEmpty(), "with mob griefing off, an anchor was set down; " + den.whereabouts());
				server.overworld().getGameRules().set(GameRules.MOB_GRIEFING, true, server);
				den.ready();
				den.throwIn(Den.named(1));
			});
			check(den.until(900, () -> den.standing().size() == 1), "an enderman passing by did not set family's anchor down");
			check(den.until(Keeper.VISIT_LINGER + 60, () -> Nesting.keeper(den.resident) == null), "an enderman passing by stayed on at the nest");
			session.onServer(server -> check(den.givenBack() == 0 && den.otherThings().isEmpty(), "an anchor set down left something over; " + den.whereabouts()));
			Den.done();
		});
	}
}
