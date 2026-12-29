package justfatlard.endermen_nests.nest;

import java.util.List;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.resident.Nesting;
import net.minecraft.world.entity.monster.Enderman;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * The guarded hoard: open or break a stash barrel in a nest while one of its residents can see you,
 * and the whole household comes for you, and trusts you less. So it goes for an anchor of the
 * nest's that somebody else gave it.
 *
 * <p>A stash belongs to a nest when a resident's home is within {@link #NEST_REACH} of it, or
 * it stands anywhere in that resident's colony: the nest is wherever its residents live, so a hoard with nobody left alive to guard it is just a
 * barrel. Seeing is the enderman's own rule: a clear line of sight within {@link #SIGHT}, and a
 * carved pumpkin on your head hides you from it, as it hides your eyes.
 */
public final class HoardWatch {

	private HoardWatch() {}

	/** How far a container may be from a resident's home and still be that nest's hoard. */
	public static final int NEST_REACH = 16;
	/** How far a resident sees somebody at its hoard. */
	public static final int SIGHT = 32;

	public static void register() {
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (level instanceof ServerLevel server) touched(server, player, hit.getBlockPos());
			return InteractionResult.PASS;
		});
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
			if (level instanceof ServerLevel server
					&& (isStash(server, pos) || Adoptions.of(server).isAnothersAnchor(pos, player.getUUID()))) {
				caught(server, player, pos);
			}
			return true;
		});
	}

	/** Whether the container at {@code pos} is this resident's nest's: near its middle, or anywhere in its colony. */
	private static boolean belongs(justfatlard.endermen_nests.resident.Keeper keeper, BlockPos pos) {
		if (keeper.home().closerThan(pos, NEST_REACH)) return true;
		NestLayout nest = keeper.nest();
		return nest != null && nest.box().isInside(pos);
	}

	private static void touched(ServerLevel level, Player player, BlockPos pos) {
		if (isStash(level, pos)) caught(level, player, pos);
	}

	/**
	 * Whether this is a barrel the nest was dug with, and not a chest somebody keeps by it: one still
	 * holding its loot unrolled, or one standing where a nest near it has a stash.
	 */
	private static boolean isStash(ServerLevel level, BlockPos pos) {
		if (!(level.getBlockEntity(pos) instanceof Container container)) return false;
		if (container instanceof RandomizableContainer unrolled && unrolled.getLootTable() != null) return true;
		return !level.getEntitiesOfClass(Enderman.class, new AABB(pos).inflate(SIGHT + NestLayout.FARTHEST * 2), e -> {
			NestLayout nest = Nesting.isResident(e) ? Nesting.keeper(e).nest() : null;
			return nest != null && nest.stashes.stream().anyMatch(stash -> stash.pos().equals(pos));
		}).isEmpty();
	}

	/**
	 * Somebody is at a container at {@code pos}. If it is a nest's hoard and one of its residents sees
	 * them, every resident of that nest takes them as its target.
	 *
	 * @return how many residents were set on them
	 */
	public static int caught(ServerLevel level, Player player, BlockPos pos) {
		if (!player.canBeSeenAsEnemy() || !LivingEntity.PLAYER_NOT_WEARING_DISGUISE_ITEM.test(player)) return 0;
		List<Enderman> household = level.getEntitiesOfClass(Enderman.class,
			new AABB(pos).inflate(SIGHT + NestLayout.FARTHEST * 2),
			e -> e.isAlive() && Nesting.isResident(e) && belongs(Nesting.keeper(e), pos));
		boolean seen = household.stream().anyMatch(r -> r.closerThan(player, SIGHT) && r.hasLineOfSight(player));
		if (!seen) return 0;
		household.stream().map(r -> Nesting.keeper(r).home()).distinct()
			.forEach(home -> Adoptions.of(level).robbed(home, player.getUUID(), level.getGameTime()));
		for (Enderman resident : household) Nesting.keeper(resident).angerAt(player);
		return household.size();
	}
}
