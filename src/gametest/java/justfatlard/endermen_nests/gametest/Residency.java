package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Residents at home: one that strays far is back near its nest soon after, by foot or by a blink; one
 * boxed in among grass takes none of it, where a plain enderman boxed in the same way does; and a
 * nest grows, its residents going off and coming back with blocks to set down only in the band
 * round its walls, never in its way in, and not at all while mob griefing is off.
 */
public final class Residency implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			BlockPos[] base = new BlockPos[1];
			NestLayout[] nest = new NestLayout[1];
			Enderman[] strays = new Enderman[2];
			Enderman[] penned = new Enderman[2];

			session.onServer(server -> {
				ServerLevel level = server.overworld();
				base[0] = session.player().blockPosition().above(40);
				nest[0] = Stage.build(level, NestKind.DEN, base[0], 99L);
				Keeper.useTripInterval(Integer.MAX_VALUE / 2);
				List<Enderman> household = Stage.residents(level, nest[0]);
				// Strayed: one a walk away on a causeway, one too far to walk.
				for (BlockPos pos : BlockPos.betweenClosed(base[0].offset(5, -1, -1), base[0].offset(22, -1, 1))) {
					level.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
				}
				BlockPos far = base[0].offset(-45, 0, 0);
				for (BlockPos pos : BlockPos.betweenClosed(far.offset(-2, -1, -2), far.offset(2, -1, 2))) {
					level.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
				}
				strays[0] = household.get(0);
				strays[1] = household.get(1);
				strays[0].snapTo(base[0].getX() + 20.5, base[0].getY(), base[0].getZ() + 0.5, 0F, 0F);
				strays[1].snapTo(far.getX() + 0.5, far.getY(), far.getZ() + 0.5, 0F, 0F);

				// Boxed in among grass, a resident and a plain enderman, holding nothing.
				// The resident's home is its pen, so nothing draws it out.
				BlockPos pen = base[0].offset(0, 0, 40);
				penned[0] = pen(level, pen, () -> Nesting.spawnResident(level, pen, new NestLayout(NestKind.DEN, pen, 5L), null, level.getRandom()));
				BlockPos plainPen = base[0].offset(12, 0, 40);
				penned[1] = pen(level, plainPen, () -> {
					Enderman plain = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.COMMAND);
					plain.snapTo(plainPen.getX() + 0.5, plainPen.getY(), plainPen.getZ() + 0.5, 0F, 0F);
					plain.setPersistenceRequired();
					level.addFreshEntity(plain);
					return plain;
				});
			});
			session.waitTicks(300);
			// Taking a block is a throw of the dice, and one in a hundred or so has taken none by now.
			boolean[] took = new boolean[1];
			for (int more = 0; more < 1800 && !took[0]; more += 20) {
				session.onServer(server -> took[0] = penned[1].getCarriedBlock() != null);
				if (!took[0]) session.waitTicks(20);
			}
			session.onServer(server -> {
				for (Enderman r : strays) {
					BlockPos home = Stage.keeper(r).home();
					check(home.closerToCenterThan(r.position(), Keeper.HOME_RANGE + 2),
						"a resident that strayed is still " + Math.round(Math.sqrt(home.distToCenterSqr(r.position()))) + " blocks from home");
				}
				check(penned[1].getCarriedBlock() != null, "a plain enderman boxed in grass took none of it, so this tells nothing");
				check(penned[0].getCarriedBlock() == null, "a resident took " + penned[0].getCarriedBlock());
			});

			Stage.night(session);
			growing(session, base[0].offset(0, 0, -60));
		});
	}

	/** An enderman in a three-high box walled with grass all round, roofed over, out of the sky. */
	private static Enderman pen(ServerLevel level, BlockPos at, java.util.function.Supplier<Enderman> put) {
		for (BlockPos pos : BlockPos.betweenClosed(at.offset(-3, -1, -3), at.offset(3, 3, 3))) {
			boolean inside = Math.abs(pos.getX() - at.getX()) <= 0 && Math.abs(pos.getZ() - at.getZ()) <= 0
				&& pos.getY() >= at.getY() && pos.getY() <= at.getY() + 2;
			level.setBlock(pos, inside ? Blocks.AIR.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState(), 3);
		}
		Enderman enderman = put.get();
		enderman.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
		return enderman;
	}

	/**
	 * A den left to its residents with trips every second: it grows, every new block in its band and
	 * none in the way in; with mob griefing off it does not.
	 */
	private static void growing(Smoke.Session session, BlockPos origin) {
		NestLayout[] nest = new NestLayout[1];
		Map<BlockPos, BlockState> before = new HashMap<>();
		session.onServer(server -> {
			ServerLevel level = server.overworld();
			nest[0] = Stage.build(level, NestKind.DEN, origin, 1234L);
			snapshot(level, nest[0], before);
			server.overworld().getGameRules().set(GameRules.MOB_GRIEFING, false, server);
			Keeper.useTripInterval(20);
		});
		session.waitTicks(400);
		session.onServer(server -> {
			int grown = changed(server.overworld(), nest[0], before, true);
			check(grown == 0, "with mob griefing off, " + grown + " blocks were added to the nest");
			server.overworld().getGameRules().set(GameRules.MOB_GRIEFING, true, server);
		});
		session.waitTicks(900);
		session.onServer(server -> {
			ServerLevel level = server.overworld();
			int grown = changed(level, nest[0], before, false);
			check(grown >= 3, "the nest grew by only " + grown + " blocks in 45 seconds of trips every second; residents "
				+ level.getEntities(net.minecraft.world.entity.EntityTypes.ENDERMAN, Nesting::isResident).stream()
					.map(r -> Math.round(Math.sqrt(nest[0].origin.distToCenterSqr(r.position()))) + " from home"
						+ (Stage.keeper(r).isAway() ? ", away" : "") + (Stage.keeper(r).placing() != null ? ", placing" : "")
						+ (r.getTarget() != null ? ", after " + r.getTarget().getType() : "") + ", holding " + r.getCarriedBlock())
					.toList()
				+ ", player " + Math.round(Math.sqrt(nest[0].origin.distToCenterSqr(session.player().position()))) + " away");
			Keeper.useTripInterval(Keeper.TRIP_INTERVAL);
		});
	}

	/** Dirt or grass, which turn into each other without anybody's help. */
	private static boolean turf(BlockState state) {
		return state.is(net.minecraft.tags.BlockTags.DIRT) || state.is(net.minecraft.tags.BlockTags.GRASS_BLOCKS);
	}

	private static void snapshot(ServerLevel level, NestLayout nest, Map<BlockPos, BlockState> into) {
		BoundingBox box = nest.box().inflatedBy(3);
		for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			into.put(pos.immutable(), level.getBlockState(pos));
		}
	}

	/**
	 * How many blocks were added since the snapshot, each checked to be where the nest may grow,
	 * where there was air, and nowhere in its way in.
	 */
	private static int changed(ServerLevel level, NestLayout nest, Map<BlockPos, BlockState> before, boolean quiet) {
		int added = 0;
		for (Map.Entry<BlockPos, BlockState> e : before.entrySet()) {
			BlockPos pos = e.getKey();
			BlockState now = level.getBlockState(pos);
			if (now.equals(e.getValue())) continue;
			// Grass spreading over dirt, or dying back to it, and nylium covered over going to netherrack, on their own.
			if (turf(now) && turf(e.getValue())) continue;
			if (e.getValue().is(net.minecraft.tags.BlockTags.NYLIUM) && now.is(net.minecraft.world.level.block.Blocks.NETHERRACK)) continue;
			check(e.getValue().isAir(), "a resident replaced " + e.getValue() + " with " + now + " at " + pos);
			check(nest.growth(pos.getX(), pos.getY(), pos.getZ()), "a resident put " + now + " at " + pos + ", outside its nest's band");
			check(now.is(net.minecraft.tags.BlockTags.ENDERMAN_HOLDABLE), "a resident built " + now + " into its nest, which no enderman could carry");
			added++;
		}
		for (int along = nest.hall() - 2; along <= nest.hall() + 3; along++) {
			for (int y = 1; y <= 2; y++) {
				BlockPos way = nest.origin.relative(nest.entrance, along).above(y);
				check(level.getBlockState(way).isAir(), "the way in is blocked at " + way + " by " + level.getBlockState(way));
			}
		}
		return added;
	}
}
