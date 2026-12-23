package justfatlard.endermen_nests.resident;

import java.util.List;
import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.chase.Chases;
import justfatlard.endermen_nests.mixin.MobAccess;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.Rift;
import justfatlard.pandorical.api.PandoricalApi;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Nest endermen and babies are the game's own endermen, with a {@link Keeper} attached: no entity
 * type of their own and no spawn eggs. The attachment is the truth, saved with the enderman, and
 * everything else follows it on every load ({@link #dress}): the goals, a baby's size and speed,
 * and the baby model on Pandorical clients. Every client sees an enderman.
 *
 * <p>Babies come from nests, by worldgen and by breeding there, and from an enderman spawn egg
 * used on an enderman, as an egg used on a zombie makes a baby zombie. None spawn anywhere else.
 */
public final class Nesting {

	private Nesting() {}

	public static final AttachmentType<Keeper> KEEPER = AttachmentRegistry.createPersistent(EndermenNests.id("keeper"), Keeper.CODEC);

	/** A baby is half an enderman, through the scale attribute every client reads. */
	public static final float SCALE = 0.5F;
	/** A big head on a short body, drawn at the size the scale attribute gives it. */
	public static final Identifier MODEL = EndermenNests.id("baby_enderman");
	private static final Identifier SIZE = EndermenNests.id("baby_size");
	private static final Identifier HEALTH = EndermenNests.id("baby_health");
	private static final Identifier SPEED = EndermenNests.id("baby_speed");
	private static final Identifier MEEK = EndermenNests.id("baby_meek");
	/** Ticks between a plain enderman's looks for a block thrown for it near a nest. */
	private static final int VISIT_LOOK = 10;
	/** As far as a nest's home can be from an enderman that might be within its residents' range. */
	private static final int NEST_SEARCH = Math.max(Keeper.TELEPORT_HOME, NestLayout.FARTHEST + Keeper.PAST_REACH);

	public static void register() {
		PandoricalApi.content().registerModAssets(EndermenNests.MOD_ID);
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof Enderman enderman) dress(enderman);
		});
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (entity instanceof Enderman enderman && isBaby(enderman) && entity.level() instanceof ServerLevel level) {
				burst(level, enderman, source.getEntity());
			}
			return true;
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			Keeper keeper = keeper(entity);
			if (keeper == null || !(entity.level() instanceof ServerLevel level)) return;
			if (source.getEntity() instanceof Player player && player.canBeSeenAsEnemy() && isResident(entity) && keeper.startedBy(player)) {
				Adoptions.of(level).killed(keeper.home(), player.getUUID());
			}
			keeper.dropAnchor(level);
		});
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (source.getEntity() instanceof Player player && isResident(entity)) keeper(entity).struckBy(player);
			return true;
		});
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (!(level instanceof ServerLevel server) || !(entity instanceof Enderman parent) || player.isSpectator()) return InteractionResult.PASS;
			ItemStack held = player.getItemInHand(hand);
			if (!(held.getItem() instanceof SpawnEggItem) || !SpawnEggItem.spawnsEntity(held, parent.getType())) return InteractionResult.PASS;
			Enderman baby = EntityTypes.ENDERMAN.create(server, EntitySpawnReason.SPAWN_ITEM_USE);
			if (baby == null) return InteractionResult.PASS;
			baby.snapTo(parent.getX(), parent.getY(), parent.getZ(), parent.getYRot(), 0F);
			baby.finalizeSpawn(server, server.getCurrentDifficultyAt(baby.blockPosition()), EntitySpawnReason.SPAWN_ITEM_USE, null);
			baby.setAttached(KEEPER, Keeper.stray());
			baby.applyComponentsFromItemStack(held);
			server.addFreshEntity(baby);
			held.consume(1, player);
			return InteractionResult.SUCCESS;
		});
	}

	public static @Nullable Keeper keeper(@Nullable Entity entity) {
		return entity instanceof Enderman enderman ? enderman.getAttached(KEEPER) : null;
	}

	public static boolean isBaby(@Nullable Entity entity) {
		Keeper keeper = keeper(entity);
		return keeper != null && keeper.isBaby();
	}

	/** A grown enderman of a nest. */
	public static boolean isResident(@Nullable Entity entity) {
		Keeper keeper = keeper(entity);
		return keeper != null && !keeper.isBaby() && keeper.home() != null && !keeper.isVisiting();
	}

	/**
	 * Whether this enderman lets a player look it in the eye: one of a nest that knows them, and not
	 * after them for something else already. A visitor only deals for the nest, and minds as ever.
	 */
	public static boolean letsLook(Enderman enderman, Player player) {
		return isResident(enderman) && enderman.getTarget() != player && enderman.level() instanceof ServerLevel level
			&& !enderman.isAngryAt(player, level)
			&& Adoptions.of(level).tier(keeper(enderman).home(), player.getUUID()).atLeast(Tier.KNOWN);
	}

	/** Every server tick of an enderman, from {@code Enderman.customServerAiStep}. */
	public static void tick(Enderman enderman, ServerLevel level) {
		Keeper keeper = enderman.getAttached(KEEPER);
		if (keeper != null) keeper.tick(level);
		else if ((enderman.tickCount + enderman.getId()) % VISIT_LOOK == 0) visit(enderman, level);
	}

	/**
	 * A plain enderman with a block thrown for it, anywhere a nest's own residents may roam without
	 * being fetched home, comes to deal on that nest's behalf as one of its own would.
	 */
	static void visit(Enderman enderman, ServerLevel level) {
		if (enderman.isNoAi() || enderman.getTarget() != null || Chases.of(enderman) != null) return;
		AABB reach = enderman.getBoundingBox().inflate(Keeper.BARTER_REACH);
		if (level.getEntitiesOfClass(ItemEntity.class, reach, item -> Keeper.wants(enderman, item)).isEmpty()) return;
		NestLayout nest = nestNear(level, enderman.position());
		if (nest == null) return;
		enderman.setAttached(KEEPER, Keeper.visitor(nest));
		dress(enderman);
	}

	/** The nest with the nearest middle among those whose residents' range takes in {@code at}. */
	public static @Nullable NestLayout nestNear(ServerLevel level, Vec3 at) {
		NestLayout nearest = null;
		for (Enderman resident : level.getEntitiesOfClass(Enderman.class, new AABB(at, at).inflate(NEST_SEARCH), Nesting::isResident)) {
			Keeper keeper = resident.getAttached(KEEPER);
			NestLayout nest = keeper.nest();
			if (nest == null || !keeper.home().closerToCenterThan(at, keeper.teleportHomeRange())) continue;
			if (nearest == null || keeper.home().distToCenterSqr(at) < nearest.origin.distToCenterSqr(at)) nearest = nest;
		}
		return nearest;
	}

	/**
	 * One that has left its nest for good: a grown one a plain enderman again, a young one a stray,
	 * with nothing keeping it home or keeping it from despawning.
	 */
	static void moveOut(Enderman enderman) {
		enderman.clearHome();
		((MobAccess) enderman).endermenNests$setPersistenceRequired(false);
		if (!isBaby(enderman)) leave(enderman);
	}

	/** A visitor done dealing: a plain enderman again, with the enderman's own goals back. */
	static void leave(Enderman enderman) {
		MobAccess goals = (MobAccess) enderman;
		goals.endermenNests$goals().removeAllGoals(goal -> true);
		goals.endermenNests$targets().removeAllGoals(goal -> true);
		goals.endermenNests$registerGoals();
		enderman.removeAttached(KEEPER);
	}

	/**
	 * Puts on what its keeper says it is, once per load: a resident or a visitor keeps the enderman's
	 * goals but the pair that take and leave blocks, and adds its own; a baby has its own in place of all of
	 * them, and its size. Pandorical keeps a model only while the entity is loaded, so it is set here.
	 */
	static void dress(Enderman enderman) {
		Keeper keeper = enderman.getAttached(KEEPER);
		if (keeper == null || keeper.dressed()) return;
		keeper.bind(enderman);
		MobAccess goals = (MobAccess) enderman;
		if (keeper.isBaby()) {
			goals.endermenNests$goals().removeAllGoals(goal -> true);
			goals.endermenNests$targets().removeAllGoals(goal -> true);
			enderman.setTarget(null);
			babySize(enderman, true);
			PandoricalApi.entityModels().set(enderman, MODEL);
		} else {
			goals.endermenNests$goals().removeAllGoals(goal -> goal.getClass().getName().endsWith("$EndermanLeaveBlockGoal")
				|| goal.getClass().getName().endsWith("$EndermanTakeBlockGoal"));
		}
		List<Goal> added = keeper.goals();
		int[] priorities = keeper.priorities();
		for (int i = 0; i < added.size(); i++) goals.endermenNests$goals().addGoal(priorities[i], added.get(i));
		if (keeper.home() != null && !keeper.isVisiting()) {
			enderman.setHomeTo(keeper.home(), keeper.homeRange());
			enderman.setPersistenceRequired();
		}
		keeper.markDressed(true);
	}

	/**
	 * Grown: the baby's goals, size and model go and the enderman's own come back, with a resident's
	 * on top if it has a nest. One with no nest is a plain enderman from here on.
	 */
	public static void growUp(Enderman enderman) {
		Keeper keeper = enderman.getAttached(KEEPER);
		if (keeper == null || !keeper.isBaby() || !(enderman.level() instanceof ServerLevel level)) return;
		float health = enderman.getHealth() / enderman.getMaxHealth();
		MobAccess goals = (MobAccess) enderman;
		goals.endermenNests$goals().removeAllGoals(goal -> true);
		goals.endermenNests$targets().removeAllGoals(goal -> true);
		goals.endermenNests$registerGoals();
		babySize(enderman, false);
		enderman.setHealth(health * enderman.getMaxHealth());
		PandoricalApi.entityModels().clear(enderman);
		if (keeper.home() != null) {
			keeper.grownUp();
			keeper.markDressed(false);
			dress(enderman);
		} else {
			enderman.removeAttached(KEEPER);
			enderman.clearHome();
		}
		level.sendParticles(ParticleTypes.PORTAL, enderman.getX(), enderman.getY() + 1.5, enderman.getZ(), 40, 0.4, 1.0, 0.4, 0.3);
		enderman.playSound(SoundEvents.ENDERMAN_AMBIENT, 1.0F, 0.8F);
	}

	/** Half the size and a third of the health, a fifth quicker; or none of it. Safe to repeat. */
	private static void babySize(Enderman enderman, boolean baby) {
		modify(enderman.getAttribute(Attributes.SCALE), SIZE, baby ? SCALE - 1F : 0);
		modify(enderman.getAttribute(Attributes.MAX_HEALTH), HEALTH, baby ? -0.7 : 0);
		modify(enderman.getAttribute(Attributes.MOVEMENT_SPEED), SPEED, baby ? 0.2 : 0);
		modify(enderman.getAttribute(Attributes.ATTACK_DAMAGE), MEEK, baby ? -1.0 : 0);
		if (enderman.getHealth() > enderman.getMaxHealth()) enderman.setHealth(enderman.getMaxHealth());
		enderman.refreshDimensions();
	}

	private static void modify(@Nullable AttributeInstance attribute, Identifier id, double amount) {
		if (attribute == null) return;
		if (amount == 0) attribute.removeModifier(id);
		else attribute.addOrReplacePermanentModifier(new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
	}

	/** A baby's death: its nest turns on whoever killed it, pumpkin or no, and it bursts. */
	private static void burst(ServerLevel level, Enderman baby, @Nullable Entity killer) {
		Keeper keeper = baby.getAttached(KEEPER);
		if (killer instanceof Player player && player.canBeSeenAsEnemy() && keeper != null && keeper.home() != null) {
			Adoptions.of(level).ended(keeper.home(), player.getUUID());
			for (Enderman adult : Household.at(level, keeper.home()).adults()) {
				Keeper grown = adult.getAttached(KEEPER);
				if (grown != null && grown.dressed()) grown.angerAt(player);
			}
		}
		Rift.open(level, baby, Rift.RADIUS, killer);
	}

	// Spawning, for worldgen and breeding.

	/**
	 * A resident, finished before it is handed to the world: during worldgen the chunk takes its copy
	 * of an entity the moment it is added, so anything set afterwards is set on nothing. Its goals
	 * are put on when it loads.
	 */
	public static @Nullable Enderman spawnResident(ServerLevelAccessor level, BlockPos pos, NestLayout nest,
			@Nullable BlockState carrying, RandomSource random) {
		Enderman enderman = make(level, pos, random);
		if (enderman == null) return null;
		enderman.setAttached(KEEPER, Keeper.of(nest, false));
		enderman.setCarriedBlock(carrying);
		level.addFreshEntityWithPassengers(enderman);
		return enderman;
	}

	/** A baby of a nest, sized before it is added, so worldgen saves it small. */
	public static @Nullable Enderman spawnBaby(ServerLevelAccessor level, BlockPos pos, NestLayout nest, RandomSource random) {
		Enderman enderman = make(level, pos, random);
		if (enderman == null) return null;
		enderman.setAttached(KEEPER, Keeper.of(nest, true));
		babySize(enderman, true);
		enderman.setHealth(enderman.getMaxHealth());
		level.addFreshEntityWithPassengers(enderman);
		return enderman;
	}

	private static @Nullable Enderman make(ServerLevelAccessor level, BlockPos pos, RandomSource random) {
		Enderman enderman = EntityTypes.ENDERMAN.create(level.getLevel(), EntitySpawnReason.STRUCTURE);
		if (enderman == null) return null;
		enderman.snapTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
		enderman.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), EntitySpawnReason.STRUCTURE, null);
		enderman.setPersistenceRequired();
		return enderman;
	}
}
