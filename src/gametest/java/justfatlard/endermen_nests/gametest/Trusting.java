package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.UUID;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Trust grows by the day: a stack in one sitting gets nobody anywhere, blocks alone stop at being
 * known, and it takes days lived nearby to be more. Blocks dealt at a nest and time spent by it are
 * what counts. Somebody known may look that nest's endermen in the eye, and no others.
 */
public final class Trusting implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);
			session.onServer(server -> pacing(den));
			dealing(den);
			lookingAt(den);
			Den.done();
		});
	}

	private static void pacing(Den den) {
		Adoptions adoptions = den.adoptions();
		BlockPos home = den.nest.origin;

		UUID rich = UUID.randomUUID();
		for (int i = 0; i < 64; i++) adoptions.dealt(den.nest, rich, true, 1);
		adoptions.near(home, rich, 24000, 1);
		check(adoptions.tier(home, rich) == Tier.STRANGER, "a stack of coveted blocks in one day made a " + adoptions.tier(home, rich));

		// Weeks of blocks, and never there but to throw them.
		for (int day = 2; day < 40; day++) for (int i = 0; i < 64; i++) adoptions.dealt(den.nest, rich, true, day);
		check(adoptions.tier(home, rich) == Tier.KNOWN, "blocks alone, for weeks, made a " + adoptions.tier(home, rich));

		// The same days lived there, by what is dealt.
		int coveted = daysToFamily(den, true);
		int plain = daysToFamily(den, false);
		check(coveted >= 8, "coveted blocks made family in " + coveted + " days");
		check(coveted < plain, "coveted blocks made family in " + coveted + " days, plain ones in " + plain);
		check(plain < 30, "plain blocks took " + plain + " days to make family");
	}

	private static int daysToFamily(Den den, boolean coveted) {
		UUID who = UUID.randomUUID();
		for (int day = 1; day < 100; day++) {
			for (int i = 0; i < 64; i++) den.adoptions().dealt(den.nest, who, coveted, day);
			den.adoptions().near(den.nest.origin, who, 24000, day);
			if (den.adoptions().tier(den.nest.origin, who) == Tier.FAMILY) return day;
		}
		return 100;
	}

	/** Through the enderman and the clock: each day's dealing and time nearby reaches the nest. */
	private static void dealing(Den den) {
		UUID[] who = new UUID[1];
		den.session.onServer(server -> {
			UUID player = den.player().getUUID();
			who[0] = player;
			// One coveted block short of known, with today's dealing not begun.
			den.adoptions().ended(den.nest.origin, player);
			den.adoptions().dealt(den.nest, player, true, 1000);
			den.adoptions().dealt(den.nest, player, true, 1000);
			den.ready();
			den.throwIn(new ItemStack(Items.OBSIDIAN));
		});
		UUID player = who[0];
		boolean known = den.until(200, () -> den.adoptions().tier(den.nest.origin, player) == Tier.KNOWN);
		check(known, "obsidian taken by a resident built no trust");

		// 100 ticks short of the third day lived there, with the trust a neighbour has.
		den.session.onServer(server -> {
			Adoptions adoptions = den.adoptions();
			adoptions.ended(den.nest.origin, player);
			for (int day = 1000; day < 1004; day++) {
				for (int i = 0; i < 2; i++) adoptions.dealt(den.nest, player, true, day);
				if (day < 1002) adoptions.near(den.nest.origin, player, 24000, day);
			}
			adoptions.near(den.nest.origin, player, 11900, Adoptions.day(den.end()));
			check(adoptions.tier(den.nest.origin, player) == Tier.KNOWN, "two days lived there made a neighbour");
		});
		check(den.until(220, () -> den.adoptions().tier(den.nest.origin, player) == Tier.NEIGHBOUR), "time spent beside the nest was not counted");
	}

	private static void lookingAt(Den den) {
		Enderman[] others = new Enderman[2];
		den.session.onServer(server -> {
			den.ready();
			BlockPos beside = den.pad.relative(den.nest.entrance.getClockWise(), 3);
			others[0] = EntityTypes.ENDERMAN.create(den.end(), EntitySpawnReason.COMMAND);
			others[0].snapTo(beside.getX() + 0.5, beside.getY(), beside.getZ() + 0.5, 0F, 0F);
			den.end().addFreshEntity(others[0]);
			BlockPos over = den.pad.relative(den.nest.entrance.getCounterClockWise(), 3);
			others[1] = Nesting.spawnResident(den.end(), over, new NestLayout(NestKind.DEN, over.below(), 5L), null, den.end().getRandom());
		});
		check(!minds(den, den.resident, Tier.KNOWN), "a nest's enderman minded being looked at by somebody it knows");
		check(minds(den, den.resident, Tier.STRANGER), "a nest's enderman did not mind a stranger looking at it");
		check(minds(den, others[0], Tier.FAMILY), "an enderman of no nest did not mind being looked at by another nest's family");
		check(minds(den, others[1], Tier.FAMILY), "one nest's enderman did not mind being looked at by another nest's family");
		den.session.onServer(server -> {
			for (Enderman other : others) other.discard();
		});
	}

	/** Whether it goes for the player for staring at it, for three seconds, as somebody its nest makes that of. */
	private static boolean minds(Den den, Enderman stared, Tier tier) {
		boolean[] minded = new boolean[1];
		den.session.onServer(server -> {
			den.befriend(den.player().getUUID(), tier);
			den.playerTo(den.pad.relative(den.nest.entrance, 6));
			// Left where it strolled to, it can be round the nest and out of sight.
			stared.snapTo(den.pad.getX() + 0.5, den.pad.getY(), den.pad.getZ() + 0.5, 0F, 0F);
			stared.setTarget(null);
			stared.stopBeingAngry();
		});
		for (int t = 0; t < 60 && !minded[0]; t++) {
			den.session.onServer(server -> den.stareAt(stared));
			den.session.waitTicks(1);
			den.session.onServer(server -> minded[0] = stared.getTarget() == den.player());
		}
		den.session.onServer(server -> {
			stared.setTarget(null);
			stared.stopBeingAngry();
			stared.setNoAi(true);
			if (stared == den.resident) stared.setNoAi(false);
		});
		return minded[0];
	}
}
