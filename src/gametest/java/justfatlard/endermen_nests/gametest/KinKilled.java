package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import com.mojang.serialization.JsonOps;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enderman;

/**
 * Killing one of a nest's grown endermen costs family their place, and a second costs the rest,
 * whether or not the nest sees it. Not if it came for the player first, unless they had wronged the
 * nest, and not if anything else killed it or it was not the nest's.
 */
public final class KinKilled implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);
			session.onServer(server -> {
				den.resident.setNoAi(true);
				family(den);
				// Far off and out of sight of every one of them.
				den.playerTo(den.nest.origin.below(40));
				kill(den, one(den, den.nest));
				stands(den, Tier.NEIGHBOUR, "killing one of the nest's endermen, unseen");
				kill(den, one(den, den.nest));
				stands(den, Tier.STRANGER, "killing a second");
				den.playerTo(den.pad);

				family(den);
				one(den, den.nest).kill(den.end());
				Enderman other = plain(den);
				Enderman fought = one(den, den.nest);
				fought.hurtServer(den.end(), den.end().damageSources().mobAttack(other), 1000);
				check(!fought.isAlive(), "a resident another mob attacked lived");
				stands(den, Tier.FAMILY, "two of the nest's endermen dying at others' hands");
				kill(den, other);
				kill(den, one(den, new NestLayout(NestKind.DEN, den.pad.below(), 5L)));
				stands(den, Tier.FAMILY, "killing an enderman of no nest and one of another");

				Enderman attacker = one(den, den.nest);
				attacker.setTarget(den.player());
				hit(den, attacker, 1);
				kill(den, attacker);
				stands(den, Tier.FAMILY, "killing one that came for them first");

				Enderman struck = one(den, den.nest);
				hit(den, struck, 1);
				struck.setTarget(den.player());
				kill(den, struck);
				stands(den, Tier.NEIGHBOUR, "killing one they had struck first");

				family(den);
				Enderman guard = one(den, den.nest);
				guard.setTarget(den.player());
				Nesting.keeper(guard).angerAt(den.player());
				check(Keeper.CODEC.encodeStart(JsonOps.INSTANCE, Nesting.keeper(guard)).getOrThrow().toString().contains(den.player().getStringUUID()),
					"an enderman does not save who wronged its nest");
				kill(den, guard);
				stands(den, Tier.NEIGHBOUR, "killing one that came for them over a wrong to its nest");
			});

			// A fight long over is not this one.
			Enderman[] calmed = new Enderman[1];
			session.onServer(server -> {
				family(den);
				calmed[0] = one(den, den.nest);
				calmed[0].setNoAi(false);
				hit(den, calmed[0], 1);
				calmed[0].setLastHurtByMob(null);
				calmed[0].setTarget(null);
				calmed[0].stopBeingAngry();
			});
			session.waitTicks(5);
			session.onServer(server -> {
				calmed[0].setNoAi(true);
				calmed[0].setTarget(den.player());
				kill(den, calmed[0]);
				stands(den, Tier.FAMILY, "killing one that came for them after an old fight was over");
			});
			Den.done();
		});
	}

	private static void family(Den den) {
		den.befriend(den.player().getUUID(), Tier.FAMILY);
	}

	private static Enderman one(Den den, NestLayout of) {
		Enderman enderman = Nesting.spawnResident(den.end(), den.pad, of, null, den.end().getRandom());
		enderman.setNoAi(true);
		return enderman;
	}

	private static Enderman plain(Den den) {
		Enderman enderman = EntityTypes.ENDERMAN.create(den.end(), EntitySpawnReason.COMMAND);
		enderman.snapTo(den.pad.getX() + 0.5, den.pad.getY(), den.pad.getZ() + 0.5, 0F, 0F);
		enderman.setNoAi(true);
		den.end().addFreshEntity(enderman);
		return enderman;
	}

	private static void hit(Den den, Enderman enderman, float damage) {
		enderman.hurtServer(den.end(), den.end().damageSources().playerAttack(den.player()), damage);
	}

	private static void kill(Den den, Enderman enderman) {
		hit(den, enderman, 1000);
		check(!enderman.isAlive(), "an enderman the player killed lived");
	}

	private static void stands(Den den, Tier tier, String after) {
		Tier now = den.adoptions().tier(den.nest.origin, den.player().getUUID());
		check(now == tier, after + " made family a " + now + ", not " + tier);
	}
}
