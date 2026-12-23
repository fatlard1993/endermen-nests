package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.UUID;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.monster.Enderman;

/**
 * Robbing the hoard costs family their place, and killing a young one costs anybody everything. The
 * nest keeps the anchor while anybody is family, and with nobody left pulls it up and throws it at
 * whoever gave it, once: when they are back, if they had gone.
 */
public final class FallingOut implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);
			UUID[] who = {null, UUID.randomUUID()};
			BlockPos[] at = new BlockPos[1];

			// Robbing the hoard, in plain view.
			session.onServer(server -> {
				who[0] = den.player().getUUID();
				den.befriend(who[0], Tier.FAMILY);
				den.ready();
				at[0] = den.plant(who[0], 1);
				BlockPos in = den.nest.origin.relative(den.nest.entrance, 2).above();
				den.resident.snapTo(in.getX() + 0.5, in.getY(), in.getZ() + 0.5, 0F, 0F);
				NestLayout.Stash stash = den.nest.stashes.getFirst();
				den.playerTo(stash.pos().relative(stash.facing()));
				den.use(stash.pos());
				check(den.adoptions().tier(den.nest.origin, who[0]) == Tier.NEIGHBOUR,
					"robbing the hoard left family a " + den.adoptions().tier(den.nest.origin, who[0]));
			});
			evicted(den, "robbing the hoard");

			// Killing a young one, and gone before the nest can throw anything.
			session.onServer(server -> {
				den.befriend(who[0], Tier.FAMILY);
				den.ready();
				at[0] = den.plant(who[0], 1);
				// One that dies by the anchor at nobody's hand throws the blocks about it elsewhere, but not that.
				Nesting.spawnBaby(den.end(), at[0].relative(den.nest.entrance), den.nest, den.end().getRandom()).kill(den.end());
				check(den.end().getBlockState(at[0]).is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR), "a young one's death threw the nest's anchor away");
				check(den.adoptions().tier(den.nest.origin, who[0]) == Tier.FAMILY, "a young one's death at nobody's hand cost somebody their place");
				Enderman young = Nesting.spawnBaby(den.end(), den.pad, den.nest, den.end().getRandom());
				young.hurtServer(den.end(), den.end().damageSources().playerAttack(den.player()), 1000);
				check(!young.isAlive(), "the young one lived");
				check(den.adoptions().tier(den.nest.origin, who[0]) == Tier.STRANGER,
					"killing a young one left family a " + den.adoptions().tier(den.nest.origin, who[0]));
				// Off along the pad's level, near enough to keep the nest running.
				BlockPos off = den.nest.origin.relative(den.nest.entrance, 70);
				den.end().setBlock(off, net.minecraft.world.level.block.Blocks.END_STONE.defaultBlockState(), 3);
				den.playerTo(off.above());
				den.resident.setTarget(null);
				den.resident.stopBeingAngry();
			});
			session.waitTicks(100);
			session.onServer(server -> {
				check(den.standing().equals(java.util.List.of(at[0])) && den.givenBack() == 0, "the anchor was pulled up with nobody there to throw it at; " + den.whereabouts());
				den.playerTo(den.pad);
			});
			evicted(den, "killing a young one");

			// Two of the family: one falling out, then the other.
			session.onServer(server -> {
				den.befriend(who[0], Tier.FAMILY);
				den.befriend(who[1], Tier.FAMILY);
				den.ready();
				at[0] = den.plant(who[0], 1);
				den.adoptions().ended(den.nest.origin, who[0]);
			});
			session.waitTicks(60);
			session.onServer(server -> {
				check(den.standing().equals(java.util.List.of(at[0])), "the anchor was pulled up with one of the family left; " + den.whereabouts());
				check(den.adoptions().denies(at[0], who[0]) && !den.adoptions().denies(at[0], who[1]), "the anchor serves the wrong one of two");
				den.adoptions().ended(den.nest.origin, who[1]);
			});
			evicted(den, "the last of the family falling out");
			Den.done();
		});
	}

	/** Pulled up and thrown to the player: the one it was, one of it, and no more later. */
	private static void evicted(Den den, String by) {
		check(den.until(500, () -> den.standing().isEmpty()), "after " + by + " the anchor still stands");
		check(den.until(700, () -> den.givenBack() > 0), "after " + by + " the anchor never came back");
		den.session.waitTicks(30);
		den.session.onServer(server -> check(den.givenBack() == 1 && den.standing().isEmpty() && !Stage.keeper(den.resident).hasAnchor(),
			"after " + by + " there is not one anchor, given back; " + den.whereabouts()));
	}
}
