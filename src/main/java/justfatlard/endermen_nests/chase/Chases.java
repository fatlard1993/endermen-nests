package justfatlard.endermen_nests.chase;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.mixin.MobAccess;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.api.PandoricalApi;
import justfatlard.pandorical.api.SettingsApi;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.waypoints.Waypoint;
import org.jspecify.annotations.Nullable;

/** Endermen of the Overworld coming for an eye of ender thrown on the ground, and what a {@link Chase} puts on one. */
public final class Chases {

	private Chases() {}

	public static final AttachmentType<Chase> CHASE = AttachmentRegistry.createPersistent(EndermenNests.id("chase"), Chase.CODEC);

	/** How far off one notices an eye, as a nest's do a block. */
	public static final int REACH = 10;
	private static final int LOOK = 10;
	/** As far as a player with one leading them already can be from it. */
	private static final int LED = 64;
	/** How far off the leader shows on the locator bar. */
	private static final double ON_THE_BAR = 160;
	private static final Identifier BAR = EndermenNests.id("chase");
	private static final int BAR_COLOR = 0xCC00FA;

	private static SettingsApi.Setting<Boolean> allowed;

	public static void register() {
		allowed = PandoricalApi.settings().serverGroup(EndermenNests.MOD_ID, "Endermen Nests")
			.toggle("chase", "Endermen lead to strongholds", true)
			.describe("Throw an eye of ender on the ground near an enderman in the Overworld and it leads the way. Off, they leave it lying");
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof Enderman enderman && of(enderman) != null) dress(enderman);
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			Chase chase = of(entity);
			if (chase != null && entity.level() instanceof ServerLevel level) chase.died(level, (Enderman) entity);
		});
	}

	public static @Nullable Chase of(@Nullable Entity entity) {
		return entity instanceof Enderman enderman ? enderman.getAttached(CHASE) : null;
	}

	/** On its way with somebody's eye: not driven off by daylight, nor let despawn. */
	public static boolean isBusy(Enderman enderman) {
		Chase chase = of(enderman);
		return chase != null && !chase.isKept();
	}

	/** Every server tick of an enderman, from {@code Enderman.customServerAiStep}. */
	public static void tick(Enderman enderman, ServerLevel level) {
		Chase chase = of(enderman);
		if (chase != null) {
			if (chase.tick(level, enderman)) end(enderman);
		} else if ((enderman.tickCount + enderman.getId()) % LOOK == 0) {
			look(enderman, level);
		}
	}

	/** One with nothing else to do goes over to an eye thrown near it, and takes it. */
	private static void look(Enderman enderman, ServerLevel level) {
		if (level.dimension() != Level.OVERWORLD || enderman.isNoAi() || enderman.isPassenger() || enderman.getTarget() != null) return;
		if (Nesting.keeper(enderman) != null || enderman.isInWaterOrRain()) return;
		List<ItemEntity> eyes = level.getEntitiesOfClass(ItemEntity.class, enderman.getBoundingBox().inflate(REACH), item -> wants(enderman, item, level));
		if (eyes.isEmpty() || !allowed.get(level.getServer())) return;
		eyes.sort(Comparator.comparingDouble(enderman::distanceToSqr));
		for (ItemEntity eye : eyes) {
			if (enderman.distanceToSqr(eye) < 2.5 * 2.5) {
				take(enderman, eye);
				return;
			}
			Path path = enderman.getNavigation().createPath(eye, 1);
			if (path != null && path.canReach() && enderman.getNavigation().moveTo(path, 1.0)) return;
			// Cannot walk to it: blinks over, unless there is nowhere to stand there either.
			for (int i = 0; i < 4; i++) {
				if (enderman.teleport(eye.getX() + enderman.getRandom().nextInt(3) - 1, eye.getY() + 1, eye.getZ() + enderman.getRandom().nextInt(3) - 1)) return;
			}
		}
	}

	private static boolean wants(Enderman enderman, ItemEntity item, ServerLevel level) {
		return item.isAlive() && item.getItem().is(Items.ENDER_EYE) && item.getOwner() instanceof Player player && !player.isSpectator()
			&& !enderman.isAngryAt(player, level) && !isLed(level, player);
	}

	/** One at a time to a player: the rest of a stack is theirs to pick back up, not every enderman's about. */
	private static boolean isLed(ServerLevel level, Player player) {
		return !level.getEntitiesOfClass(Enderman.class, player.getBoundingBox().inflate(LED),
			enderman -> of(enderman) != null && of(enderman).leads(player)).isEmpty();
	}

	private static void take(Enderman enderman, ItemEntity item) {
		Player from = (Player) item.getOwner();
		ItemStack one = item.getItem().split(1);
		if (item.getItem().isEmpty()) item.discard();
		enderman.setAttached(CHASE, Chase.begun(one, from.getUUID()));
		dress(enderman);
		enderman.playSound(SoundEvents.ENDERMAN_AMBIENT, 0.7F, 1.5F);
	}

	/** Its goal and its place on the locator bar, put on each time it loads. */
	private static void dress(Enderman enderman) {
		Chase chase = of(enderman);
		if (chase.isKept()) return;
		undress(enderman);
		((MobAccess) enderman).endermenNests$goals().addGoal(1, new Chase.StandAndPoint(enderman, chase));
		if (!chase.isLeading()) return;
		enderman.waypointIcon().color = Optional.of(BAR_COLOR);
		AttributeInstance range = enderman.getAttribute(Attributes.WAYPOINT_TRANSMIT_RANGE);
		if (range != null) range.addOrUpdateTransientModifier(new AttributeModifier(BAR, ON_THE_BAR, AttributeModifier.Operation.ADD_VALUE));
	}

	private static void undress(Enderman enderman) {
		((MobAccess) enderman).endermenNests$goals().removeAllGoals(goal -> goal instanceof Chase.StandAndPoint);
		quiet(enderman);
	}

	/** Off the locator bar: nobody is to follow it from here. */
	static void quiet(Enderman enderman) {
		AttributeInstance range = enderman.getAttribute(Attributes.WAYPOINT_TRANSMIT_RANGE);
		if (range != null) range.removeModifier(BAR);
		enderman.waypointIcon().copyFrom(new Waypoint.Icon());
	}

	private static void end(Enderman enderman) {
		undress(enderman);
		enderman.removeAttached(CHASE);
	}
}
