package justfatlard.endermen_nests.nest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import justfatlard.endermen_nests.Land;
import justfatlard.endermen_nests.adoption.Adoptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What a young enderman goes out in: a burst that destroys nothing, but hurts everybody round it
 * and throws them, and every block round it, somewhere else up to {@link #THROW} blocks off. A
 * creature may land in mid air, and fall; never out over the void, though.
 *
 * <p>Blocks go only under the mobGriefing rule, as a creeper's blast does, and never one with a
 * block entity (its contents would be lost or duplicated), one in two parts, or one that cannot be
 * broken. A block goes only to an empty spot it can stand in; with none found it stays put.
 */
public final class Rift {

	private Rift() {}

	/** How far it reaches. Within the inner part of this, every block goes; farther out, fewer. */
	public static final float RADIUS = 3.5F;
	/** How far a thing is thrown, at most, each way. */
	public static final int THROW = 8;
	/** The hurt at the heart of it, and at its edge. */
	public static final float DAMAGE = 8.0F;
	public static final float EDGE_DAMAGE = 2.0F;
	/** A creature is thrown only over ground within this far below. */
	public static final int GROUND = 24;

	public static void open(ServerLevel level, Entity from, float radius, @Nullable Entity attacker) {
		Vec3 at = from.position().add(0, from.getBbHeight() / 2, 0);
		RandomSource random = level.getRandom();
		level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.5F, 1.6F);
		level.playSound(null, at.x, at.y, at.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 2.0F, 0.6F);
		level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 1, 0, 0, 0, 0);
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y, at.z, 200, radius / 2, radius / 2, radius / 2, 0.3);
		level.gameEvent(from, GameEvent.EXPLODE, at);

		for (Entity entity : level.getEntities(from, new AABB(at, at).inflate(radius),
				e -> !e.isSpectator() && !e.isPassenger() && e.position().distanceTo(at) <= radius)) {
			if (entity instanceof LivingEntity living) {
				double distance = entity.position().distanceTo(at);
				float hurt = EDGE_DAMAGE + (DAMAGE - EDGE_DAMAGE) * (float) Math.max(0, 1 - distance / radius);
				living.hurtServer(level, level.damageSources().explosion(from, attacker), hurt);
				if (!living.isAlive()) continue;
			}
			throwEntity(level, entity, random);
		}
		if (level.getGameRules().get(GameRules.MOB_GRIEFING)) throwBlocks(level, at, radius, random);
	}

	/** Anywhere it fits up to {@link #THROW} off, as like as not in the air above solid ground, to fall from. */
	private static void throwEntity(ServerLevel level, Entity entity, RandomSource random) {
		Vec3 was = entity.position();
		for (int i = 0; i < 24; i++) {
			double x = was.x + (random.nextDouble() - 0.5) * 2 * THROW;
			double y = was.y + random.nextInt(THROW + 3) - 2;
			double z = was.z + (random.nextDouble() - 0.5) * 2 * THROW;
			BlockPos column = BlockPos.containing(x, y, z);
			if (!Land.here(level, column) || level.isOutsideBuildHeight(column)) continue;
			AABB box = entity.getBoundingBox().move(x - was.x, y - was.y, z - was.z);
			if (!level.noCollision(entity, box) || !overGround(level, column)) continue;
			entity.teleportTo(x, y, z);
			level.sendParticles(ParticleTypes.PORTAL, was.x, was.y + 0.5, was.z, 16, 0.3, 0.5, 0.3, 0.2);
			return;
		}
	}

	private static boolean overGround(ServerLevel level, BlockPos from) {
		BlockPos.MutableBlockPos pos = from.mutable();
		for (int i = 0; i <= GROUND; i++) {
			if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) return true;
			pos.move(net.minecraft.core.Direction.DOWN);
		}
		return false;
	}

	private static void throwBlocks(ServerLevel level, Vec3 at, float radius, RandomSource random) {
		BlockPos center = BlockPos.containing(at);
		int r = (int) Math.ceil(radius);
		List<BlockPos> taken = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r))) {
			double distance = Vec3.atCenterOf(pos).distanceTo(at);
			if (distance > radius) continue;
			// Everything near, and fewer the farther out.
			if (distance > radius * 0.6 && random.nextDouble() > (radius - distance) / (radius * 0.4)) continue;
			if (movable(level, pos)) taken.add(pos.immutable());
		}
		Set<BlockPos> goingTo = new HashSet<>();
		List<BlockPos[]> moves = new ArrayList<>();
		Set<BlockPos> leaving = new HashSet<>(taken);
		for (BlockPos pos : taken) {
			BlockState state = level.getBlockState(pos);
			for (int i = 0; i < 12; i++) {
				BlockPos to = pos.offset(random.nextInt(2 * THROW + 1) - THROW, random.nextInt(THROW + 1) - THROW / 2,
					random.nextInt(2 * THROW + 1) - THROW);
				if (leaving.contains(to) || goingTo.contains(to) || !Land.around(level, to, 1) || level.isOutsideBuildHeight(to)) continue;
				if (!level.getBlockState(to).isAir() || !level.getFluidState(to).isEmpty()) continue;
				if (!state.canSurvive(level, to)) continue;
				goingTo.add(to);
				moves.add(new BlockPos[] {pos, to});
				break;
			}
		}
		List<BlockState> states = new ArrayList<>();
		for (BlockPos[] move : moves) {
			BlockState state = level.getBlockState(move[0]);
			states.add(state);
			level.setBlock(move[0], state.getFluidState().createLegacyBlock(), 3);
		}
		for (int i = 0; i < moves.size(); i++) {
			BlockState state = states.get(i);
			if (state.hasProperty(BlockStateProperties.WATERLOGGED)) state = state.setValue(BlockStateProperties.WATERLOGGED, false);
			BlockPos to = moves.get(i)[1];
			// What it was to stand on may have gone too: then it goes back where it was.
			if (!state.canSurvive(level, to)) to = moves.get(i)[0];
			level.setBlock(to, state, 3);
			level.sendParticles(ParticleTypes.PORTAL, to.getX() + 0.5, to.getY() + 0.5, to.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0.1);
		}
	}

	/** A block a rift can throw: something there, breakable, all in one piece, with nothing inside it. */
	static boolean movable(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.isAir() || state.getDestroySpeed(level, pos) < 0) return false;
		if (state.getBlock() instanceof EntityBlock) return false;
		if (Adoptions.of(level).isNestAnchor(pos)) return false;
		if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) || state.hasProperty(BlockStateProperties.BED_PART)) return false;
		// Water and lava are not blocks to throw.
		return !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock);
	}
}
