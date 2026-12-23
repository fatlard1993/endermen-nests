package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import justfatlard.endermen_nests.chase.Chase;
import justfatlard.endermen_nests.chase.Chases;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * An enderman of the Overworld takes one eye of ender thrown near it, one enderman to a player, and
 * goes where the eye would have flown. An eye nobody threw, one used the usual way and one in the End
 * it leaves alone, and with no stronghold to go to it hands the eye back.
 */
public final class ChaseTaken implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Smoke.full()) return;
		try (TestSingleplayerContext world = context.worldBuilder().adjustSettings(creation -> creation.setGenerateStructures(true)).create()) {
			Wild wild = new Wild(context, world);
			takesOne(wild);
			leavesLying(wild);
			handsBack(wild);
			usualWay(wild);
			inTheEnd(wild);
		} finally {
			Wild.done();
		}
		context.waitTicks(10);
	}

	private static void takesOne(Wild wild) {
		wild.ready();
		Enderman[] other = new Enderman[1];
		ItemEntity[] thrown = new ItemEntity[1];
		BlockPos[] nearest = new BlockPos[1];
		wild.onServer(server -> {
			other[0] = wild.spawn(wild.start.east(3).south(2));
			nearest[0] = wild.level().findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED, wild.enderman.blockPosition(), 100, false);
			thrown[0] = wild.throwEyes(3);
		});
		check(nearest[0] != null, "the test's world has no stronghold to be led to");
		check(wild.until(200, () -> wild.chase() != null || Chases.of(other[0]) != null), "no enderman took an eye thrown between two; " + wild.whereabouts());
		boolean[] second = new boolean[1];
		wild.onServer(server -> {
			second[0] = Chases.of(other[0]) != null;
			if (second[0]) wild.enderman = other[0];
		});
		wild.context.waitTicks(30);
		wild.onServer(server -> {
			check(thrown[0].isAlive() && thrown[0].getItem().getCount() == 2, "of three eyes thrown, " + (3 - (thrown[0].isAlive() ? thrown[0].getItem().getCount() : 0)) + " were taken, not one");
			long leading = wild.level().getEntitiesOfClass(Enderman.class, wild.about(), e -> Chases.of(e) != null).size();
			check(leading == 1, leading + " endermen came for one player's eyes, not one");
		});
		double[] before = new double[1];
		wild.onServer(server -> before[0] = Wild.across(wild.enderman.blockPosition(), nearest[0]));
		check(wild.until(200, () -> wild.chase() != null && wild.chase().hops() == 1), "an enderman given an eye never set off; " + wild.whereabouts());
		wild.onServer(server -> {
			check(nearest[0].equals(wild.chase().target()), "it is off to " + wild.chase().target() + ", not to the stronghold an eye would find at " + nearest[0]);
			double gained = before[0] - Wild.across(wild.enderman.blockPosition(), nearest[0]);
			check(gained > 10, "its first hop brought it " + gained + " blocks nearer the stronghold; " + wild.whereabouts());
		});
	}

	private static void handsBack(Wild wild) {
		int[] searches = new int[1];
		Chase.useSearch((level, at) -> {
			searches[0]++;
			return null;
		});
		wild.ready();
		wild.onServer(server -> wild.throwEyes(1));
		check(wild.until(200, () -> searches[0] > 0), "an enderman never looked for a stronghold; " + wild.whereabouts());
		wild.context.waitTicks(60);
		wild.onServer(server -> {
			check(wild.chase() == null, "with no stronghold to go to, an enderman went off with the eye; " + wild.whereabouts());
			check(wild.eyesAbout() == 1, "with no stronghold to go to, it gave back " + wild.eyesAbout() + " of one eye");
			check(searches[0] == 1, "it searched for a stronghold " + searches[0] + " times over one eye");
		});
		Chase.useSearch(null);
	}

	private static void leavesLying(Wild wild) {
		wild.ready();
		wild.onServer(server -> wild.lay(Wild.eyes(1), wild.start.east(3), null));
		wild.context.waitTicks(80);
		wild.onServer(server -> check(wild.chase() == null && wild.eyesAbout() == 1, "an enderman took an eye nobody threw; " + wild.whereabouts()));
	}

	/** Used in the air: it flies, it is spent, and neither it nor what it drops is any enderman's. */
	private static void usualWay(Wild wild) {
		wild.ready();
		wild.onServer(server -> {
			ItemStack hand = Wild.eyes(2);
			wild.player().setItemInHand(InteractionHand.MAIN_HAND, hand);
			wild.player().gameMode.useItem(wild.player(), wild.level(), hand, InteractionHand.MAIN_HAND);
			check(!wild.level().getEntitiesOfClass(EyeOfEnder.class, wild.about()).isEmpty(), "an eye of ender used the usual way did not fly");
			check(wild.player().getMainHandItem().getCount() == 1, "using an eye left " + wild.player().getMainHandItem().getCount() + " of two in hand");
		});
		wild.context.waitTicks(140);
		wild.onServer(server -> {
			check(wild.level().getEntitiesOfClass(EyeOfEnder.class, wild.about()).isEmpty(), "an eye used the usual way is still in the air");
			check(wild.chase() == null, "an enderman went off with an eye used the usual way");
		});
	}

	private static void inTheEnd(Wild wild) {
		Enderman[] there = new Enderman[1];
		ItemEntity[] eye = new ItemEntity[1];
		wild.onServer(server -> {
			ServerLevel end = server.getLevel(Level.END);
			BlockPos at = new BlockPos(3000, 150, 3000);
			for (BlockPos pos : BlockPos.betweenClosed(at.offset(-8, -1, -8), at.offset(8, -1, 8))) end.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
			wild.player().teleportTo(end, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, java.util.Set.of(), 0F, 90F, true);
			there[0] = EntityTypes.ENDERMAN.create(end, EntitySpawnReason.COMMAND);
			there[0].snapTo(at.getX() + 5.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
			end.addFreshEntity(there[0]);
			eye[0] = new ItemEntity(end, at.getX() + 4.5, at.getY() + 0.2, at.getZ() + 0.5, Wild.eyes(1), 0, 0, 0);
			eye[0].setThrower(wild.player());
			eye[0].setNeverPickUp();
			end.addFreshEntity(eye[0]);
		});
		wild.context.waitTicks(80);
		wild.onServer(server -> check(there[0].tickCount > 40 && eye[0].isAlive() && Chases.of(there[0]) == null,
			"an enderman in the End did not leave an eye lying (it has lived " + there[0].tickCount + " ticks)"));
	}
}
