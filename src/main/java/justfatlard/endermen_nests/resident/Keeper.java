package justfatlard.endermen_nests.resident;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.Land;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.Stolen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What makes a vanilla enderman one of a nest's, or a baby: kept on it as a persistent attachment
 * ({@link Nesting#KEEPER}), with the goals {@link Nesting#dress} gives it each time it loads.
 *
 * <p>A grown one with a nest keeps near home, never takes a block from anywhere near (it would take
 * the nest apart), now and then goes off and comes back with something stolen for its walls,
 * barters for blocks thrown to it, and with another at home has young while the nest is short of
 * them. A baby, at a nest or hatched from an egg anywhere, never fights, keeps out of a player's
 * way, plays tag and blinks about, and grows up in time; at a nest, only when the nest wants a grown
 * one.
 *
 * <p>A plain enderman near a nest when a block is thrown for it visits: it barters on that nest's
 * behalf, carries what it keeps to the nest, and goes back to being a plain enderman. A visitor is
 * not one of the household: it breeds nothing, guards nothing, and is not kept at home.
 *
 * <p>A respawn anchor is no barter: whoever picks one up is on an {@link AnchorErrand}, and does
 * nothing else until it is off its hands.
 */
public final class Keeper {

	/** How far a grown one strays before it heads back, at least: a colony's own reach, where that is more. */
	public static final int HOME_RANGE = 10;
	/** Past this, and past {@link #PAST_REACH} beyond its nest's reach, it does not walk back, it teleports. */
	public static final int TELEPORT_HOME = 32;
	/** How far a baby plays from home, at least, and past what it blinks back. */
	public static final int BABY_RANGE = 8;
	public static final int BABY_TELEPORT_HOME = 24;
	/** How far past the farthest room of its nest one may be before it is fetched home. */
	public static final int PAST_REACH = 16;
	/** How far off it notices a block thrown for it. */
	public static final int BARTER_REACH = 10;
	/** How many of its goal's ticks, each every other game tick, it tries to get to a thrown block before it gives up on it. */
	public static final int OFFERING_TRIES = 200;
	/** How long it turns a thrown block over before it decides. */
	public static final int EXAMINE = 50;
	/** How long a visitor with nothing left to do waits for another block before it goes on its way. */
	public static final int VISIT_LINGER = 100;
	/** How high the pile of coveted things in the middle of a nest goes. */
	public static final int TREASURE_HEIGHT = 2;

	/** What a plain thrown block buys, and a coveted one. */
	public static final ResourceKey<LootTable> BARTER = ResourceKey.create(Registries.LOOT_TABLE, EndermenNests.id("gameplay/barter"));
	public static final ResourceKey<LootTable> COVETED_BARTER = ResourceKey.create(Registries.LOOT_TABLE, EndermenNests.id("gameplay/coveted_barter"));
	/** Blocks it throws back whatever they are: TNT, wither roses, and the End's own stone and purpur. */
	public static final TagKey<Block> REFUSED = TagKey.create(Registries.BLOCK, EndermenNests.id("refused"));
	/** Blocks it wants above all others, whatever shape they are. */
	public static final TagKey<Block> COVETED = TagKey.create(Registries.BLOCK, EndermenNests.id("coveted"));

	/** Ticks at home between trips, before the spread of 75 to 125%. Ten minutes. */
	public static final int TRIP_INTERVAL = 12000;
	/** Ticks between one grown one's tries at a young one, before the spread. Five minutes. */
	public static final int BREED_INTERVAL = 6000;
	/** Ticks before a baby can grow up: three Minecraft days, an hour of play. */
	public static final int GROW_UP = 72000;
	/** One chance in this, each tick, of a baby blinking for the fun of it: about every two minutes. */
	public static final int BLINK_CHANCE = 2400;
	/** One chance in this, each tick a player is within a few blocks, of a baby blinking out of their way. */
	public static final int SHY_BLINK_CHANCE = 100;
	/** One chance in this, each time it is offered, of a baby starting a game of tag. */
	public static final int TAG_CHANCE = 400;
	/** One chance in this, each tick, of a nest's enderman checking whether its household is over its number and it should move out. */
	public static final int MOVE_OUT_CHANCE = 1200;
	private static int tripInterval = TRIP_INTERVAL;
	private static int breedInterval = BREED_INTERVAL;
	private static int growUp = GROW_UP;
	private static int blinkChance = BLINK_CHANCE;
	private static int tagChance = TAG_CHANCE;
	private static int moveOutChance = MOVE_OUT_CHANCE;

	// Saved.
	private @Nullable BlockPos home;
	private @Nullable NestKind kind;
	private long seed;
	private int rooms;
	private int depth;
	private boolean baby;
	/** Ticks lived as a baby. */
	private int age;
	private int sinceTrip;
	private int nextTrip = -1;
	/** Ticks left of a trip it is away on. */
	private int away;
	/** Where it is taking what it carries. */
	private @Nullable BlockPos placing;
	private int sinceBreed;
	private int nextBreed = -1;
	/** Not of the nest: a plain enderman stopping by to deal. */
	private boolean visiting;
	/** What it is doing with an anchor somebody threw it, if it has one. */
	private @Nullable AnchorErrand errand;
	/** The players who started the fight it is in: struck it before it came for them, or wronged its nest. */
	private final Set<UUID> starters = new HashSet<>();

	// Not saved: who it is, and what it is in the middle of.
	private @Nullable Enderman self;
	private @Nullable NestLayout layout;
	private boolean dressed;
	private int examining;
	private @Nullable UUID offeredBy;
	private Offer paying = Offer.IGNORE;
	private @Nullable Enderman chasing;
	private int chaseTicks;
	/** Ticks a visitor has had nothing to do. */
	private int idle;

	private record Saved(Optional<BlockPos> home, Optional<String> kind, long seed, int rooms, boolean baby, int age,
			int sinceTrip, int away, Optional<BlockPos> placing, int sinceBreed, int depth, boolean visiting,
			Optional<AnchorErrand> errand, List<UUID> starters) {}

	public static final Codec<Keeper> CODEC = RecordCodecBuilder.<Saved>create(i -> i.group(
		BlockPos.CODEC.optionalFieldOf("home").forGetter(Saved::home),
		Codec.STRING.optionalFieldOf("kind").forGetter(Saved::kind),
		Codec.LONG.optionalFieldOf("seed", 0L).forGetter(Saved::seed),
		Codec.INT.optionalFieldOf("rooms", Integer.MAX_VALUE).forGetter(Saved::rooms),
		Codec.BOOL.optionalFieldOf("baby", false).forGetter(Saved::baby),
		Codec.INT.optionalFieldOf("age", 0).forGetter(Saved::age),
		Codec.INT.optionalFieldOf("since_trip", 0).forGetter(Saved::sinceTrip),
		Codec.INT.optionalFieldOf("away", 0).forGetter(Saved::away),
		BlockPos.CODEC.optionalFieldOf("placing").forGetter(Saved::placing),
		Codec.INT.optionalFieldOf("since_breed", 0).forGetter(Saved::sinceBreed),
		Codec.INT.optionalFieldOf("depth", 0).forGetter(Saved::depth),
		Codec.BOOL.optionalFieldOf("visiting", false).forGetter(Saved::visiting),
		AnchorErrand.CODEC.optionalFieldOf("errand").forGetter(Saved::errand),
		UUIDUtil.STRING_CODEC.listOf().optionalFieldOf("starters", List.of()).forGetter(Saved::starters)
	).apply(i, Saved::new)).xmap(Keeper::new, Keeper::saved);

	private Keeper(Saved saved) {
		home = saved.home().orElse(null);
		kind = saved.kind().map(NestKind::byId).orElse(null);
		seed = saved.seed();
		rooms = saved.rooms();
		baby = saved.baby();
		age = saved.age();
		sinceTrip = saved.sinceTrip();
		away = saved.away();
		placing = saved.placing().orElse(null);
		sinceBreed = saved.sinceBreed();
		depth = saved.depth();
		visiting = saved.visiting();
		errand = saved.errand().orElse(null);
		starters.addAll(saved.starters());
	}

	private Saved saved() {
		return new Saved(Optional.ofNullable(home), Optional.ofNullable(kind).map(k -> k.id), seed, rooms, baby, age,
			sinceTrip, away, Optional.ofNullable(placing), sinceBreed, depth, visiting,
			Optional.ofNullable(errand), List.copyOf(starters));
	}

	/** One of a nest, grown or young. */
	static Keeper of(NestLayout nest, boolean baby) {
		Keeper keeper = new Keeper(new Saved(Optional.of(nest.origin), Optional.of(nest.kind.id), nest.seed, nest.rooms, baby, 0,
			0, 0, Optional.empty(), 0, nest.depth, false, Optional.empty(), List.of()));
		keeper.layout = nest;
		return keeper;
	}

	/** A plain enderman come to deal on a nest's behalf. */
	static Keeper visitor(NestLayout nest) {
		Keeper keeper = of(nest, false);
		keeper.visiting = true;
		return keeper;
	}

	/** A baby with no nest, from a spawn egg. */
	static Keeper stray() {
		return new Keeper(new Saved(Optional.empty(), Optional.empty(), 0L, Integer.MAX_VALUE, true, 0, 0, 0, Optional.empty(), 0, 0, false,
			Optional.empty(), List.of()));
	}

	// For the tests.

	public static void useTripInterval(int ticks) {
		tripInterval = ticks;
	}

	public static void useBreedInterval(int ticks) {
		breedInterval = ticks;
	}

	public static void useGrowUp(int ticks) {
		growUp = ticks;
	}

	public static void useBlinkChance(int oneIn) {
		blinkChance = oneIn;
	}

	public static void useTagChance(int oneIn) {
		tagChance = oneIn;
	}

	public static void useMoveOutChance(int oneIn) {
		moveOutChance = oneIn;
	}

	// What it is.

	public Enderman self() {
		return self;
	}

	public boolean isBaby() {
		return baby;
	}

	public @Nullable BlockPos home() {
		return home;
	}

	public boolean isVisiting() {
		return visiting;
	}

	public @Nullable NestLayout nest() {
		if (layout == null && kind != null && home != null) layout = new NestLayout(kind, home, seed, rooms, depth);
		return layout;
	}

	/** How far it may wander before it heads home: the whole of its colony, if that is the more. */
	public int homeRange() {
		NestLayout nest = nest();
		return Math.max(baby ? BABY_RANGE : HOME_RANGE, nest == null ? 0 : nest.reach());
	}

	/** Past this it is fetched home by teleport, not walked. */
	public int teleportHomeRange() {
		NestLayout nest = nest();
		return Math.max(baby ? BABY_TELEPORT_HOME : TELEPORT_HOME, nest == null ? 0 : nest.reach() + PAST_REACH);
	}

	public int age() {
		return age;
	}

	public @Nullable BlockPos placing() {
		return placing;
	}

	public boolean isAway() {
		return away > 0;
	}

	public boolean isExamining() {
		return examining > 0;
	}

	@Nullable AnchorErrand errand() {
		return errand;
	}

	/** Whether it has somebody's respawn anchor in its arms. */
	public boolean hasAnchor() {
		return errand != null;
	}

	boolean dressed() {
		return dressed;
	}

	void bind(Enderman enderman) {
		self = enderman;
	}

	void markDressed(boolean dressed) {
		this.dressed = dressed;
	}

	void grownUp() {
		baby = false;
		age = 0;
	}

	private RandomSource random() {
		return self.getRandom();
	}

	/** Set on a player for raiding its nest's hoard or killing its young, and stay angry a while. */
	public void angerAt(Player player) {
		starters.add(player.getUUID());
		self.setTarget(player);
		self.setPersistentAngerTarget(EntityReference.of(player));
		self.startPersistentAngerTimer();
	}

	/** Hit by a player: they started it, unless it was after them already. */
	void struckBy(Player player) {
		if (!isAfter(player)) starters.add(player.getUUID());
	}

	boolean startedBy(Player player) {
		return starters.contains(player.getUUID());
	}

	private boolean isAfter(Player player) {
		return self.getTarget() == player || self.isAngryAt(player, (ServerLevel) self.level());
	}

	/** Once it has calmed down, whoever started the last fight has not started the next. */
	private void calmDown() {
		if (self.getTarget() == null && !self.isAngry() && self.getLastHurtByMob() == null) starters.clear();
	}

	/** The goals for what it is, on top of or in place of the enderman's own. */
	List<Goal> goals() {
		if (baby) {
			return List.of(new net.minecraft.world.entity.ai.goal.FloatGoal(self),
				new net.minecraft.world.entity.ai.goal.PanicGoal(self, 1.6),
				new net.minecraft.world.entity.ai.goal.AvoidEntityGoal<>(self, Player.class, 8.0F, 1.1, 1.5,
					EntitySelector.NO_CREATIVE_OR_SPECTATOR::test),
				new Tag(),
				new net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal(self, 1.0),
				new net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal(self, 1.0, 0.0F),
				new net.minecraft.world.entity.ai.goal.LookAtPlayerGoal(self, Player.class, 8.0F),
				new net.minecraft.world.entity.ai.goal.RandomLookAroundGoal(self));
		}
		Goal run = new AnchorErrand.Run(self, this);
		if (visiting) return List.of(run, new HoldStillWhileExamining(), new TakeOffering(), new BringHome());
		return List.of(run, new HoldStillWhileExamining(), new TakeOffering(), new BringHome(), new GoHome());
	}

	/** Each goal's priority, in step with {@link #goals}. */
	int[] priorities() {
		return baby ? new int[] {0, 1, 2, 3, 4, 5, 6, 7} : visiting ? new int[] {0, 1, 3, 5} : new int[] {0, 1, 3, 5, 6};
	}

	// Every tick.

	void tick(ServerLevel level) {
		if (!dressed || self.isNoAi()) return;
		if (!starters.isEmpty()) calmDown();
		if (baby) babyTick(level);
		else if (errand != null) runErrand(level);
		else if (visiting) visitorTick(level);
		else if (nest() != null) residentTick(level);
	}

	private void runErrand(ServerLevel level) {
		idle = 0;
		if (errand.tick(level, self, nest())) {
			errand = null;
			self.setCarriedBlock(null);
		} else if (errand.waiting(self) && !home.closerToCenterThan(self.position(), teleportHomeRange())) {
			// Where whoever it is for will come looking.
			teleportHome();
		}
	}

	private void hold(AnchorErrand errand) {
		this.errand = errand;
		placing = null;
		self.setCarriedBlock(Blocks.RESPAWN_ANCHOR.defaultBlockState());
	}

	/** Killed: an anchor in its arms is let go of. */
	void dropAnchor(ServerLevel level) {
		if (errand == null) return;
		errand.drop(level, self, home);
		errand = null;
	}

	/**
	 * With nobody left in the nest's family, pulls up the anchor it placed, once whoever gave it is
	 * about to have it thrown at them. Until then it stands, working for nobody.
	 */
	private boolean evict(ServerLevel level) {
		Adoptions adoptions = Adoptions.of(level);
		Adoptions.Anchor anchor = adoptions.unwanted(level, home);
		if (anchor == null || !Land.around(level, anchor.pos(), 1)) return false;
		BlockPos at = anchor.pos();
		Player giver = level.getPlayerByUUID(anchor.giver());
		if (giver == null || !giver.isAlive() || giver.isSpectator() || !at.closerToCenterThan(giver.position(), AnchorErrand.ABOUT / 2)) return false;
		for (int i = 0; i < 16 && !at.closerToCenterThan(self.position().add(0, 1.5, 0), 4.5); i++) {
			self.teleport(at.getX() + 0.5 + random().nextInt(5) - 2, at.getY() + 1, at.getZ() + 0.5 + random().nextInt(5) - 2);
		}
		if (!at.closerToCenterThan(self.position().add(0, 1.5, 0), 4.5)) return false;
		if (!level.removeBlock(at, false)) return false;
		adoptions.forget(at);
		level.gameEvent(GameEvent.BLOCK_DESTROY, at, GameEvent.Context.of(self));
		self.playSound(SoundEvents.ENDERMAN_SCREAM, 1.0F, 0.7F);
		hold(AnchorErrand.evicted(anchor.given(), anchor.giver()));
		return true;
	}

	private void examine(ServerLevel level) {
		if (examining == 0) return;
		if (self.getTarget() != null) {
			// Anger ends the deal: it keeps the block and pays nothing.
			examining = 0;
			offeredBy = null;
			paying = Offer.IGNORE;
		} else if (--examining == 0) {
			decide(level);
		}
	}

	/** A deal, and whatever it kept put on the nest; then, angry or with nothing more thrown for it, it leaves. */
	private void visitorTick(ServerLevel level) {
		examine(level);
		if (self.getTarget() == null && (examining > 0 || placing != null)) {
			idle = 0;
			return;
		}
		if (self.getTarget() == null && ++idle < VISIT_LINGER) return;
		Nesting.leave(self);
	}

	private void residentTick(ServerLevel level) {
		examine(level);
		if (examining == 0 && placing == null && away == 0 && self.getTarget() == null
				&& random().nextInt(moveOutChance) == 0 && movesOut(level)) {
			return;
		}
		if (self.getTarget() == null && away == 0) {
			if (nextBreed < 0) nextBreed = spread(breedInterval);
			if (++sinceBreed >= nextBreed) {
				sinceBreed = 0;
				nextBreed = spread(breedInterval);
				breed(level);
			}
		}
		if (!level.getGameRules().get(GameRules.MOB_GRIEFING)) return;
		if (examining == 0 && placing == null && away == 0 && self.tickCount % 20 == 0 && evict(level)) return;
		BlockState held = self.getCarriedBlock();
		boolean treasure = held != null && held.is(COVETED);
		if (treasure && placing == null && examining == 0 && away == 0 && self.tickCount % 100 == 0) {
			// Something coveted waits in its arms until there is somewhere to put it.
			placing = spotFor(level);
			return;
		}
		if (treasure) return;
		if (away > 0) {
			if (--away == 0) comeHome(level);
			return;
		}
		if (self.getTarget() != null || examining > 0 || placing != null) return;
		if (nextTrip < 0) nextTrip = spread(tripInterval);
		if (++sinceTrip >= nextTrip) goOff();
	}

	private void babyTick(ServerLevel level) {
		if (++age >= growUp && age % 20 == 0 && readyToGrow(level)) {
			Nesting.growUp(self);
			return;
		}
		if (home != null && random().nextInt(moveOutChance) == 0 && movesOut(level)) return;
		if (home != null && !home.closerToCenterThan(self.position(), teleportHomeRange())) {
			teleportHome();
			return;
		}
		Player near = level.getNearestPlayer(self, 3.0);
		if (near != null && EntitySelector.NO_CREATIVE_OR_SPECTATOR.test(near) && random().nextInt(SHY_BLINK_CHANCE) == 0) {
			blink();
		} else if (random().nextInt(blinkChance) == 0) {
			blink();
		}
	}

	/**
	 * A household with more grown ones, or more young, than its nest is for: this one blinks off and
	 * lives on as a plain enderman, or a stray young one that grows into one. An over-full nest thins
	 * this way, one at a time.
	 */
	private boolean movesOut(ServerLevel level) {
		NestLayout nest = nest();
		if (nest == null) return false;
		Household household = Household.of(level, nest);
		boolean over = baby ? household.young().size() > nest.young.size() : household.adults().size() > nest.residents.size();
		if (!over) return false;
		if (!hopAway()) return false;
		home = null;
		kind = null;
		layout = null;
		Nesting.moveOut(self);
		return true;
	}

	/** 75 to 125% of an interval; in longs, so an interval set out of reach stays out of reach. */
	private int spread(int interval) {
		return (int) Math.min(Integer.MAX_VALUE, (long) interval * (75 + random().nextInt(51)) / 100);
	}

	// Growing and breeding.

	/** Old enough, and its nest wants a grown one, by its split; one with no nest just grows. */
	private boolean readyToGrow(ServerLevel level) {
		NestLayout nest = nest();
		return nest == null || Household.of(level, nest).grows(nest);
	}

	/**
	 * A young one, when the household wants one by its split: two grown ones at home together have it
	 * between them. A lone survivor has none, so a nest cleared down to one stays so.
	 */
	public @Nullable Enderman breed(ServerLevel level) {
		NestLayout nest = nest();
		if (nest == null) return null;
		Household household = Household.of(level, nest);
		if (!household.breeds(nest)) return null;
		Enderman partner = null;
		for (Enderman other : household.adults()) {
			if (other != self && other.getTarget() == null && other.distanceToSqr(self) < 8 * 8) partner = other;
		}
		if (partner == null) return null;
		BlockPos between = BlockPos.containing(self.position().add(partner.position()).scale(0.5));
		Enderman young = Nesting.spawnBaby(level, between, nest, random());
		if (young != null) {
			for (Enderman parent : List.of(self, partner)) {
				level.sendParticles(ParticleTypes.HEART, parent.getX(), parent.getY() + 3.0, parent.getZ(), 3, 0.4, 0.2, 0.4, 0);
			}
			level.sendParticles(ParticleTypes.PORTAL, young.getX(), young.getY() + 0.7, young.getZ(), 40, 0.3, 0.5, 0.3, 0.4);
			young.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.6F, 2.0F);
		}
		return young;
	}

	// Moving about.

	/** Anywhere within a few dozen blocks, as an enderman's own random teleport goes. */
	private boolean hopAway() {
		for (int i = 0; i < 16; i++) {
			double x = self.getX() + (random().nextDouble() - 0.5) * 64.0;
			double y = self.getY() + (random().nextInt(64) - 32);
			double z = self.getZ() + (random().nextDouble() - 0.5) * 64.0;
			if (self.teleport(x, y, z)) return true;
		}
		return false;
	}

	/** Back to a spot near home, as an enderman gets anywhere. */
	public boolean teleportHome() {
		if (home == null) return false;
		for (int i = 0; i < 16; i++) {
			double x = home.getX() + 0.5 + random().nextInt(5) - 2;
			double z = home.getZ() + 0.5 + random().nextInt(5) - 2;
			if (self.teleport(x, home.getY() + 1, z)) return true;
		}
		return false;
	}

	/** A baby's short hop, a few blocks, staying about home. */
	public boolean blink() {
		BlockPos about = home != null && random().nextBoolean() ? home : self.blockPosition();
		for (int i = 0; i < 16; i++) {
			double x = about.getX() + 0.5 + random().nextInt(9) - 4;
			double y = self.getY() + random().nextInt(5) - 2;
			double z = about.getZ() + 0.5 + random().nextInt(9) - 4;
			if (home != null && !home.closerToCenterThan(new Vec3(x, y, z), homeRange())) continue;
			if (self.teleport(x, y, z)) return true;
		}
		return false;
	}

	/** Caught at tag: off in a blink, and now it is "it". */
	void tagged(Enderman by) {
		blink();
		chasing = by;
		chaseTicks = 60 + random().nextInt(80);
		self.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.4F, 2.0F);
	}

	// Trips and the nest's walls.

	/** Off to fetch something: gone in a blink, for a few seconds. */
	public void goOff() {
		sinceTrip = 0;
		nextTrip = spread(tripInterval);
		away = 60 + random().nextInt(140);
		hopAway();
	}

	/** Back home in a blink, holding what it took, and off to put it on the nest. */
	private void comeHome(ServerLevel level) {
		teleportHome();
		self.setCarriedBlock(Stolen.wall(random().nextDouble()));
		placing = spotFor(level);
	}

	/** Where what it carries goes: a coveted block to the middle of the nest while there is room, the rest on its walls. */
	public @Nullable BlockPos spotFor(ServerLevel level) {
		BlockState carried = self.getCarriedBlock();
		if (carried != null && carried.is(COVETED)) {
			BlockPos spot = treasureSpot(level);
			if (spot != null) return spot;
		}
		return growthSpot(level);
	}

	/**
	 * Somewhere on the nest to set a block: an empty spot in its growing band resting on something
	 * or against something, the lowest first, so a nest grows outward and up the way a heap does.
	 * Null when the nest has grown all it can.
	 */
	public @Nullable BlockPos growthSpot(ServerLevel level) {
		List<BlockPos> spots = growthSpots(level);
		return spots.isEmpty() ? null : spots.get(random().nextInt(spots.size()));
	}

	/**
	 * What {@link #growthSpot} picks from: the lowest height with any and the one above it. Worked up
	 * from the bottom so it stops there, since a warren is two hundred blocks across, and only on land
	 * that is loaded, since its far rooms often are not.
	 */
	public List<BlockPos> growthSpots(ServerLevel level) {
		NestLayout nest = nest();
		if (nest == null) return List.of();
		BlockState carried = self.getCarriedBlock();
		Set<BlockPos> spots = new LinkedHashSet<>();
		int last = nest.box().maxY();
		for (int y = nest.box().minY(); y <= last; y++) {
			nest.bandsAt(y, pos -> {
				if (!Land.around(level, pos, 1) || !level.getBlockState(pos).isAir() || !rests(level, pos)) return;
				if (carried != null && !carried.canSurvive(level, pos)) return;
				if (nest.growth(pos.getX(), pos.getY(), pos.getZ())) spots.add(pos);
			});
			if (!spots.isEmpty()) last = Math.min(last, spots.iterator().next().getY() + 1);
		}
		return List.copyOf(spots);
	}

	/** An empty spot in the middle of the nest's main chamber for something coveted, the floor first, then on top of another. */
	public @Nullable BlockPos treasureSpot(ServerLevel level) {
		NestLayout nest = nest();
		if (nest == null) return null;
		BlockState carried = self.getCarriedBlock();
		List<BlockPos> spots = new ArrayList<>();
		for (int dy = 1; dy <= TREASURE_HEIGHT && spots.isEmpty(); dy++) {
			for (BlockPos pos : BlockPos.betweenClosed(nest.origin.offset(-1, dy, -1), nest.origin.offset(1, dy, 1))) {
				if (!treasure(level, nest, pos) || !level.getBlockState(pos).isAir()) continue;
				if (carried != null && !carried.canSurvive(level, pos)) continue;
				spots.add(pos.immutable());
			}
		}
		return spots.isEmpty() ? null : spots.get(random().nextInt(spots.size()));
	}

	/**
	 * Whether a coveted block may go here: in the middle of the main chamber, the three by three
	 * about its centre, up to {@link #TREASURE_HEIGHT}, clear of the stashes so the hoard can still be
	 * reached, on the floor or on another coveted block.
	 */
	static boolean treasure(ServerLevel level, NestLayout nest, BlockPos pos) {
		int dx = pos.getX() - nest.origin.getX(), dy = pos.getY() - nest.origin.getY(), dz = pos.getZ() - nest.origin.getZ();
		if (Math.abs(dx) > 1 || Math.abs(dz) > 1 || dy < 1 || dy > TREASURE_HEIGHT) return false;
		if (nest.cell(pos.getX(), pos.getY(), pos.getZ()) != NestLayout.Cell.ROOM || besideStash(nest, pos)) return false;
		// Nor walling in the anchor somebody comes back to life at.
		Adoptions.Anchor anchor = Adoptions.of(level).anchor(level, nest.origin);
		if (anchor != null && beside(anchor.pos(), pos)) return false;
		BlockState below = level.getBlockState(pos.below());
		return dy == 1 ? below.isFaceSturdy(level, pos.below(), Direction.UP) : below.is(COVETED);
	}

	static boolean besideStash(NestLayout nest, BlockPos pos) {
		return nest.stashes.stream().anyMatch(stash -> beside(stash.pos(), pos));
	}

	private static boolean beside(BlockPos a, BlockPos b) {
		return Math.abs(a.getX() - b.getX()) <= 1 && Math.abs(a.getZ() - b.getZ()) <= 1;
	}

	private static boolean rests(ServerLevel level, BlockPos pos) {
		if (level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return true;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos next = pos.relative(side);
			if (level.getBlockState(next).isFaceSturdy(level, next, side.getOpposite())
					&& level.getBlockState(pos.below()).isSolid()) return true;
		}
		return false;
	}

	/** Puts what it carries down at {@link #placing}, if that is still an empty spot on its nest. */
	boolean placeNow() {
		BlockPos at = placing;
		placing = null;
		BlockState carried = self.getCarriedBlock();
		NestLayout nest = nest();
		if (at == null || carried == null || nest == null || !(self.level() instanceof ServerLevel level)) return false;
		boolean allowed = nest.growth(at.getX(), at.getY(), at.getZ()) || carried.is(COVETED) && treasure(level, nest, at);
		if (!level.getBlockState(at).isAir() || !allowed || !carried.canSurvive(level, at)) return false;
		// Never onto somebody standing there.
		if (!level.getEntities((Entity) null, new AABB(at)).isEmpty()) return false;
		level.setBlockAndUpdate(at, carried);
		level.gameEvent(GameEvent.BLOCK_PLACE, at, GameEvent.Context.of(self, carried));
		carried.getSounds(level).placeSound().ifPresent(sound -> level.playSound(null, at, sound.value(), self.getSoundSource(), 1.0F, 0.9F));
		self.setCarriedBlock(null);
		return true;
	}

	// Bartering.

	/** What it makes of a block thrown for it. */
	public enum Offer {
		/** Not a block: left lying. */
		IGNORE,
		/** One it could have picked up itself: taken for the nest, nothing given back. */
		KEEP,
		/** A plain block it could never have lifted: taken, and paid for. */
		PAY,
		/** One in {@link #COVETED}: paid for from a better table, the first few in a day, and set in the middle of its nest. */
		COVET,
		/** A respawn anchor: handed back, or taken in, by what the nest makes of whoever threw it. */
		ANCHOR,
		/** Anything with something inside it, in parts, or not a whole block, and what is in {@link #REFUSED}: thrown back. */
		REFUSE
	}

	public static Offer judge(ItemStack stack) {
		if (!(stack.getItem() instanceof BlockItem item)) return Offer.IGNORE;
		Block block = item.getBlock();
		BlockState state = block.defaultBlockState();
		if (block == Blocks.RESPAWN_ANCHOR) return Offer.ANCHOR;
		if (state.is(COVETED)) return Offer.COVET;
		if (state.is(REFUSED) || block instanceof EntityBlock
				|| state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) || state.hasProperty(BlockStateProperties.BED_PART)) {
			return Offer.REFUSE;
		}
		if (state.is(BlockTags.ENDERMAN_HOLDABLE)) return Offer.KEEP;
		return state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? Offer.PAY : Offer.REFUSE;
	}

	/** Whether it goes for this item lying on the ground: a block, thrown by a player it is not after. */
	public boolean wants(ItemEntity item) {
		return wants(self, item);
	}

	/** Whether this enderman, of a nest or not, would go for this item. */
	static boolean wants(Enderman enderman, ItemEntity item) {
		if (!item.isAlive() || judge(item.getItem()) == Offer.IGNORE) return false;
		if (!(item.getOwner() instanceof Player player) || player.isSpectator()) return false;
		return enderman.getTarget() != player && !(enderman.level() instanceof ServerLevel server && enderman.isAngryAt(player, server));
	}

	/**
	 * Picks up the offering. One it refuses goes straight back toward whoever threw it, the whole
	 * stack as it came; otherwise it takes one block and starts looking it over.
	 */
	void take(ItemEntity item) {
		Player from = (Player) item.getOwner();
		Offer offer = judge(item.getItem());
		self.getNavigation().stop();
		if (offer == Offer.ANCHOR) {
			ItemStack anchor = item.getItem().copy();
			item.discard();
			if (Adoptions.of((ServerLevel) self.level()).tier(home, from.getUUID()) == Tier.STRANGER) {
				AnchorErrand.hurl(self, anchor, from);
			} else {
				hold(AnchorErrand.offered(anchor, from.getUUID()));
				self.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 1.5F);
			}
			return;
		}
		if (offer == Offer.REFUSE) {
			ItemStack back = item.getItem().copy();
			item.discard();
			BehaviorUtils.throwItem(self, back, from.position().add(0, 1, 0));
			self.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 0.6F);
			return;
		}
		ItemStack one = item.getItem().split(1);
		if (item.getItem().isEmpty()) item.discard();
		self.setCarriedBlock(((BlockItem) one.getItem()).getBlock().defaultBlockState());
		offeredBy = from.getUUID();
		paying = offer;
		examining = EXAMINE;
		placing = null;
		self.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 1.5F);
	}

	/**
	 * Done looking it over. A block it could never have lifted is paid for, toward whoever threw it,
	 * and tucked away; a coveted one is set in the middle of the nest, and paid for better while the
	 * nest has not had its fill of them from that player for the day; one it
	 * could have lifted it keeps for nothing, for the walls.
	 */
	private void decide(ServerLevel level) {
		Player from = offeredBy == null ? null : level.getPlayerByUUID(offeredBy);
		Offer offer = paying;
		boolean best = offeredBy != null && Adoptions.of(level).dealt(nest(), offeredBy, offer == Offer.COVET, Adoptions.day(level));
		offeredBy = null;
		paying = Offer.IGNORE;
		if (offer == Offer.PAY || offer == Offer.COVET) {
			LootTable table = level.getServer().reloadableRegistries().getLootTable(best ? COVETED_BARTER : BARTER);
			List<ItemStack> paid = table.getRandomItems(new LootParams.Builder(level)
				.withParameter(LootContextParams.THIS_ENTITY, self).create(LootContextParamSets.PIGLIN_BARTER));
			Vec3 toward = from != null && self.closerThan(from, 16) ? from.position()
				: self.position().add(random().nextInt(5) - 2, 0, random().nextInt(5) - 2);
			for (ItemStack stack : paid) BehaviorUtils.throwItem(self, stack, toward.add(0, 1, 0));
			self.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, best ? 2.0F : 1.8F);
			if (offer == Offer.PAY) {
				self.setCarriedBlock(null);
				return;
			}
		}
		if (nest() != null && level.getGameRules().get(GameRules.MOB_GRIEFING)) placing = spotFor(level);
	}

	// Goals.

	/** Stands still while it looks over what it was given. */
	private final class HoldStillWhileExamining extends Goal {
		HoldStillWhileExamining() {
			setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP));
		}

		@Override
		public boolean canUse() {
			return examining > 0 && self.getTarget() == null;
		}

		@Override
		public void start() {
			self.getNavigation().stop();
		}
	}

	/** Goes over to a block somebody threw for it and picks it up. */
	private final class TakeOffering extends Goal {
		private @Nullable ItemEntity offering;
		private int trying;
		private int untilLook;
		/** Offerings it could not get to, passed over for the rest while they lie there. */
		private final List<ItemEntity> outOfReach = new ArrayList<>();

		TakeOffering() {
			setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
		}

		@Override
		public boolean canUse() {
			// Never while bringing something home: what it took next would take the place of what it carries.
			if (nest() == null || self.getTarget() != null || examining > 0 || away > 0 || placing != null || errand != null) return false;
			// A countdown, not the tick count: a mob's goals are offered a start only every other tick,
			// odd or even by its id, and a test of tickCount % 10 never comes round for half of them.
			if (--untilLook > 0) return false;
			untilLook = reducedTickDelay(10);
			outOfReach.removeIf(item -> !item.isAlive());
			List<ItemEntity> near = self.level().getEntitiesOfClass(ItemEntity.class, self.getBoundingBox().inflate(BARTER_REACH),
				item -> wants(item) && !outOfReach.contains(item));
			if (near.isEmpty()) return false;
			near.sort((a, b) -> Double.compare(self.distanceToSqr(a), self.distanceToSqr(b)));
			offering = near.getFirst();
			return true;
		}

		@Override
		public void start() {
			trying = 0;
			self.getNavigation().moveTo(offering, 1.0);
		}

		@Override
		public boolean canContinueToUse() {
			return offering != null && wants(offering) && self.getTarget() == null && examining == 0 && errand == null && trying < OFFERING_TRIES;
		}

		@Override
		public void tick() {
			trying++;
			idle = 0;
			self.getLookControl().setLookAt(offering);
			if (self.distanceToSqr(offering) < 2.5 * 2.5) {
				take(offering);
				offering = null;
			} else if (self.getNavigation().isDone()) {
				self.getNavigation().moveTo(offering, 1.0);
			}
		}

		@Override
		public void stop() {
			if (offering != null && trying >= OFFERING_TRIES) outOfReach.add(offering);
			offering = null;
		}
	}

	/** Carries what it brought back to its spot on the nest and sets it down. */
	private final class BringHome extends Goal {
		private int trying;

		BringHome() {
			setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
		}

		@Override
		public boolean canUse() {
			return placing != null && away == 0 && examining == 0 && self.getTarget() == null;
		}

		@Override
		public void start() {
			trying = 0;
			self.getNavigation().moveTo(placing.getX() + 0.5, placing.getY(), placing.getZ() + 0.5, 1.0);
		}

		@Override
		public boolean canContinueToUse() {
			return canUse();
		}

		@Override
		public void tick() {
			BlockPos at = placing;
			self.getLookControl().setLookAt(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
			if (at.closerToCenterThan(self.position().add(0, 1.5, 0), 3.5)) {
				self.getNavigation().stop();
				placeNow();
				return;
			}
			if (++trying > 200 || self.getNavigation().isDone()) {
				// Cannot walk it: blink to beside the spot instead.
				for (int i = 0; i < 8 && !self.teleport(at.getX() + 0.5 + random().nextInt(3) - 1, at.getY() + 1,
					at.getZ() + 0.5 + random().nextInt(3) - 1); i++) {}
				if (!at.closerToCenterThan(self.position().add(0, 1.5, 0), 4.5)) placing = null;
			}
		}
	}

	/** Walks back toward home when it has strayed, or teleports there from far off. */
	private final class GoHome extends Goal {
		GoHome() {
			setFlags(EnumSet.of(Flag.MOVE));
		}

		@Override
		public boolean canUse() {
			return home != null && away == 0 && examining == 0 && placing == null && self.getTarget() == null
				&& (errand == null || errand.waiting(self)) && !home.closerToCenterThan(self.position(), homeRange());
		}

		@Override
		public void start() {
			if (!home.closerToCenterThan(self.position(), teleportHomeRange())
					|| !self.getNavigation().moveTo(home.getX() + 0.5, home.getY() + 1, home.getZ() + 0.5, 1.0)) {
				teleportHome();
			}
		}

		@Override
		public boolean canContinueToUse() {
			return home != null && self.getTarget() == null && !self.getNavigation().isDone()
				&& !home.closerToCenterThan(self.position(), 3);
		}

		@Override
		public void tick() {
			if (self.getNavigation().isStuck()) teleportHome();
		}
	}

	/**
	 * Tag, with the other young ones: one runs at another, and the one caught blinks off and is
	 * "it", running back at whoever caught it.
	 */
	private final class Tag extends Goal {
		private @Nullable Enderman mate;
		private int ticks;

		Tag() {
			setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
		}

		@Override
		public boolean canUse() {
			if (chasing != null && chasing.isAlive() && chaseTicks > 0) {
				mate = chasing;
				ticks = chaseTicks;
				return true;
			}
			if (random().nextInt(tagChance) != 0) return false;
			List<Enderman> others = self.level().getEntitiesOfClass(Enderman.class, self.getBoundingBox().inflate(12),
				other -> other != self && other.isAlive() && Nesting.isBaby(other));
			if (others.isEmpty()) return false;
			mate = others.get(random().nextInt(others.size()));
			ticks = 60 + random().nextInt(80);
			return true;
		}

		@Override
		public boolean canContinueToUse() {
			return mate != null && mate.isAlive() && ticks > 0 && self.distanceToSqr(mate) < 20 * 20;
		}

		@Override
		public void start() {
			chasing = null;
			chaseTicks = 0;
			self.getNavigation().moveTo(mate, 1.4);
		}

		@Override
		public void stop() {
			mate = null;
			self.getNavigation().stop();
		}

		@Override
		public void tick() {
			ticks--;
			self.getLookControl().setLookAt(mate, 30.0F, 30.0F);
			if (ticks % 10 == 0) self.getNavigation().moveTo(mate, 1.4);
			if (self.distanceToSqr(mate) < 1.8 * 1.8) {
				Keeper other = Nesting.keeper(mate);
				if (other != null) other.tagged(self);
				ticks = 0;
			}
		}
	}
}
