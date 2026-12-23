package justfatlard.endermen_nests.resident;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.nest.NestLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * An enderman with somebody's respawn anchor in its arms. What it does with it is all a nest ever
 * says of what it makes of them: toss it back, carry it in and bring it out again, or set it down.
 *
 * <p>It holds the very stack it was given, saved with it, until that is back with whoever threw it
 * or part of the nest. If they are nowhere about it keeps hold of it until they are, and if it is
 * killed, it drops it.
 */
final class AnchorErrand {

	/** How long it stops in the nest before it brings an anchor back out. */
	static final int HESITATE = 40;
	/** How long it holds up an anchor it pulled out of the nest before it throws it. */
	private static final int WIND_UP = 20;
	/** How long it tries to walk somewhere, and then to get there at all. */
	private static final int WALK = 200;
	private static final int GIVE_UP = 400;
	/** As near as it gets to somebody's feet to put something down at them. */
	private static final double AT_FEET = 2.5;
	/** The farthest it throws, and the farthest off somebody can be and still be brought something. */
	private static final double THROW = 16;
	static final double ABOUT = 64;
	/** Blocks a tick, across: tossed back, and thrown back hard. */
	private static final double GENTLY = 0.3;
	private static final double HARD = 1.2;

	private enum Stage implements StringRepresentable {
		LOOKING, TOSSING, CARRYING, PAUSING, RETURNING, HURLING;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	static final Codec<AnchorErrand> CODEC = RecordCodecBuilder.create(i -> i.group(
		ItemStack.CODEC.fieldOf("anchor").forGetter(e -> e.anchor),
		UUIDUtil.STRING_CODEC.fieldOf("from").forGetter(e -> e.from),
		StringRepresentable.fromEnum(Stage::values).fieldOf("stage").forGetter(e -> e.stage)
	).apply(i, AnchorErrand::new));

	private final ItemStack anchor;
	private final UUID from;
	private Stage stage;
	private int ticks;
	/** Where in the nest it is taking it. */
	private @Nullable BlockPos to;

	private AnchorErrand(ItemStack anchor, UUID from, Stage stage) {
		this.anchor = anchor;
		this.from = from;
		this.stage = stage;
	}

	/** Just picked up, to be looked over. */
	static AnchorErrand offered(ItemStack anchor, UUID from) {
		return new AnchorErrand(anchor, from, Stage.LOOKING);
	}

	/** Pulled up out of the nest, to be thrown at whoever gave it. */
	static AnchorErrand evicted(ItemStack anchor, UUID giver) {
		return new AnchorErrand(anchor, giver, Stage.HURLING);
	}

	ItemStack anchor() {
		return anchor;
	}

	private void go(Stage next) {
		stage = next;
		ticks = 0;
		to = null;
	}

	/** Whoever threw it, if they are there to be given it back. */
	private @Nullable ServerPlayer from(Enderman self) {
		return self.level() instanceof ServerLevel level && level.getPlayerByUUID(from) instanceof ServerPlayer player
			&& player.isAlive() && !player.isSpectator() && self.closerThan(player, ABOUT) ? player : null;
	}

	/** Holding on to it until they come back. */
	boolean waiting(Enderman self) {
		return (stage == Stage.TOSSING || stage == Stage.RETURNING || stage == Stage.HURLING) && from(self) == null;
	}

	/** One tick of it. True once the anchor is out of its arms. */
	boolean tick(ServerLevel level, Enderman self, NestLayout nest) {
		ServerPlayer player = from(self);
		if (waiting(self)) {
			ticks = 0;
			return false;
		}
		if (stage != Stage.HURLING && player != null && (self.getTarget() == player || self.isAngryAt(player, level))) go(Stage.HURLING);
		ticks++;
		Tier tier = Adoptions.of(level).tier(nest.origin, from);
		switch (stage) {
			case LOOKING -> {
				if (ticks < Keeper.EXAMINE) return false;
				go(tier.atLeast(Tier.NEIGHBOUR) ? Stage.CARRYING : tier == Tier.KNOWN ? Stage.TOSSING : Stage.HURLING);
			}
			case TOSSING -> {
				if (!self.closerThan(player, THROW)) {
					go(Stage.RETURNING);
					return false;
				}
				toss(self, anchor, player.position(), GENTLY);
				return true;
			}
			case CARRYING -> {
				boolean welcome = tier == Tier.FAMILY && level.getGameRules().get(GameRules.MOB_GRIEFING);
				Adoptions.Anchor standing = tier == Tier.FAMILY ? Adoptions.of(level).anchor(level, nest.origin) : null;
				if (to == null) {
					BlockPos spot = standing != null ? standing.pos() : welcome ? spot(level, nest) : null;
					to = spot != null ? spot : nest.origin.above();
				}
				if (ticks < GIVE_UP && !reaches(self, to)) return false;
				if (welcome && standing == null && reaches(self, to)) {
					if (setDown(level, self, nest)) {
						if (anchor.isEmpty()) return true;
						go(Stage.RETURNING);
						return false;
					}
					to = null;
					if (ticks < GIVE_UP) return false;
				}
				if (standing != null) show(level, standing.pos());
				go(Stage.PAUSING);
			}
			case PAUSING -> {
				if (ticks >= HESITATE) go(Stage.RETURNING);
			}
			case RETURNING -> {
				if (self.closerThan(player, AT_FEET) || ticks > GIVE_UP && self.closerThan(player, THROW)) {
					toss(self, anchor, player.position(), GENTLY);
					return true;
				}
			}
			case HURLING -> {
				if (ticks >= WIND_UP && self.closerThan(player, THROW) && (self.hasLineOfSight(player) || ticks > GIVE_UP)) {
					hurl(self, anchor, player);
					return true;
				}
			}
		}
		return false;
	}

	private static boolean reaches(Enderman self, BlockPos at) {
		return at.closerToCenterThan(self.position().add(0, 1.5, 0), 3.5);
	}

	/**
	 * Where in the main chamber an anchor goes: on the floor, out of the way through and off the
	 * stashes, with room beside it for somebody to come back to. As near the middle as leaves the
	 * treasure pile its place, or nearer if there is nowhere else.
	 */
	static @Nullable BlockPos spot(ServerLevel level, NestLayout nest) {
		List<BlockPos> spots = new ArrayList<>();
		int r = nest.hall();
		for (BlockPos pos : BlockPos.betweenClosed(nest.origin.offset(-r, 1, -r), nest.origin.offset(r, 1, r))) {
			if (nest.cell(pos.getX(), pos.getY(), pos.getZ()) != NestLayout.Cell.ROOM || Keeper.besideStash(nest, pos)) continue;
			if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) continue;
			if (!level.getEntities((Entity) null, new AABB(pos)).isEmpty()) continue;
			if (RespawnAnchorBlock.findStandUpPosition(EntityTypes.PLAYER, level, pos).isEmpty()) continue;
			spots.add(pos.immutable());
		}
		return spots.stream().min(Comparator.<BlockPos>comparingInt(pos -> across(nest, pos) > 2 ? 0 : 1)
			.thenComparingDouble(pos -> pos.distSqr(nest.origin))).orElse(null);
	}

	private static int across(NestLayout nest, BlockPos pos) {
		return Math.max(Math.abs(pos.getX() - nest.origin.getX()), Math.abs(pos.getZ() - nest.origin.getZ()));
	}

	/** Sets one down at {@link #to}, unless somebody has since stepped there. */
	private boolean setDown(ServerLevel level, Enderman self, NestLayout nest) {
		BlockPos at = to;
		if (!level.getBlockState(at).isAir() || nest.cell(at.getX(), at.getY(), at.getZ()) != NestLayout.Cell.ROOM) return false;
		if (!level.getEntities((Entity) null, new AABB(at)).isEmpty()) return false;
		BlockState block = Blocks.RESPAWN_ANCHOR.defaultBlockState();
		if (!level.setBlockAndUpdate(at, block)) return false;
		Adoptions.of(level).placed(nest, new Adoptions.Anchor(at, anchor.split(1), from));
		level.gameEvent(GameEvent.BLOCK_PLACE, at, GameEvent.Context.of(self, block));
		level.playSound(null, at, SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, self.getSoundSource(), 1.0F, 0.8F);
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 40, 0.3, 0.3, 0.3, 0.05);
		return true;
	}

	/** Shows somebody of the family the anchor the nest already has. */
	private static void show(ServerLevel level, BlockPos at) {
		level.playSound(null, at, SoundEvents.RESPAWN_ANCHOR_AMBIENT, SoundSource.BLOCKS, 1.0F, 1.0F);
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 60, 0.3, 0.5, 0.3, 0.1);
	}

	static void hurl(Enderman self, ItemStack stack, Entity at) {
		toss(self, stack, at.position().add(0, 1, 0), HARD);
		self.playSound(SoundEvents.ENDERMAN_SCREAM, 0.7F, 0.8F);
	}

	/**
	 * Throws it to come down where somebody stands, not past them: an End island has an edge. It
	 * never despawns, and one thrown hard is in their hands if it hits them.
	 */
	private static void toss(Enderman self, ItemStack stack, Vec3 at, double speed) {
		Vec3 hand = new Vec3(self.getX(), self.getEyeY() - 0.3, self.getZ());
		Vec3 way = at.subtract(hand);
		int flight = Math.max(2, (int) Math.ceil(way.horizontalDistance() / speed));
		// What a unit of speed covers in that many ticks under an item's drag, and how far it falls meanwhile.
		double covers = 0;
		double falls = 0;
		double pace = 1;
		double falling = 0;
		for (int t = 0; t < flight; t++) {
			falling += 0.04;
			covers += pace;
			falls += falling;
			pace *= 0.98;
			falling *= 0.98;
		}
		ItemEntity item = new ItemEntity(self.level(), hand.x, hand.y, hand.z, stack.copy(),
			way.x / covers, (way.y + falls) / covers, way.z / covers);
		item.setThrower(self);
		item.setUnlimitedLifetime();
		if (speed == HARD) item.setNoPickUpDelay();
		else item.setDefaultPickUpDelay();
		self.level().addFreshEntity(item);
		self.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 0.6F);
	}

	/** Killed with it in its arms: dropped there, or at its nest if there is only the void. */
	void drop(ServerLevel level, Enderman self, @Nullable BlockPos home) {
		Vec3 at = self.getY() < level.getMinY() && home != null ? Vec3.atBottomCenterOf(home.above()) : self.position();
		ItemEntity item = new ItemEntity(level, at.x, at.y + 0.5, at.z, anchor.copy());
		item.setUnlimitedLifetime();
		item.setDefaultPickUpDelay();
		level.addFreshEntity(item);
	}

	/** Goes where the errand takes it, ahead of a fight: into the nest, or up to whoever it is for. */
	static final class Run extends Goal {
		private final Enderman self;
		private final Keeper keeper;
		private int trying;

		Run(Enderman self, Keeper keeper) {
			this.self = self;
			this.keeper = keeper;
			setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP, Flag.LOOK));
		}

		@Override
		public boolean canUse() {
			AnchorErrand errand = keeper.errand();
			return errand != null && !errand.waiting(self);
		}

		@Override
		public void start() {
			trying = 0;
			self.getNavigation().stop();
		}

		@Override
		public void stop() {
			self.getNavigation().stop();
		}

		@Override
		public void tick() {
			AnchorErrand errand = keeper.errand();
			if (errand == null) return;
			ServerPlayer player = errand.from(self);
			if (player != null) self.getLookControl().setLookAt(player, 30.0F, 30.0F);
			Vec3 way = switch (errand.stage) {
				case CARRYING -> errand.to == null || reaches(self, errand.to) ? null : Vec3.atBottomCenterOf(errand.to);
				case RETURNING -> player == null ? null : player.position();
				case HURLING -> player == null || self.closerThan(player, THROW / 2) && self.hasLineOfSight(player) ? null : player.position();
				default -> null;
			};
			if (way == null) {
				trying = 0;
				self.getNavigation().stop();
				return;
			}
			trying++;
			if (trying % 5 == 1) self.getNavigation().moveTo(way.x, way.y, way.z, 1.0);
			if (trying > reducedTickDelay(WALK) || self.getNavigation().isDone()) {
				for (int i = 0; i < 8; i++) {
					if (self.teleport(way.x + self.getRandom().nextInt(5) - 2, way.y + 1, way.z + self.getRandom().nextInt(5) - 2)) break;
				}
				trying = 0;
			}
		}
	}
}
