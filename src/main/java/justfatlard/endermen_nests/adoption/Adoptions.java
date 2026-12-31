package justfatlard.endermen_nests.adoption;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.Land;
import justfatlard.endermen_nests.nest.NestLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/**
 * Whom each nest of a dimension trusts, and the respawn anchor it has placed. Kept with the world
 * and not on the endermen: any enderman near deals for the nest, and a player respawning at an
 * anchor may be the first to load its chunk, before any enderman of it is there to ask.
 *
 * <p>A nest is known by its {@link NestLayout#origin}, which is its residents' home.
 */
public final class Adoptions extends SavedData {

	/** How far past the farthest room of a nest still counts as living nearby. */
	public static final int NEARBY = 48;
	static final int DAY = 24000;
	public static final int COVETED_A_DAY = Trust.COVETED_A_DAY;

	/** The anchor a nest placed: where, the very one it was given, and who gave it. */
	public record Anchor(BlockPos pos, ItemStack given, UUID giver) {
		static final Codec<Anchor> CODEC = RecordCodecBuilder.create(i -> i.group(
			BlockPos.CODEC.fieldOf("pos").forGetter(Anchor::pos),
			ItemStack.CODEC.fieldOf("given").forGetter(Anchor::given),
			UUIDUtil.STRING_CODEC.fieldOf("giver").forGetter(Anchor::giver)
		).apply(i, Anchor::new));
	}

	private static final class Nest {
		static final Codec<Nest> CODEC = RecordCodecBuilder.create(i -> i.group(
			BlockPos.CODEC.fieldOf("home").forGetter(n -> n.home),
			Codec.INT.fieldOf("reach").forGetter(n -> n.reach),
			Codec.unboundedMap(UUIDUtil.STRING_CODEC, Trust.CODEC).fieldOf("trust").forGetter(n -> n.trust),
			Anchor.CODEC.optionalFieldOf("anchor").forGetter(n -> Optional.ofNullable(n.anchor))
		).apply(i, Nest::new));

		final BlockPos home;
		final int reach;
		final Map<UUID, Trust> trust;
		@Nullable Anchor anchor;

		Nest(BlockPos home, int reach, Map<UUID, Trust> trust, Optional<Anchor> anchor) {
			this.home = home;
			this.reach = reach;
			this.trust = new HashMap<>(trust);
			this.anchor = anchor.orElse(null);
		}

		Tier tier(UUID player) {
			Trust known = trust.get(player);
			return known == null ? Tier.STRANGER : known.tier();
		}

		boolean hasFamily() {
			return trust.values().stream().anyMatch(t -> t.tier() == Tier.FAMILY);
		}
	}

	public static final Codec<Adoptions> CODEC = Nest.CODEC.listOf().xmap(Adoptions::new, a -> List.copyOf(a.nests.values()));
	private static final SavedDataType<Adoptions> TYPE = new SavedDataType<>(
		EndermenNests.id("adoptions"), Adoptions::new, CODEC, DataFixTypes.LEVEL);

	private final Map<BlockPos, Nest> nests = new HashMap<>();

	private Adoptions() {}

	private Adoptions(List<Nest> saved) {
		for (Nest nest : saved) nests.put(nest.home, nest);
	}

	public static Adoptions of(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	public static long day(ServerLevel level) {
		return level.getGameTime() / DAY;
	}

	private Nest at(NestLayout nest) {
		return nests.computeIfAbsent(nest.origin, home -> new Nest(home, nest.reach(), Map.of(), Optional.empty()));
	}

	// Trust.

	public Tier tier(BlockPos home, UUID player) {
		Nest nest = nests.get(home);
		return nest == null ? Tier.STRANGER : nest.tier(player);
	}

	/** Whatever they were to it, they are this now; a stranger is nobody it has met. */
	void set(NestLayout nest, UUID player, Tier tier) {
		if (tier == Tier.STRANGER) ended(nest.origin, player);
		else at(nest).trust.put(player, Trust.at(tier));
		setDirty();
	}

	/**
	 * A block of theirs the nest kept or paid for.
	 *
	 * @return whether it is worth the coveted price: a coveted one, and among the player's first
	 *     {@link #COVETED_A_DAY} there that day
	 */
	public boolean dealt(NestLayout nest, UUID player, boolean coveted, long day) {
		setDirty();
		return at(nest).trust.computeIfAbsent(player, p -> new Trust()).dealt(coveted, day);
	}

	/** Time spent near the nest, by somebody it has dealt with. */
	public void near(BlockPos home, UUID player, int ticks, long day) {
		Nest nest = nests.get(home);
		Trust trust = nest == null ? null : nest.trust.get(player);
		if (trust == null) return;
		trust.near(ticks, day);
		setDirty();
	}

	/** Every player here has spent {@code ticks} more near whichever nests know them. */
	void passTime(ServerLevel level, int ticks) {
		for (ServerPlayer player : level.players()) {
			if (!player.isAlive() || player.isSpectator()) continue;
			for (Nest nest : nests.values()) {
				if (nest.home.closerToCenterThan(player.position(), nest.reach + NEARBY)) {
					near(nest.home, player.getUUID(), ticks, day(level));
				}
			}
		}
	}

	/** Seen robbing the hoard. */
	public void robbed(BlockPos home, UUID player, long now) {
		Nest nest = nests.get(home);
		Trust trust = nest == null ? null : nest.trust.get(player);
		if (trust == null) return;
		trust.robbed(now);
		setDirty();
	}

	/** Killed one of its grown endermen, in a fight the player started. */
	public void killed(BlockPos home, UUID player) {
		Nest nest = nests.get(home);
		Trust trust = nest == null ? null : nest.trust.get(player);
		if (trust == null) return;
		trust.killed();
		setDirty();
	}

	/** Killed one of its young: whatever was between them is over. */
	public void ended(BlockPos home, UUID player) {
		Nest nest = nests.get(home);
		if (nest != null && nest.trust.remove(player) != null) setDirty();
	}

	// The anchor.

	/** The nest's anchor, if it has one still standing. */
	public @Nullable Anchor anchor(ServerLevel level, BlockPos home) {
		Nest nest = nests.get(home);
		if (nest == null || nest.anchor == null) return null;
		if (Land.here(level, nest.anchor.pos()) && !level.getBlockState(nest.anchor.pos()).is(Blocks.RESPAWN_ANCHOR)) {
			nest.anchor = null;
			setDirty();
		}
		return nest.anchor;
	}

	/** The nest's anchor when nobody is left in its family to keep it for. */
	public @Nullable Anchor unwanted(ServerLevel level, BlockPos home) {
		Anchor anchor = anchor(level, home);
		return anchor == null || nests.get(home).hasFamily() ? null : anchor;
	}

	public void placed(NestLayout nest, Anchor anchor) {
		at(nest).anchor = anchor;
		setDirty();
	}

	/** Whatever nest's anchor stood here, the one here now is not it. */
	public void forget(BlockPos pos) {
		Nest nest = placedBy(pos);
		if (nest == null) return;
		nest.anchor = null;
		setDirty();
	}

	private @Nullable Nest placedBy(BlockPos pos) {
		for (Nest nest : nests.values()) {
			if (nest.anchor != null && nest.anchor.pos().equals(pos)) return nest;
		}
		return null;
	}

	public boolean isNestAnchor(BlockPos pos) {
		return placedBy(pos) != null;
	}

	/** Whether the anchor here is a nest's, and this player is not one of its family. */
	public boolean denies(BlockPos pos, UUID player) {
		Nest nest = placedBy(pos);
		return nest != null && nest.tier(player) != Tier.FAMILY;
	}

	/** Whether taking the anchor here is stealing it: it is a nest's, given by somebody else. */
	public boolean isAnothersAnchor(BlockPos pos, UUID player) {
		Nest nest = placedBy(pos);
		return nest != null && !nest.anchor.giver().equals(player);
	}
}
