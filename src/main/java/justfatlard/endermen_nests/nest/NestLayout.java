package justfatlard.endermen_nests.nest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Where everything in one nest goes, worked out from its kind, its floor's centre and a seed alone.
 *
 * <p>A nest is laid down a chunk at a time, and every chunk it reaches has to build its own share of
 * the same nest. So nothing here is drawn from the chunk's random: every choice is a hash of the
 * seed and the block's position ({@link #roll}), and any chunk asking about a block gets the same
 * answer.
 *
 * <p>Each chamber is a dome: an ellipsoid cut off at its floor, a shell a block thick round a room.
 * The main chamber opens to the outside through a doorway on {@link #entrance}; a warren's side
 * chambers sit close enough that their shells overlap the main one's, and a tunnel runs between
 * each and the main room.
 */
public final class NestLayout {

	/** How far under the floor a foundation of end stone reaches down to meet the island. */
	public static final int FOUNDATION = 8;
	/** Room over the tallest dome for the flowers on its top and for it to grow. */
	static final int HEADROOM = 4;

	public enum Cell { OUTSIDE, FLOOR, SHELL, ROOM, PASSAGE }

	public record Chamber(BlockPos center, int radius, int height) {}

	/** A stash barrel, where it stands, which way it opens, and the hoard it holds. */
	public record Stash(BlockPos pos, Direction facing, ResourceKey<LootTable> loot) {}

	private record Tunnel(int ax, int az, int bx, int bz) {}

	public final NestKind kind;
	public final BlockPos origin;
	public final long seed;
	public final Direction entrance;
	public final List<Chamber> chambers = new ArrayList<>();
	public final List<Stash> stashes = new ArrayList<>();
	public final List<BlockPos> residents = new ArrayList<>();
	/** Where the young are, as many as make the household {@link #ADULTS} grown: never anywhere but a nest. */
	public final List<BlockPos> young = new ArrayList<>();

	/** The share of a household that is grown, the rest young; a nest breeds and grows back to it. */
	public static final float ADULTS = 0.6F;
	private final List<Tunnel> tunnels = new ArrayList<>();
	private final BoundingBox box;

	/** How many live here, grown and young, when the nest is as it should be. */
	public int population() {
		return residents.size() + young.size();
	}

	public NestLayout(NestKind kind, BlockPos origin, long seed) {
		this.kind = kind;
		this.origin = origin.immutable();
		this.seed = seed;
		this.entrance = Direction.Plane.HORIZONTAL.getRandomDirection(net.minecraft.util.RandomSource.create(seed));
		Direction back = entrance.getOpposite();

		Chamber main = new Chamber(this.origin, kind.radius, kind.height);
		chambers.add(main);
		// A warren's tunnel may leave through the back wall, so its stash keeps to a back corner.
		BlockPos stash = kind == NestKind.DEN
			? this.origin.relative(back, kind.radius - 2)
			: this.origin.relative(back, 2).relative(entrance.getClockWise(), 2);
		stashes.add(new Stash(stash.above(), entrance, NestKind.DEN_HOARD));
		residents.add(this.origin.relative(entrance.getClockWise()).above());
		residents.add(this.origin.relative(entrance.getCounterClockWise()).above());
		List<BlockPos> nursery = new ArrayList<>(List.of(this.origin.above(), this.origin.relative(back).above()));
		if (kind == NestKind.DEN) {
			if (roll(1) < 0.5) residents.add(this.origin.relative(entrance).above());
		} else {
			List<Direction> sides = new ArrayList<>(List.of(entrance.getClockWise(), entrance.getCounterClockWise(), back));
			if (roll(2) < 0.5) sides.remove((int) (roll(3) * 3));
			// One side chamber, the first, keeps the treasure.
			int treasure = (int) (roll(4) * sides.size());
			for (int i = 0; i < sides.size(); i++) {
				Direction side = sides.get(i);
				int radius = 4;
				BlockPos center = this.origin.relative(side, kind.radius + radius - 1);
				chambers.add(new Chamber(center, radius, 4));
				tunnels.add(new Tunnel(this.origin.getX(), this.origin.getZ(), center.getX(), center.getZ()));
				stashes.add(new Stash(center.relative(side, radius - 2).above(), side.getOpposite(),
					i == treasure ? NestKind.WARREN_HOARD : NestKind.DEN_HOARD));
				residents.add(center.relative(side.getClockWise()).above());
				nursery.add(center.above());
			}
		}
		int household = Math.round(residents.size() / ADULTS);
		for (int i = 0; i < household - residents.size() && i < nursery.size(); i++) young.add(nursery.get(i));

		int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE, top = 0;
		for (Chamber c : chambers) {
			minX = Math.min(minX, c.center.getX() - c.radius - 1 - GROWTH);
			maxX = Math.max(maxX, c.center.getX() + c.radius + 1 + GROWTH);
			minZ = Math.min(minZ, c.center.getZ() - c.radius - 1 - GROWTH);
			maxZ = Math.max(maxZ, c.center.getZ() + c.radius + 1 + GROWTH);
			top = Math.max(top, c.height);
		}
		box = new BoundingBox(minX, origin.getY() - FOUNDATION, minZ, maxX, origin.getY() + top + HEADROOM, maxZ);
	}

	public BoundingBox box() {
		return box;
	}

	/** What a block of the nest is. Floor level is the origin's height for every chamber. */
	public Cell cell(int x, int y, int z) {
		int dy = y - origin.getY();
		if (dy < 0) return Cell.OUTSIDE;
		boolean floor = false;
		boolean shell = false;
		boolean room = false;
		for (Chamber c : chambers) {
			double dx = x - c.center.getX();
			double dz = z - c.center.getZ();
			double flat = dx * dx + dz * dz;
			double outer = flat / sq(c.radius + 0.5) + dy * dy / sq(c.height + 0.5);
			if (outer > 1) continue;
			if (dy == 0) {
				floor = true;
				continue;
			}
			double inner = flat / sq(c.radius - 0.5) + dy * dy / sq(c.height - 0.5);
			if (inner <= 1) room = true;
			else shell = true;
		}
		if (dy >= 1 && dy <= 3 && passage(x, z, dy)) return Cell.PASSAGE;
		if (room) return Cell.ROOM;
		if (floor) return Cell.FLOOR;
		if (shell) return Cell.SHELL;
		return Cell.OUTSIDE;
	}

	/** The doorway through the main chamber's wall and the tunnels to the side chambers. */
	private boolean passage(int x, int z, int dy) {
		int dx = x - origin.getX();
		int dz = z - origin.getZ();
		int along = dx * entrance.getStepX() + dz * entrance.getStepZ();
		int across = Math.abs(dx * entrance.getStepZ() - dz * entrance.getStepX());
		if (along >= kind.radius - 2 && along <= kind.radius + 1 && across <= (dy == 3 ? 0 : 1)) return true;
		for (Tunnel t : tunnels) {
			int lx = t.bx - t.ax;
			int lz = t.bz - t.az;
			int px = x - t.ax;
			int pz = z - t.az;
			int length = Math.abs(lx) + Math.abs(lz);
			int at = (px * lx + pz * lz) / Math.max(1, length);
			int off = Math.abs(px * Integer.signum(lz) - pz * Integer.signum(lx));
			if (at >= 0 && at <= length && off <= (dy == 3 ? 0 : 1)) return true;
		}
		return false;
	}

	/**
	 * Where the nest may grow: the band of {@link #GROWTH} blocks just outside its walls, where
	 * residents set down what they bring home. Never in front of the way in, so it is never walled up.
	 */
	public boolean growth(int x, int y, int z) {
		int dy = y - origin.getY();
		if (dy < 1 || cell(x, y, z) != Cell.OUTSIDE) return false;
		int dx = x - origin.getX();
		int dz = z - origin.getZ();
		int along = dx * entrance.getStepX() + dz * entrance.getStepZ();
		int across = Math.abs(dx * entrance.getStepZ() - dz * entrance.getStepX());
		if (along >= kind.radius - 2 && across <= 2) return false;
		for (Chamber c : chambers) {
			double cx = x - c.center.getX();
			double cz = z - c.center.getZ();
			if ((cx * cx + cz * cz) / sq(c.radius + 0.5 + GROWTH) + dy * dy / sq(c.height + 0.5 + GROWTH) <= 1) return true;
		}
		return false;
	}

	/** How many blocks thicker a nest's walls may grow. */
	public static final int GROWTH = 2;

	/** Whether this column stands on the nest's footprint, so it gets a foundation under its floor. */
	public boolean footprint(int x, int z) {
		for (Chamber c : chambers) {
			double dx = x - c.center.getX();
			double dz = z - c.center.getZ();
			if (dx * dx + dz * dz <= sq(c.radius + 0.5)) return true;
		}
		return false;
	}

	/** {@link #roll(int, int, int, int)} for the nest as a whole. */
	private double roll(int salt) {
		return roll(origin.getX(), origin.getY(), origin.getZ(), salt);
	}

	/**
	 * A number in [0, 1) that is always the same for this seed, this block's place in the nest and
	 * this use: where the nest stands does not change it.
	 */
	public double roll(int x, int y, int z, int salt) {
		long h = seed;
		h ^= (x - origin.getX()) * 0x9E3779B97F4A7C15L;
		h ^= (y - origin.getY()) * 0xC2B2AE3D27D4EB4FL;
		h ^= (z - origin.getZ()) * 0x165667B19E3779F9L;
		h ^= salt * 0xD6E8FEB86659FD93L;
		h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
		h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
		h ^= h >>> 31;
		return (h >>> 11) * 0x1.0p-53;
	}

	private static double sq(double v) {
		return v * v;
	}
}
