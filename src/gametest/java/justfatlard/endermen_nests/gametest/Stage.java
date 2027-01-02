package justfatlard.endermen_nests.gametest;

import java.util.List;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.NestPiece;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/** What the tests share: building a nest through the piece worldgen places, and checking. */
final class Stage {

	private Stage() {}

	static final String MOD_ID = "endermen-nests-justfatlard";

	static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}

	/**
	 * Night, held: in daylight an enderman under the sky blinks off at random, whatever it is about.
	 * Set from the server's console, the test player having no permission for commands.
	 */
	static void night(Smoke.Session session) {
		session.onServer(server -> {
			server.overworld().getGameRules().set(GameRules.ADVANCE_TIME, false, server);
			server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set midnight");
		});
		session.waitTicks(2);
		session.onServer(server -> check(!server.overworld().isBrightOutside(), "it is not night after /time set midnight"));
	}

	/** Whether mobs and items live and move everywhere this near: land only asked for, or only made, does neither. */
	static boolean running(ServerLevel level, BlockPos about, int reach) {
		for (int x = -reach; x <= reach; x += 16) for (int z = -reach; z <= reach; z += 16) {
			if (!level.isPositionEntityTicking(about.offset(x, 0, z))) return false;
		}
		return true;
	}

	/** Any enderman near a nest comes for what is thrown there. */
	static void noSpawning(Smoke.Session session) {
		session.onServer(server -> server.overworld().getGameRules().set(GameRules.SPAWN_MOBS, false, server));
	}

	/**
	 * A nest set down on a slab of End stone, laid as worldgen lays it, all of it in one pass, with
	 * nothing of any earlier nest left in its way.
	 */
	static NestLayout build(ServerLevel level, NestKind kind, BlockPos origin, long seed) {
		return build(level, kind, origin, seed, 0);
	}

	/** On an island {@code depth} deep under the floor, as siting measures it; 0 for one as deep as the foundation, not known to the nest. */
	static NestLayout build(ServerLevel level, NestKind kind, BlockPos origin, long seed, int depth) {
		NestLayout layout = new NestLayout(kind, origin, seed, Integer.MAX_VALUE, depth);
		island(level, layout);
		new NestPiece(layout).postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(),
			RandomSource.create(seed), layout.box(), ChunkPos.containing(origin), origin);
		return layout;
	}

	/** A flat island under a nest, cleared above: as deep as the layout knows it is, or as the foundation reaches. */
	static void island(ServerLevel level, NestLayout layout) {
		BoundingBox box = layout.box();
		BlockPos origin = layout.origin;
		clear(level, box.inflatedBy(6));
		// An island as worldgen finds one: the floor is the ground's top block, and there is ground under
		// it as deep as the foundation, which only fills air down to it.
		int depth = layout.depth > 0 ? layout.depth : NestLayout.FOUNDATION;
		for (BlockPos pos : BlockPos.betweenClosed(box.minX() - 4, origin.getY() - depth, box.minZ() - 4,
				box.maxX() + 4, origin.getY(), box.maxZ() + 4)) {
			level.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
		}
	}

	static void clear(ServerLevel level, BoundingBox box) {
		for (Enderman e : level.getEntitiesOfClass(Enderman.class, AABB.of(box).inflate(40))) e.discard();
		for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			if (!level.getBlockState(pos).isAir()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
		}
	}

	/**
	 * A survival player nothing can hurt, who can still be made an enemy: Resistance V, not the
	 * invulnerable ability, which also hides a player from every mob's anger.
	 */
	static void unharmable(net.minecraft.server.level.ServerPlayer player) {
		player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
		player.getAbilities().invulnerable = false;
		player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE, 20 * 60 * 10, 4, false, false));
	}

	/** The grown endermen of a nest. */
	static List<Enderman> residents(ServerLevel level, NestLayout layout) {
		return level.getEntitiesOfClass(Enderman.class, AABB.of(layout.box()).inflate(4), Nesting::isResident);
	}

	static List<Enderman> babies(ServerLevel level, NestLayout layout) {
		return level.getEntitiesOfClass(Enderman.class, AABB.of(layout.box()).inflate(4), Nesting::isBaby);
	}

	static Keeper keeper(Enderman enderman) {
		Keeper keeper = Nesting.keeper(enderman);
		check(keeper != null, "an enderman has no keeper");
		return keeper;
	}
}
