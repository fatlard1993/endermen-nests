package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.UUID;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * Closed and opened again, a world still has whom a nest trusts, which anchor is the nest's and who
 * gave it, and in an enderman's arms the anchor it was in the middle of looking over.
 */
public final class AnchorKept implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		UUID family = UUID.randomUUID();
		BlockPos[] at = new BlockPos[2];
		NestLayout[] nest = new NestLayout[1];
		TestWorldSave save;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			save = world.getWorldSave();
			world.getServer().runCommand("gamerule spawn_mobs false");
			world.getServer().runCommand("gamerule advance_time false");
			world.getServer().runCommand("time set midnight");
			world.getServer().runOnServer(server -> {
				ServerLevel level = server.overworld();
				ServerPlayer player = world.getConnection().getServerPlayer();
				nest[0] = Stage.build(level, NestKind.DEN, player.blockPosition().offset(0, 40, 20), 31337L);
				at[0] = nest[0].origin.above();
				at[1] = nest[0].origin.relative(nest[0].entrance, nest[0].hall() + 3).above();
				for (Enderman e : Stage.residents(level, nest[0])) e.setNoAi(true);
				Adoptions adoptions = Adoptions.of(level);
				for (int day = 1000; day < 1009; day++) {
					for (int i = 0; i < 2; i++) adoptions.dealt(nest[0], family, true, day);
					adoptions.near(nest[0].origin, family, 24000, day);
				}
				for (int day = 1000; day < 1004; day++) {
					for (int i = 0; i < 2; i++) adoptions.dealt(nest[0], player.getUUID(), true, day);
					adoptions.near(nest[0].origin, player.getUUID(), 24000, day);
				}
				level.setBlock(at[0], Blocks.RESPAWN_ANCHOR.defaultBlockState(), 3);
				adoptions.placed(nest[0], new Adoptions.Anchor(at[0], Den.named(1), family));
				Enderman resident = Stage.residents(level, nest[0]).getFirst();
				resident.snapTo(at[1].getX() + 0.5, at[1].getY(), at[1].getZ() + 0.5, 0F, 0F);
				resident.setNoAi(false);
				ItemEntity thrown = new ItemEntity(level, at[1].getX() + 1.5, at[1].getY() + 0.2, at[1].getZ() + 0.5, Den.named(2), 0, 0, 0);
				thrown.setThrower(player);
				thrown.setPickUpDelay(32767);
				level.addFreshEntity(thrown);
			});
			context.waitTicks(25);
			world.getServer().runOnServer(server -> check(holding(server.overworld(), at[1]) != null, "no resident has the anchor in its arms to be saved with"));
			// With nobody there to give it back to it holds on to it, however long the land takes to come back.
			world.getServer().runCommand("gamemode spectator @a");
		}
		context.waitTicks(10);
		try (TestSingleplayerContext world = save.open()) {
			world.getConnection().waitForChunksRender();
			world.getServer().waitFor(server -> Stage.running(server.overworld(), at[1], 16));
			context.waitTicks(10);
			world.getServer().runOnServer(server -> {
				ServerLevel level = server.overworld();
				Adoptions adoptions = Adoptions.of(level);
				BlockPos home = nest[0].origin;
				Tier player = adoptions.tier(home, world.getConnection().getServerPlayer().getUUID());
				check(adoptions.tier(home, family) == Tier.FAMILY && player == Tier.NEIGHBOUR,
					"after a restart family is " + adoptions.tier(home, family) + " and a neighbour is " + player);
				Adoptions.Anchor anchor = adoptions.anchor(level, home);
				check(anchor != null && anchor.pos().equals(at[0]) && anchor.giver().equals(family) && ItemStack.matches(anchor.given(), Den.named(1)),
					"after a restart the nest's anchor is " + anchor);
				Enderman resident = holding(level, at[1]);
				check(resident != null, "after a restart no resident has the anchor in its arms");
				resident.kill(level);
			});
			context.waitTicks(5);
			world.getServer().runOnServer(server -> {
				int dropped = 0;
				for (ItemEntity item : server.overworld().getEntitiesOfClass(ItemEntity.class, new AABB(at[1]).inflate(48))) {
					if (ItemStack.isSameItemSameComponents(item.getItem(), Den.named(1))) dropped += item.getItem().getCount();
				}
				check(dropped == 2, "after a restart a resident gave back " + dropped + " of the two anchors in its arms");
			});
			context.waitTicks(20);
		}
		context.waitTicks(10);
	}

	private static Enderman holding(ServerLevel level, BlockPos about) {
		for (Enderman e : level.getEntitiesOfClass(Enderman.class, new AABB(about).inflate(48))) {
			if (Nesting.keeper(e) != null && Nesting.keeper(e).hasAnchor()) return e;
		}
		return null;
	}
}
