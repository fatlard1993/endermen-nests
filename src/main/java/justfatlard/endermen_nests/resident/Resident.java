package justfatlard.endermen_nests.resident;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.Stolen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/**
 * An enderman that lives at a nest. It keeps near home, never takes a block from anywhere near (it
 * would take the nest apart), now and then goes off and comes back with something stolen to add to
 * its nest, and barters: throw it a block and it takes it, looks it over, and throws something back
 * if it is one it could never have lifted itself.
 *
 * <p>Built on the vanilla enderman and adding no synced data, so every client draws it as one.
 */
public class Resident extends Enderman {

	/** How far a resident strays before it heads back. */
	public static final int HOME_RANGE = 10;
	/** Past this it does not walk back, it teleports. */
	public static final int TELEPORT_HOME = 32;
	/** How far off it notices a block thrown for it. */
	public static final int BARTER_REACH = 10;
	/** How long it turns a thrown block over before it pays for it. */
	public static final int EXAMINE = 50;
	/** What a thrown block buys: the hoard's sort of thing, and End stuff. */
	public static final ResourceKey<LootTable> BARTER = ResourceKey.create(Registries.LOOT_TABLE, EndermenNests.id("gameplay/barter"));

	private @Nullable BlockPos home;
	/** Ticks left turning over a block somebody threw it, and who threw it. */
	private int examining;
	private @Nullable UUID offeredBy;
	/** What it makes of what it is looking over. */
	private Offer paying = Offer.IGNORE;

	/** The nest it was born in, to know where its walls may grow; null for one from a spawn egg. */
	private @Nullable NestKind nestKind;
	private long nestSeed;
	private @Nullable NestLayout layout;
	/** Ticks spent at home since its last trip, and how many until the next. */
	private int sinceTrip;
	private int nextTrip = -1;
	/** Ticks left of a trip it is away on. */
	private int away;
	/** Where it is taking what it brought back. */
	private @Nullable BlockPos placing;

	/** How high the pile of coveted things in the middle of a nest goes. */
	public static final int TREASURE_HEIGHT = 2;

	/** Ticks at home between trips, before the spread of 75 to 125%. Ten minutes. */
	public static final int TRIP_INTERVAL = 12000;
	private static int tripInterval = TRIP_INTERVAL;

	public Resident(EntityType<? extends Enderman> type, Level level) {
		super(type, level);
	}

	@Override
	protected void registerGoals() {
		super.registerGoals();
		// The vanilla pair that picks blocks up and puts them down elsewhere: a resident keeps its hoard.
		goalSelector.removeAllGoals(goal -> goal.getClass().getName().endsWith("$EndermanLeaveBlockGoal")
			|| goal.getClass().getName().endsWith("$EndermanTakeBlockGoal"));
		goalSelector.addGoal(1, new HoldStillWhileExamining());
		goalSelector.addGoal(3, new TakeOffering());
		goalSelector.addGoal(5, new BringHome());
		goalSelector.addGoal(6, new GoHome());
	}

	public @Nullable BlockPos home() {
		return home;
	}

	public void setHome(@Nullable BlockPos home) {
		this.home = home == null ? null : home.immutable();
		if (home != null) setHomeTo(home, HOME_RANGE);
		else clearHome();
	}

	/** The nest whose walls it adds to, and its home in the middle of it. */
	public void setNest(NestLayout layout) {
		this.nestKind = layout.kind;
		this.nestSeed = layout.seed;
		this.layout = layout;
		setHome(layout.origin);
	}

	public @Nullable NestLayout nest() {
		if (layout == null && nestKind != null && home != null) layout = new NestLayout(nestKind, home, nestSeed);
		return layout;
	}

	public @Nullable BlockPos placing() {
		return placing;
	}

	public boolean isAway() {
		return away > 0;
	}

	/** For the test: how long a resident stays home between trips. */
	public static void useTripInterval(int ticks) {
		tripInterval = ticks;
	}

	public boolean isExamining() {
		return examining > 0;
	}

	/** Set on a player for raiding its nest's hoard, and stay angry a while, as when stared at. */
	public void angerAt(Player player) {
		setTarget(player);
		setPersistentAngerTarget(EntityReference.of(player));
		startPersistentAngerTimer();
	}

	// Trips.

	@Override
	protected void customServerAiStep(ServerLevel level) {
		super.customServerAiStep(level);
		if (examining > 0) {
			if (getTarget() != null) {
				// Anger ends the deal: it keeps the block and pays nothing.
				examining = 0;
				offeredBy = null;
				paying = Offer.IGNORE;
			} else if (--examining == 0) {
				decide(level);
			}
		}
		if (nest() == null || !level.getGameRules().get(GameRules.MOB_GRIEFING)) return;
		BlockState held = getCarriedBlock();
		boolean treasure = held != null && held.is(COVETED);
		if (treasure && placing == null && examining == 0 && away == 0 && tickCount % 100 == 0) {
			// Something coveted waits in its arms until there is somewhere to put it.
			placing = spotFor(level);
			return;
		}
		if (treasure) return;
		if (away > 0) {
			if (--away == 0) comeHome(level);
			return;
		}
		if (getTarget() != null || examining > 0 || placing != null) return;
		if (nextTrip < 0) nextTrip = spread();
		if (++sinceTrip >= nextTrip) goOff();
	}

	private int spread() {
		return tripInterval * (75 + random.nextInt(51)) / 100;
	}

	/** Off to fetch something: gone in a blink, for a few seconds. */
	public void goOff() {
		sinceTrip = 0;
		nextTrip = spread();
		away = 60 + random.nextInt(140);
		for (int i = 0; i < 16 && !teleport(); i++) {}
	}

	/** Back home in a blink, holding what it took, and off to put it on the nest. */
	private void comeHome(ServerLevel level) {
		teleportHome();
		setCarriedBlock(Stolen.wall(random.nextDouble()));
		placing = spotFor(level);
	}

	/**
	 * Somewhere on the nest to set a block: an empty spot in its growing band resting on something
	 * or against something, the lowest first, so a nest grows outward and up the way a heap does.
	 * Null when the nest has grown all it can.
	 */
	public @Nullable BlockPos growthSpot(ServerLevel level) {
		NestLayout nest = nest();
		if (nest == null) return null;
		BlockState carried = getCarriedBlock();
		BoundingBox box = nest.box();
		List<BlockPos> spots = new ArrayList<>();
		int lowest = Integer.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
			if ((long) pos.getY() > (long) lowest + 1 || !nest.growth(pos.getX(), pos.getY(), pos.getZ())) continue;
			if (!level.getBlockState(pos).isAir() || !rests(level, pos)) continue;
			if (carried != null && !carried.canSurvive(level, pos)) continue;
			if (pos.getY() < lowest) {
				lowest = pos.getY();
				spots.removeIf(p -> p.getY() > pos.getY() + 1);
			}
			spots.add(pos.immutable());
		}
		return spots.isEmpty() ? null : spots.get(random.nextInt(spots.size()));
	}

	/** Where what it carries goes: a coveted block to the middle of the nest while there is room, the rest on its walls. */
	public @Nullable BlockPos spotFor(ServerLevel level) {
		BlockState carried = getCarriedBlock();
		if (carried != null && carried.is(COVETED)) {
			BlockPos spot = treasureSpot(level);
			if (spot != null) return spot;
		}
		return growthSpot(level);
	}

	/** An empty spot in the middle of the nest's main chamber for something coveted, the floor first, then on top of another. */
	public @Nullable BlockPos treasureSpot(ServerLevel level) {
		NestLayout nest = nest();
		if (nest == null) return null;
		BlockState carried = getCarriedBlock();
		List<BlockPos> spots = new ArrayList<>();
		for (int dy = 1; dy <= TREASURE_HEIGHT && spots.isEmpty(); dy++) {
			for (BlockPos pos : BlockPos.betweenClosed(nest.origin.offset(-1, dy, -1), nest.origin.offset(1, dy, 1))) {
				if (!treasure(level, nest, pos) || !level.getBlockState(pos).isAir()) continue;
				if (carried != null && !carried.canSurvive(level, pos)) continue;
				spots.add(pos.immutable());
			}
		}
		return spots.isEmpty() ? null : spots.get(random.nextInt(spots.size()));
	}

	/**
	 * Whether a coveted block may go here: in the middle of the main chamber, the three by three
	 * about its centre, up to {@link #TREASURE_HEIGHT}, clear of the stashes so the hoard can still be
	 * reached, on the floor or on another coveted block.
	 */
	static boolean treasure(ServerLevel level, NestLayout nest, BlockPos pos) {
		int dx = pos.getX() - nest.origin.getX(), dy = pos.getY() - nest.origin.getY(), dz = pos.getZ() - nest.origin.getZ();
		if (Math.abs(dx) > 1 || Math.abs(dz) > 1 || dy < 1 || dy > TREASURE_HEIGHT) return false;
		if (nest.cell(pos.getX(), pos.getY(), pos.getZ()) != NestLayout.Cell.ROOM) return false;
		for (NestLayout.Stash stash : nest.stashes) {
			if (Math.abs(stash.pos().getX() - pos.getX()) <= 1 && Math.abs(stash.pos().getZ() - pos.getZ()) <= 1) return false;
		}
		BlockState below = level.getBlockState(pos.below());
		return dy == 1 ? below.isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP) : below.is(COVETED);
	}

	private static boolean rests(ServerLevel level, BlockPos pos) {
		if (level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP)) return true;
		for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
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
		BlockState carried = getCarriedBlock();
		NestLayout nest = nest();
		if (at == null || carried == null || nest == null || !(level() instanceof ServerLevel level)) return false;
		boolean allowed = nest.growth(at.getX(), at.getY(), at.getZ()) || carried.is(COVETED) && treasure(level, nest, at);
		if (!level.getBlockState(at).isAir() || !allowed || !carried.canSurvive(level, at)) return false;
		// Never onto somebody standing there.
		if (!level.getEntities((net.minecraft.world.entity.Entity) null, new net.minecraft.world.phys.AABB(at)).isEmpty()) return false;
		level.setBlockAndUpdate(at, carried);
		level.gameEvent(GameEvent.BLOCK_PLACE, at, GameEvent.Context.of(this, carried));
		carried.getSounds(level).placeSound().ifPresent(sound -> level.playSound(null, at, sound.value(), getSoundSource(), 1.0F, 0.9F));
		setCarriedBlock(null);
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
		/** One in {@link #COVETED}, End things and eyes and purple: paid for from a better table, and set on its nest. */
		COVET,
		/** Anything with something inside it, in parts, or not a whole block, and what is in {@link #REFUSED}: thrown back. */
		REFUSE
	}

	/** Blocks it throws back whatever they are: TNT, wither roses. */
	public static final TagKey<Block> REFUSED = TagKey.create(Registries.BLOCK, EndermenNests.id("refused"));
	/** Blocks it wants above all others, whatever shape they are. */
	public static final TagKey<Block> COVETED = TagKey.create(Registries.BLOCK, EndermenNests.id("coveted"));
	/** What a coveted block buys. */
	public static final ResourceKey<LootTable> COVETED_BARTER = ResourceKey.create(Registries.LOOT_TABLE, EndermenNests.id("gameplay/coveted_barter"));

	public static Offer judge(ItemStack stack) {
		if (!(stack.getItem() instanceof BlockItem item)) return Offer.IGNORE;
		Block block = item.getBlock();
		BlockState state = block.defaultBlockState();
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
		if (!item.isAlive() || judge(item.getItem()) == Offer.IGNORE) return false;
		if (!(item.getOwner() instanceof Player player) || player.isSpectator()) return false;
		return getTarget() != player && !(level() instanceof ServerLevel server && isAngryAt(player, server));
	}

	/**
	 * Picks up the offering. One it refuses goes straight back toward whoever threw it, the whole
	 * stack as it came; otherwise it takes one block and starts looking it over.
	 */
	void take(ItemEntity item) {
		Player from = (Player) item.getOwner();
		Offer offer = judge(item.getItem());
		getNavigation().stop();
		if (offer == Offer.REFUSE) {
			ItemStack back = item.getItem().copy();
			item.discard();
			BehaviorUtils.throwItem(this, back, from.position().add(0, 1, 0));
			playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 0.6F);
			return;
		}
		ItemStack one = item.getItem().split(1);
		if (item.getItem().isEmpty()) item.discard();
		setCarriedBlock(((BlockItem) one.getItem()).getBlock().defaultBlockState());
		offeredBy = from.getUUID();
		paying = offer;
		examining = EXAMINE;
		placing = null;
		playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 1.5F);
	}

	/**
	 * Done looking it over. A block it could never have lifted is paid for, toward whoever threw it,
	 * and tucked away; a coveted one is paid for better and set on the nest like one it could have
	 * lifted, which it keeps for nothing.
	 */
	private void decide(ServerLevel level) {
		Player from = offeredBy == null ? null : level.getPlayerByUUID(offeredBy);
		Offer offer = paying;
		offeredBy = null;
		paying = Offer.IGNORE;
		if (offer == Offer.PAY || offer == Offer.COVET) {
			LootTable table = level.getServer().reloadableRegistries().getLootTable(offer == Offer.COVET ? COVETED_BARTER : BARTER);
			List<ItemStack> paid = table.getRandomItems(new LootParams.Builder(level)
				.withParameter(LootContextParams.THIS_ENTITY, this).create(LootContextParamSets.PIGLIN_BARTER));
			Vec3 toward = from != null && closerThan(from, 16) ? from.position() : position().add(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
			for (ItemStack stack : paid) BehaviorUtils.throwItem(this, stack, toward.add(0, 1, 0));
			playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, offer == Offer.COVET ? 2.0F : 1.8F);
			if (offer == Offer.PAY) {
				setCarriedBlock(null);
				return;
			}
		}
		if (nest() != null && level.getGameRules().get(GameRules.MOB_GRIEFING)) placing = spotFor(level);
	}

	// Saving.

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {
		super.addAdditionalSaveData(output);
		output.storeNullable("nest_home", BlockPos.CODEC, home);
		if (nestKind != null) {
			output.putString("nest_kind", nestKind.id);
			output.putLong("nest_seed", nestSeed);
		}
		output.putInt("nest_since_trip", sinceTrip);
		output.putInt("nest_next_trip", nextTrip);
		output.putInt("nest_away", away);
		output.storeNullable("nest_placing", BlockPos.CODEC, placing);
	}

	@Override
	protected void readAdditionalSaveData(ValueInput input) {
		super.readAdditionalSaveData(input);
		setHome(input.read("nest_home", BlockPos.CODEC).orElse(null));
		nestKind = input.getString("nest_kind").map(NestKind::byId).orElse(null);
		nestSeed = input.getLongOr("nest_seed", 0L);
		layout = null;
		sinceTrip = input.getIntOr("nest_since_trip", 0);
		nextTrip = input.getIntOr("nest_next_trip", -1);
		away = input.getIntOr("nest_away", 0);
		placing = input.read("nest_placing", BlockPos.CODEC).orElse(null);
	}

	/** It lives here: it never despawns, nest or no nest. */
	@Override
	public boolean removeWhenFarAway(double distanceSquared) {
		return false;
	}

	// Goals.

	/** Stands still while it looks over what it was given. */
	private final class HoldStillWhileExamining extends Goal {
		HoldStillWhileExamining() {
			setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP));
		}

		@Override
		public boolean canUse() {
			return examining > 0 && getTarget() == null;
		}

		@Override
		public void start() {
			getNavigation().stop();
		}
	}

	/** Goes over to a block somebody threw for it and picks it up. */
	private final class TakeOffering extends Goal {
		private @Nullable ItemEntity offering;
		private int trying;

		TakeOffering() {
			setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
		}

		@Override
		public boolean canUse() {
			if (getTarget() != null || examining > 0 || away > 0 || tickCount % 10 != 0) return false;
			List<ItemEntity> near = level().getEntitiesOfClass(ItemEntity.class, getBoundingBox().inflate(BARTER_REACH), Resident.this::wants);
			if (near.isEmpty()) return false;
			near.sort((a, b) -> Double.compare(distanceToSqr(a), distanceToSqr(b)));
			offering = near.getFirst();
			return true;
		}

		@Override
		public void start() {
			trying = 0;
			getNavigation().moveTo(offering, 1.0);
		}

		@Override
		public boolean canContinueToUse() {
			return offering != null && wants(offering) && getTarget() == null && examining == 0 && trying < 200;
		}

		@Override
		public void tick() {
			trying++;
			getLookControl().setLookAt(offering);
			if (distanceToSqr(offering) < 2.5 * 2.5) {
				take(offering);
				offering = null;
			} else if (getNavigation().isDone()) {
				getNavigation().moveTo(offering, 1.0);
			}
		}

		@Override
		public void stop() {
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
			return placing != null && away == 0 && examining == 0 && getTarget() == null;
		}

		@Override
		public void start() {
			trying = 0;
			getNavigation().moveTo(placing.getX() + 0.5, placing.getY(), placing.getZ() + 0.5, 1.0);
		}

		@Override
		public boolean canContinueToUse() {
			return canUse();
		}

		@Override
		public void tick() {
			BlockPos at = placing;
			getLookControl().setLookAt(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
			if (at.closerToCenterThan(position().add(0, 1.5, 0), 3.5)) {
				getNavigation().stop();
				placeNow();
				return;
			}
			if (++trying > 200 || getNavigation().isDone()) {
				// Cannot walk it: blink to beside the spot instead.
				for (int i = 0; i < 8 && !teleport(at.getX() + 0.5 + random.nextInt(3) - 1, at.getY() + 1, at.getZ() + 0.5 + random.nextInt(3) - 1); i++) {}
				if (!at.closerToCenterThan(position().add(0, 1.5, 0), 4.5)) placing = null;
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
			return home != null && away == 0 && examining == 0 && placing == null && getTarget() == null
				&& !home.closerToCenterThan(position(), HOME_RANGE);
		}

		@Override
		public void start() {
			if (!home.closerToCenterThan(position(), TELEPORT_HOME) || !getNavigation().moveTo(home.getX() + 0.5, home.getY() + 1, home.getZ() + 0.5, 1.0)) {
				teleportHome();
			}
		}

		@Override
		public boolean canContinueToUse() {
			return home != null && getTarget() == null && !getNavigation().isDone()
				&& !home.closerToCenterThan(position(), 3);
		}

		@Override
		public void tick() {
			if (getNavigation().isStuck()) teleportHome();
		}
	}

	/** Back to a spot near home, as an enderman gets anywhere. */
	public boolean teleportHome() {
		if (home == null) return false;
		for (int i = 0; i < 16; i++) {
			double x = home.getX() + 0.5 + random.nextInt(5) - 2;
			double z = home.getZ() + 0.5 + random.nextInt(5) - 2;
			if (teleport(x, home.getY() + 1, z)) return true;
		}
		return false;
	}
}
