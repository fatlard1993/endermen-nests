package justfatlard.endermen_nests.resident;

import java.util.List;
import justfatlard.endermen_nests.nest.NestLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.phys.AABB;

/** Everybody living at one nest, grown and young: those whose home is its middle, and no visitor. */
public record Household(List<Enderman> adults, List<Enderman> young) {

	/**
	 * Out to where a member can be and still be one: as far as one of the widest colony strays before
	 * it is fetched home, and one teleport past that (a trip, or an enderman's own in daylight). Any
	 * less and the nest breeds a replacement for one that is only away.
	 */
	private static final int REACH = Math.max(Keeper.TELEPORT_HOME, NestLayout.FARTHEST + Keeper.PAST_REACH) * 2 + 16;

	public static Household at(ServerLevel level, BlockPos home) {
		AABB around = new AABB(home).inflate(REACH);
		List<Enderman> all = level.getEntitiesOfClass(Enderman.class, around, e -> {
			Keeper keeper = Nesting.keeper(e);
			return e.isAlive() && keeper != null && !keeper.isVisiting() && home.equals(keeper.home());
		});
		return new Household(all.stream().filter(e -> !Nesting.isBaby(e)).toList(), all.stream().filter(Nesting::isBaby).toList());
	}

	public static Household of(ServerLevel level, NestLayout nest) {
		return at(level, nest.origin);
	}

	public int size() {
		return adults.size() + young.size();
	}

	/** How far from {@link NestLayout#ADULTS} grown a household may be let drift while it refills. */
	public static final float SLACK = 0.15F;

	/**
	 * Whether a household of {@code adults} and {@code young}, meant to be {@code wantAdults} and
	 * {@code wantYoung}, has another young one: while short of its number and of young, and with no
	 * more young than its grown ones would have at the nest's split, give or take one.
	 */
	public static boolean breeds(int adults, int young, int wantAdults, int wantYoung) {
		float perAdult = (1 - NestLayout.ADULTS) / NestLayout.ADULTS;
		return adults + young < wantAdults + wantYoung && young < wantYoung && young <= Math.round(adults * perAdult);
	}

	/** Whether one of its young grows up: while short of grown ones, and only so far past the split. */
	public static boolean grows(int adults, int young, int wantAdults) {
		return young > 0 && adults < wantAdults && (adults + 1F) / (adults + young) <= NestLayout.ADULTS + SLACK;
	}

	public boolean breeds(NestLayout nest) {
		return breeds(adults.size(), young.size(), nest.residents.size(), nest.young.size());
	}

	public boolean grows(NestLayout nest) {
		return grows(adults.size(), young.size(), nest.residents.size());
	}
}
