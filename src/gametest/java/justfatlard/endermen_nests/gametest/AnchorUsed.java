package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.UUID;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.portal.TeleportTransition;

/**
 * A nest's anchor in the End: it does nothing for a stranger and hurts nobody, and brings family
 * back to life beside it for a charge, whether or not its chunk was loaded; empty, or once they are
 * no longer family, it does not. The way out of the End still leads out. One a player places
 * explodes, on the very spot the nest's stood.
 */
public final class AnchorUsed implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);
			ServerLevel[] end = new ServerLevel[1];
			BlockPos[] at = new BlockPos[1];
			session.onServer(server -> {
				end[0] = den.end();
				server.overworld().getGameRules().set(GameRules.IMMEDIATE_RESPAWN, true, server);
				ServerPlayer player = den.player();
				UUID me = player.getUUID();
				den.resident.setNoAi(true);
				at[0] = den.plant(UUID.randomUUID(), 1);
				den.playerTo(at[0].relative(den.nest.entrance, 2));

				den.befriend(me, Tier.NEIGHBOUR);
				player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
				den.use(at[0]);
				check(Den.charge(end[0].getBlockState(at[0])) == 1, "a nest's anchor used by a neighbour is now " + end[0].getBlockState(at[0]));
				check(player.getRespawnConfig() == null, "a nest's anchor took a neighbour's spawn");
				player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLOWSTONE, 3));
				den.use(at[0]);
				check(Den.charge(end[0].getBlockState(at[0])) == 1 && player.getMainHandItem().getCount() == 3, "a neighbour charged a nest's anchor");
				check(end[0].getBlockState(at[0].above()).isAir(), "a neighbour's glowstone was set on a nest's anchor");

				den.befriend(me, Tier.FAMILY);
				den.use(at[0]);
				check(Den.charge(end[0].getBlockState(at[0])) == 2 && player.getMainHandItem().getCount() == 2, "family could not charge their nest's anchor");
				player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
				den.use(at[0]);
				check(end[0].getBlockState(at[0]).is(Blocks.RESPAWN_ANCHOR), "a nest's anchor exploded on its family");
				ServerPlayer.RespawnConfig spawn = player.getRespawnConfig();
				check(spawn != null && spawn.respawnData().pos().equals(at[0]) && spawn.respawnData().dimension() == Level.END, "family's spawn is " + spawn);

				TeleportTransition out = player.findRespawnPositionAndUseSpawnBlock(false, TeleportTransition.DO_NOTHING);
				check(out.newLevel() != end[0], "the way out of the End leads family back to their nest");
				check(!out.missingRespawnBlock(), "leaving the End lost family their spawn");
				check(Den.charge(end[0].getBlockState(at[0])) == 2, "leaving the End spent a charge");
			});

			// From the overworld, with nobody near the nest to keep it loaded.
			leave(den);
			boolean unloaded = false;
			boolean[] loaded = new boolean[1];
			for (int t = 0; t < 600 && !unloaded; t += 10) {
				session.waitTicks(10);
				session.onServer(server -> loaded[0] = end[0].isLoaded(at[0]));
				unloaded = !loaded[0];
			}
			check(unloaded, "the nest never unloaded, so this tells nothing of coming back to it unloaded");
			die(den);
			session.onServer(server -> {
				check(den.player().level() == end[0], "family died and came back in " + den.player().level().dimension());
				check(at[0].closerToCenterThan(den.player().position(), 2.5), "family came back at " + den.player().blockPosition() + ", not by the anchor at " + at[0]);
				check(Den.charge(end[0].getBlockState(at[0])) == 1, "coming back left " + end[0].getBlockState(at[0]) + ", from two charges");
				den.adoptions().ended(den.nest.origin, den.player().getUUID());
			});

			// No longer family: back to the world's spawn, and the charge kept.
			die(den);
			session.onServer(server -> {
				check(den.player().level() != end[0], "somebody no longer family came back to life at the nest");
				check(Den.charge(end[0].getBlockState(at[0])) == 1, "somebody no longer family spent the anchor's charge");
				check(den.player().getRespawnConfig() == null, "somebody no longer family kept their spawn at the nest");

				den.befriend(den.player().getUUID(), Tier.FAMILY);
				Stage.unharmable(den.player());
				den.playerTo(at[0].relative(den.nest.entrance, 2));
				den.use(at[0]);
				check(den.player().getRespawnConfig() != null, "family once more could not take their spawn back");
				end[0].setBlock(at[0], Blocks.RESPAWN_ANCHOR.defaultBlockState(), 3);
			});

			// Empty.
			die(den);
			session.onServer(server -> check(den.player().level() != end[0], "an empty anchor brought somebody back"));

			// Broken, and one of the player's own put where it stood.
			session.onServer(server -> {
				Stage.unharmable(den.player());
				den.playerTo(at[0].relative(den.nest.entrance, 2));
				end[0].setBlock(at[0], Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, 1), 3);
				check(den.adoptions().isNestAnchor(at[0]), "charging the nest's anchor made it somebody else's");
				end[0].destroyBlock(at[0], false);
				end[0].setBlock(at[0], Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, 1), 3);
				den.player().setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
				den.use(at[0]);
				check(!end[0].getBlockState(at[0]).is(Blocks.RESPAWN_ANCHOR), "an anchor a player placed in the End works, where a nest's stood");
				check(end[0].getBlockState(at[0].below()).isAir(), "an anchor a player placed in the End went without a bang");
			});
			Den.done();
		});
	}

	private static void leave(Den den) {
		den.session.onServer(server -> den.player().teleportTo(server.overworld(), 0.5, 100, 0.5, java.util.Set.of(), 0F, 0F, true));
		den.session.waitTicks(10);
	}

	/** Dies, and comes back as the game has it: the client asks, the server finds where. */
	private static void die(Den den) {
		// Nothing hurts a player whose client is still on its way into a dimension.
		check(den.until(200, () -> {
			den.player().kill(den.player().level());
			return den.player().isDeadOrDying();
		}), "the player would not die");
		check(den.until(200, () -> den.player().isAlive() && den.player().getHealth() > 0), "the player never came back to life");
		den.session.waitTicks(20);
	}
}
