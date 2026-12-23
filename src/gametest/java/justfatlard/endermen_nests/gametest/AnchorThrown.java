package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;

/**
 * A respawn anchor thrown to a nest, by what it makes of whoever threw it: hurled back at a
 * stranger, tossed back to somebody it knows, carried in and out again to a neighbour's feet, and
 * set down in the main chamber for family, who are brought a second one back. Whatever comes back
 * is the stack that was thrown, all of it, and nothing is ever paid; an enderman killed holding one
 * drops it.
 */
public final class AnchorThrown implements FabricClientGameTest {

	/** What was seen of one: how long it was held, how near the nest's middle, and how it came back. */
	private static final class Seen {
		int held;
		double nearestMiddle = Double.MAX_VALUE;
		double speed = -1;
		double fromFeet = -1;
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);

			Seen stranger = offer(den, Tier.STRANGER, 2, 2);
			check(stranger.held == 0, "a stranger's anchor was held for " + stranger.held + " ticks, not thrown straight back");
			check(stranger.speed > 0.6, "a stranger's anchor came back at " + stranger.speed + " blocks a tick, not hard");

			Seen known = offer(den, Tier.KNOWN, 2, 2);
			check(known.held >= Keeper.EXAMINE - 5 && known.held <= Keeper.EXAMINE + 10, "an anchor from somebody known was held for " + known.held + " ticks");
			check(known.speed >= 0 && known.speed < 0.4, "an anchor from somebody known came back at " + known.speed + " blocks a tick, not tossed");
			check(known.nearestMiddle > 5, "an anchor from somebody known was carried to " + known.nearestMiddle + " from the middle of the nest");

			Seen neighbour = offer(den, Tier.NEIGHBOUR, 2, 2);
			check(neighbour.nearestMiddle < 4.5, "a neighbour's anchor got no nearer the middle of the nest than " + neighbour.nearestMiddle);
			check(neighbour.held > Keeper.EXAMINE + 40, "a neighbour's anchor was held for only " + neighbour.held + " ticks");
			check(neighbour.fromFeet >= 0 && neighbour.fromFeet < 3.5, "a neighbour's anchor was let go of " + neighbour.fromFeet + " from their feet");
			session.onServer(server -> check(den.standing().isEmpty(), "a neighbour's anchor was set down; " + den.whereabouts()));

			offer(den, Tier.FAMILY, 2, 1);
			BlockPos[] at = new BlockPos[1];
			session.onServer(server -> {
				check(den.standing().size() == 1, "family's anchor was not set down; " + den.whereabouts());
				at[0] = den.standing().getFirst();
				check(at[0].getY() == den.nest.origin.getY() + 1 && at[0].closerThan(den.nest.origin, den.nest.hall() + 1),
					"family's anchor was set down at " + at[0] + ", not on the floor of the main chamber at " + den.nest.origin);
				check(den.adoptions().isNestAnchor(at[0]), "the anchor the nest set down is not its own");
			});

			// The nest has one: a second is taken to see it, and brought back.
			Seen second = offer(den, Tier.FAMILY, 2, 2);
			check(second.nearestMiddle < den.nest.hall(), "family's second anchor was not carried in");
			session.onServer(server -> check(den.standing().equals(java.util.List.of(at[0])), "a second anchor was set down; " + den.whereabouts()));

			killedHolding(den);
			Den.done();
		});
	}

	/** Throws some to the resident as somebody it makes that of, and watches until they are back or placed. */
	private static Seen offer(Den den, Tier tier, int thrown, int back) {
		Seen seen = new Seen();
		boolean[] done = new boolean[1];
		den.session.onServer(server -> {
			den.befriend(den.player().getUUID(), tier);
			den.ready();
			den.throwIn(Den.named(thrown));
		});
		for (int t = 0; t < 900 && !done[0]; t++) {
			den.session.waitTicks(1);
			den.session.onServer(server -> {
				if (Stage.keeper(den.resident).hasAnchor()) {
					seen.held++;
					seen.nearestMiddle = Math.min(seen.nearestMiddle, den.resident.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(den.nest.origin.above())));
				}
				for (ItemEntity item : den.lying()) {
					if (item.getOwner() != den.resident || seen.speed >= 0) continue;
					seen.speed = item.getDeltaMovement().horizontalDistance();
					seen.fromFeet = den.resident.distanceTo(den.player());
				}
				done[0] = seen.speed >= 0;
			});
		}
		den.session.waitTicks(20);
		den.session.onServer(server -> {
			check(!Stage.keeper(den.resident).hasAnchor(), "an anchor from " + tier + " is still in its arms; " + den.whereabouts());
			check(den.givenBack() == back, den.givenBack() + " of " + thrown + " anchors from " + tier + " came back as they were, not " + back + "; " + den.whereabouts());
			check(den.otherThings().isEmpty(), "an anchor from " + tier + " was paid for: " + den.otherThings());
		});
		return seen;
	}

	private static void killedHolding(Den den) {
		den.session.onServer(server -> {
			for (BlockPos at : den.standing()) den.end().removeBlock(at, false);
			den.befriend(den.player().getUUID(), Tier.KNOWN);
			den.ready();
			den.throwIn(Den.named(2));
		});
		check(den.until(100, () -> Stage.keeper(den.resident).hasAnchor()), "a resident never picked up an anchor to be killed with");
		den.session.onServer(server -> den.resident.kill(den.end()));
		den.session.waitTicks(5);
		den.session.onServer(server -> {
			check(den.givenBack() == 2, "a resident killed holding two anchors dropped " + den.givenBack() + "; " + den.whereabouts());
			check(den.otherThings().stream().noneMatch(t -> t.contains("respawn_anchor")), "a resident killed holding an anchor dropped another besides: " + den.otherThings());
		});
	}
}
