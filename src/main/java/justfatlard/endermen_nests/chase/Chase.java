package justfatlard.endermen_nests.chase;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import justfatlard.endermen_nests.Land;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.StructureTags;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * An enderman with somebody's eye of ender, leading them to where the eye would have flown: kept on
 * it as an attachment ({@link Chases#CHASE}) for as long as it has the eye.
 *
 * <p>It looks the eye over, finds the stronghold once, and goes there in hops, each only when
 * somebody following has caught up. Over the stronghold it puts the eye into the ground and is done.
 * Looked in the eye or hit, it keeps the eye and turns on them; wet, or left waiting too long, it
 * lets go of it.
 */
public final class Chase {

	/** How long it turns the eye over before it sets off. */
	public static final int EXAMINE = 40;
	/** How near somebody has to come before it hops on. */
	public static final int CAUGHT_UP = 12;
	/** How near for its first hop, so whoever threw the eye sees it go. */
	public static final int SETTING_OFF = 32;
	/** The least time between hops. */
	public static final int REST = 20;
	/** Others following are waited for from this far off, up to {@link #ABOUT}, for this long. */
	public static final int BEHIND = 32;
	public static final int WAIT_FOR_OTHERS = 200;
	/** Past this nobody is following any more, unless they come back. */
	public static final int ABOUT = 96;
	/** With nowhere to land, how far somebody can go on past it before it gives them their eye back. */
	public static final int ADRIFT = 80;
	/** How long it stands in one place before it gives up: four minutes. */
	public static final int PATIENCE = 4800;
	/** How near the stronghold's column it has to be to have got there, and somebody has to come for the finish. */
	public static final int THERE = 6;
	public static final int FINISH = 10;
	/** How long the eye takes to go into the ground. */
	public static final int SINK = 120;
	/** An eye let go of breaks one time in this, as a thrown one does. */
	public static final int BREAKS = 5;
	/** Chunks round it that are searched, as an eye of ender searches. */
	private static final int SEARCH = 100;
	private static int breaks = BREAKS;
	private static int patience = PATIENCE;
	private static @Nullable BiFunction<ServerLevel, BlockPos, @Nullable BlockPos> search;

	private enum Stage implements StringRepresentable {
		LOOKING, LEADING, SINKING, KEPT;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	static final Codec<Chase> CODEC = RecordCodecBuilder.create(i -> i.group(
		ItemStack.OPTIONAL_CODEC.optionalFieldOf("eye", ItemStack.EMPTY).forGetter(c -> c.eye),
		UUIDUtil.STRING_CODEC.fieldOf("from").forGetter(c -> c.from),
		UUIDUtil.STRING_CODEC.listOf().optionalFieldOf("followers", List.of()).forGetter(c -> c.followers),
		StringRepresentable.fromEnum(Stage::values).fieldOf("stage").forGetter(c -> c.stage),
		Codec.INT.optionalFieldOf("ticks", 0).forGetter(c -> c.ticks),
		Codec.INT.optionalFieldOf("hops", 0).forGetter(c -> c.hops),
		BlockPos.CODEC.optionalFieldOf("target").forGetter(c -> Optional.ofNullable(c.target))
	).apply(i, Chase::new));

	private ItemStack eye;
	private final UUID from;
	private final List<UUID> followers;
	private Stage stage;
	/** Since the stage began or, leading, since the last hop. */
	private int ticks;
	private int hops;
	private @Nullable BlockPos target;
	/** Found nowhere ahead to land, last it looked: not saved, it looks again. */
	private boolean stuck;

	private Chase(ItemStack eye, UUID from, List<UUID> followers, Stage stage, int ticks, int hops, Optional<BlockPos> target) {
		this.eye = eye;
		this.from = from;
		this.followers = new ArrayList<>(followers);
		this.stage = stage;
		this.ticks = ticks;
		this.hops = hops;
		this.target = target.orElse(null);
	}

	static Chase begun(ItemStack eye, UUID from) {
		return new Chase(eye, from, List.of(from), Stage.LOOKING, 0, 0, Optional.empty());
	}

	// For the tests.

	/** One let go of in this breaks; 0 for never. */
	public static void useBreaks(int oneIn) {
		breaks = oneIn;
	}

	public static void usePatience(int ticks) {
		patience = ticks;
	}

	/** Where strongholds are, in place of the world's own; null for the world's. */
	public static void useSearch(@Nullable BiFunction<ServerLevel, BlockPos, @Nullable BlockPos> where) {
		search = where;
	}

	public @Nullable BlockPos target() {
		return target;
	}

	public int hops() {
		return hops;
	}

	/** Off to the stronghold, or about to be. */
	public boolean isLeading() {
		return stage == Stage.LOOKING || stage == Stage.LEADING;
	}

	/** Standing where it can go no farther, pointing. */
	public boolean isStuck() {
		return stuck;
	}

	public boolean isSinking() {
		return stage == Stage.SINKING;
	}

	/** The deal is off, and it has the eye. */
	public boolean isKept() {
		return stage == Stage.KEPT;
	}

	boolean leads(Player player) {
		return isLeading() && followers.contains(player.getUUID());
	}

	private void go(Stage next) {
		stage = next;
		ticks = 0;
	}

	/** One tick of it. True when it is over and the enderman is any enderman again. */
	boolean tick(ServerLevel level, Enderman self) {
		if (stage == Stage.KEPT) return false;
		ticks++;
		if (stage == Stage.SINKING) return sink(level, self);
		if (level.dimension() != Level.OVERWORLD) {
			letGo(level, self);
			return true;
		}
		if (self.getTarget() instanceof Player) {
			go(Stage.KEPT);
			Chases.quiet(self);
			return false;
		}
		if (self.isInWaterOrRain()) {
			letGo(level, self);
			blinkOff(self);
			return true;
		}
		if (stage == Stage.LOOKING) return ticks >= EXAMINE && !find(level, self);
		return lead(level, self);
	}

	/** The one search of the chase. False, and the eye handed back whole, if there is no stronghold to be found. */
	private boolean find(ServerLevel level, Enderman self) {
		BlockPos at = self.blockPosition();
		target = search != null ? search.apply(level, at)
			: level.findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED, at, SEARCH, false);
		if (target != null) {
			go(Stage.LEADING);
			// No rest before the first hop: it has stood looking at the eye long enough.
			ticks = REST;
			return true;
		}
		Player player = level.getPlayerByUUID(from);
		self.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 0.6F);
		if (player != null && self.closerThan(player, 16)) BehaviorUtils.throwItem(self, eye, player.position().add(0, 1, 0));
		else drop(level, self.position());
		return false;
	}

	/** Everybody following who is still about, nearest to the enderman first. */
	private List<ServerPlayer> about(ServerLevel level, Enderman self) {
		return level.getPlayers(p -> followers.contains(p.getUUID()) && p.isAlive() && !p.isSpectator() && self.closerThan(p, ABOUT))
			.stream().sorted(Comparator.comparingDouble(self::distanceToSqr)).toList();
	}

	private boolean lead(ServerLevel level, Enderman self) {
		if (ticks > patience) {
			letGo(level, self);
			return true;
		}
		if (self.getTarget() != null) return false;
		if (ticks % 10 == 0) {
			for (ServerPlayer player : level.getPlayers(p -> p.isAlive() && !p.isSpectator() && self.closerThan(p, CAUGHT_UP))) {
				if (!followers.contains(player.getUUID())) followers.add(player.getUUID());
			}
		}
		List<ServerPlayer> about = about(level, self);
		double left = across(self.position(), target);
		if (ticks % Trail.EVERY == 0) {
			Trail.beacon(level, self);
			for (ServerPlayer player : about) {
				// With water or the like ahead that it cannot cross, it shows them the way over by themselves.
				boolean ahead = stuck || across(player.position(), target) < left - CAUGHT_UP;
				Trail.show(player, ahead ? Trail.path(level, player, self, target) : Trail.path(level, player, self));
			}
		}
		if (ticks % Trail.CALL == 0) Trail.call(self);
		if (ticks < REST || ticks % 5 != 0 || about.isEmpty()) return false;

		ServerPlayer front = about.stream().min(Comparator.comparingDouble(p -> across(p.position(), target))).get();
		if (left <= THERE) {
			if (across(front.position(), target) <= FINISH) beginSinking(level, self);
			return false;
		}
		boolean passed = across(front.position(), target) < left - CAUGHT_UP;
		if (!passed && !self.closerThan(about.getFirst(), hops == 0 ? SETTING_OFF : CAUGHT_UP)) return false;
		if (ticks < WAIT_FOR_OTHERS && !passed && about.stream().anyMatch(p -> !self.closerThan(p, BEHIND))) return false;
		if (hop(level, self, passed ? front : about.getFirst(), passed ? front.position() : self.position())) return false;
		if (across(front.position(), target) <= FINISH) {
			// Nowhere to stand over it, as under a sea: whoever got here has the finish all the same.
			beginSinking(level, self);
		} else if (!self.closerThan(front, ADRIFT)) {
			giveBack(level, front);
			return true;
		}
		return false;
	}

	/** On toward the stronghold from wherever {@code base} is. False if there is nowhere ahead to land. */
	private boolean hop(ServerLevel level, Enderman self, Player follower, Vec3 base) {
		BlockPos to = Landing.find(level, self, follower, base, target);
		Vec3 left = self.position();
		stuck = to == null || !self.teleport(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
		if (stuck) return false;
		hops++;
		ticks = 0;
		float way = (float) (Mth.atan2(target.getZ() - self.getZ(), target.getX() - self.getX()) * Mth.RAD_TO_DEG) - 90F;
		self.setYRot(way);
		self.setYHeadRot(way);
		Trail.hopped(level, self, left);
		return true;
	}

	static double across(Vec3 from, BlockPos to) {
		return Math.hypot(to.getX() + 0.5 - from.x, to.getZ() + 0.5 - from.z);
	}

	// The ends of it.

	/** There: the eye goes into the ground over the first room of the stronghold, and shows where to dig. */
	private void beginSinking(ServerLevel level, Enderman self) {
		target = Ground.at(level, entrance(level, target));
		eye = ItemStack.EMPTY;
		go(Stage.SINKING);
		Chases.quiet(self);
		self.playSound(SoundEvents.ENDERMAN_AMBIENT, 1.0F, 0.7F);
	}

	/**
	 * The middle of the structure's first piece, a stronghold's way down. What the search gives is
	 * only the corner of its chunk, a few blocks off it: near enough to follow, not to dig by.
	 */
	private static BlockPos entrance(ServerLevel level, BlockPos found) {
		ChunkPos chunk = ChunkPos.containing(found);
		if (!Land.here(level, found)) return found;
		var structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		for (StructureStart start : level.structureManager().startsForStructure(chunk.x(), chunk.z(),
				structure -> structures.wrapAsHolder(structure).is(StructureTags.EYE_OF_ENDER_LOCATED))) {
			if (start.getChunkPos().equals(chunk) && !start.getPieces().isEmpty()) {
				return start.getPieces().getFirst().getBoundingBox().getCenter();
			}
		}
		return found;
	}

	private boolean sink(ServerLevel level, Enderman self) {
		Trail.sinking(level, target, ticks);
		if (ticks < SINK) return false;
		Trail.sunk(level, target);
		if (self.getTarget() == null) blinkOff(self);
		return true;
	}

	/** Lets go of the eye where it stands; as with one thrown, now and then it breaks. */
	private void letGo(ServerLevel level, Enderman self) {
		if (breaks > 0 && self.getRandom().nextInt(breaks) == 0) {
			level.levelEvent(2003, self.blockPosition().above(2), 0);
			self.playSound(SoundEvents.ENDER_EYE_DEATH);
			return;
		}
		drop(level, self.position().add(0, 1, 0));
	}

	/** Back into the hands of somebody it cannot follow. */
	private void giveBack(ServerLevel level, ServerPlayer player) {
		Vec3 at = player.position().add(0, 0.5, 0);
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 0.5, at.z, 40, 0.3, 0.5, 0.3, 0.05);
		level.playSound(null, at.x, at.y, at.z, SoundEvents.ENDERMAN_TELEPORT, player.getSoundSource(), 0.7F, 1.4F);
		drop(level, at).setNoPickUpDelay();
	}

	private ItemEntity drop(ServerLevel level, Vec3 at) {
		ItemEntity item = new ItemEntity(level, at.x, at.y, at.z, eye.copy());
		item.setDefaultPickUpDelay();
		level.addFreshEntity(item);
		return item;
	}

	/** Killed with the eye on it, whoever's it is by now: it is dropped, and never broken. */
	void died(ServerLevel level, Enderman self) {
		if (!eye.isEmpty()) drop(level, self.position().add(0, 0.5, 0));
	}

	private static void blinkOff(Enderman self) {
		for (int i = 0; i < 16; i++) {
			if (self.teleport(self.getX() + (self.getRandom().nextDouble() - 0.5) * 64.0, self.getY() + self.getRandom().nextInt(64) - 32,
				self.getZ() + (self.getRandom().nextDouble() - 0.5) * 64.0)) return;
		}
	}

	/**
	 * Stands still between hops with its back to whoever follows, looking on the way it is going, or
	 * down at where the eye went.
	 */
	static final class StandAndPoint extends Goal {
		private final Enderman self;
		private final Chase chase;

		StandAndPoint(Enderman self, Chase chase) {
			this.self = self;
			this.chase = chase;
			setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP, Flag.LOOK));
		}

		@Override
		public boolean canUse() {
			return !chase.isKept() && self.getTarget() == null;
		}

		@Override
		public void start() {
			self.getNavigation().stop();
		}

		@Override
		public void tick() {
			BlockPos at = chase.target;
			if (at == null) self.getLookControl().setLookAt(self.getX(), self.getY(), self.getZ());
			else self.getLookControl().setLookAt(at.getX() + 0.5, chase.isSinking() ? at.getY() : self.getEyeY(), at.getZ() + 0.5);
		}
	}
}
