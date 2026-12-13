package justfatlard.endermen_nests.nest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jspecify.annotations.Nullable;

/**
 * Where everything in one nest goes, worked out from its kind, its floor's centre and a seed alone.
 *
 * <p>A nest is laid down a chunk at a time, and every chunk it reaches has to build its own share of
 * the same nest. So nothing here is drawn from the chunk's random: every choice is a hash of the
 * seed and the block's position ({@link #roll}), and any chunk asking about a block gets the same
 * answer.
 *
 * <p>Each chamber is a dome: an ellipsoid cut off at its floor, a shell a block thick round a room,
 * two blocks taller than it is wide from its middle, so an enderman can stand over most of its floor
 * even where the way in, the tunnels and a stash take the middle of it.
 * The main chamber opens to the outside through a doorway on {@link #entrance}. A den is that one
 * chamber, from a small tall one to a hall. A warren is a colony: rooms dug off the main hall and
 * off each other, each down a walled, roofed tunnel from the one it was dug from, out to
 * {@link #MAX_REACH}. Its plan is laid out whole and in the order it was dug, so a warren too big for
 * its island is the same warren with its last rooms left undug ({@link #rooms}).
 */
public final class NestLayout {

	/** How far under the floor a foundation of end stone reaches down to meet the island. */
	public static final int FOUNDATION = 8;
	/** Room over the tallest dome for the flowers on its top and for it to grow. */
	static final int HEADROOM = 4;
	/** How far from the middle any part of a warren reaches, so a nest stays in a structure's reach. */
	public static final int MAX_REACH = 44;

	public enum Cell { OUTSIDE, FLOOR, SHELL, ROOM, PASSAGE }

	public record Chamber(BlockPos center, int radius, int height) {}

	/** A stash barrel, where it stands, which way it opens, and the hoard it holds. */
	public record Stash(BlockPos pos, Direction facing, ResourceKey<LootTable> loot) {}

	private record Tunnel(int ax, int az, int bx, int bz) {}

	/** A chamber of the plan, the one it was dug from (-1 for the main hall), and which way. */
	private record Dug(Chamber chamber, int from, @Nullable Direction way) {}

	public final NestKind kind;
	public final BlockPos origin;
	public final long seed;
	/** How many of its planned chambers were dug: the main hall and as many of the rest as fit. */
	public final int rooms;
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

	/** The whole plan. */
	public NestLayout(NestKind kind, BlockPos origin, long seed) {
		this(kind, origin, seed, Integer.MAX_VALUE);
	}

	/** The plan dug as far as its first {@code rooms} chambers. */
	public NestLayout(NestKind kind, BlockPos origin, long seed, int rooms) {
		this.kind = kind;
		this.origin = origin.immutable();
		this.seed = seed;
		this.entrance = Direction.Plane.HORIZONTAL.getRandomDirection(net.minecraft.util.RandomSource.create(seed));
		Direction back = entrance.getOpposite();

		List<Dug> plan = plan();
		this.rooms = Math.max(1, Math.min(rooms, plan.size()));
		Chamber main = plan.getFirst().chamber();
		chambers.add(main);
		// A warren's tunnels may leave through the back wall, so its stash keeps to a back corner.
		BlockPos stash = kind == NestKind.DEN
			? this.origin.relative(back, main.radius() - 2)
			: this.origin.relative(back, 2).relative(entrance.getClockWise(), 2);
		stashes.add(new Stash(stash.above(), entrance, kind == NestKind.DEN ? NestKind.DEN_HOARD : NestKind.WARREN_HOARD));
		residents.add(this.origin.relative(entrance.getClockWise()).above());
		residents.add(this.origin.relative(entrance.getCounterClockWise()).above());
		if (roll(1) < 0.5) residents.add(this.origin.relative(entrance).above());
		if (main.radius() >= 6) residents.add(this.origin.relative(entrance.getClockWise(), 2).relative(back).above());
		List<BlockPos> nursery = new ArrayList<>(List.of(this.origin.above(), this.origin.relative(back).above(),
			this.origin.relative(back).relative(entrance.getCounterClockWise()).above()));
		for (int i = 1; i < this.rooms; i++) {
			Dug dug = plan.get(i);
			Chamber room = dug.chamber();
			Chamber from = plan.get(dug.from()).chamber();
			chambers.add(room);
			tunnels.add(new Tunnel(from.center().getX(), from.center().getZ(), room.center().getX(), room.center().getZ()));
			// Off both of the room's middle lines, where no tunnel in or out runs.
			if (roll(500 + i) < 0.5) {
				stashes.add(new Stash(room.center().relative(dug.way(), 2).relative(dug.way().getClockWise(), 2).above(),
					dug.way().getOpposite(), NestKind.DEN_HOARD));
			}
			residents.add(room.center().relative(dug.way().getClockWise()).above());
			nursery.add(room.center().above());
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

	/**
	 * Every chamber this nest could have, in the order they are dug. A den is one, radius 4 to 7. A
	 * warren is a hall of radius 6 to 8 and 2 to 14 rooms of radius 4 or 5 beyond it, most warrens at
	 * the small end: each room dug a block to three past the shell of one already there, along one of
	 * its sides, never back the way it came, never across the way in, and clear of every other room
	 * and tunnel.
	 */
	private List<Dug> plan() {
		List<Dug> plan = new ArrayList<>();
		int hall = kind == NestKind.DEN ? 4 + (int) (roll(5) * 4) : 6 + (int) (roll(5) * 3);
		plan.add(new Dug(new Chamber(origin, hall, hall + 2), -1, null));
		if (kind == NestKind.DEN) return plan;
		double size = roll(6);
		int wanted = 2 + (int) (13 * size * size);
		for (int attempt = 0; plan.size() <= wanted && attempt < wanted * 10; attempt++) {
			int from = (int) (roll(100 + attempt) * plan.size());
			Direction way = Direction.from2DDataValue((int) (roll(200 + attempt) * 4));
			Dug parent = plan.get(from);
			if (from == 0 && way == entrance) continue;
			if (parent.way() != null && way == parent.way().getOpposite()) continue;
			int radius = 4 + (int) (roll(300 + attempt) * 2);
			int gap = 1 + (int) (roll(400 + attempt) * 3);
			BlockPos center = parent.chamber().center().relative(way, parent.chamber().radius() + radius + gap + 1);
			Chamber room = new Chamber(center, radius, radius + 2);
			if (fits(plan, from, room)) plan.add(new Dug(room, from, way));
		}
		return plan;
	}

	/** Whether a room dug off {@code from} keeps clear of the rest of the plan and of the way in. */
	private boolean fits(List<Dug> plan, int from, Chamber room) {
		if (flat(room.center(), origin) + room.radius() > MAX_REACH) return false;
		int hall = plan.getFirst().chamber().radius();
		for (int i = 0; i < plan.size(); i++) {
			Chamber other = plan.get(i).chamber();
			if (i != from && flat(room.center(), other.center()) < other.radius() + room.radius() + 3) return false;
		}
		BlockPos a = plan.get(from).chamber().center();
		int length = a.distManhattan(room.center());
		for (int t = 0; t <= length; t++) {
			double x = a.getX() + (room.center().getX() - a.getX()) * (double) t / length;
			double z = a.getZ() + (room.center().getZ() - a.getZ()) * (double) t / length;
			for (int i = 0; i < plan.size(); i++) {
				if (i == from) continue;
				Chamber other = plan.get(i).chamber();
				if (Math.hypot(x - other.center().getX(), z - other.center().getZ()) < other.radius() + 3.5) return false;
			}
			if (inFrontOfDoor(x, z, hall, 3)) return false;
		}
		for (int along = -room.radius() - GROWTH - 1; along <= room.radius() + GROWTH + 1; along++) {
			for (int across = -room.radius() - GROWTH - 1; across <= room.radius() + GROWTH + 1; across++) {
				if (along * along + across * across > sq(room.radius() + 0.5 + GROWTH)) continue;
				if (inFrontOfDoor(room.center().getX() + along, room.center().getZ() + across, hall, 3)) return false;
			}
		}
		return true;
	}

	/** Whether a spot is on the way up to the door, out to six blocks past the hall's wall. */
	private boolean inFrontOfDoor(double x, double z, int hall, int halfWidth) {
		double dx = x - origin.getX();
		double dz = z - origin.getZ();
		double along = dx * entrance.getStepX() + dz * entrance.getStepZ();
		double across = Math.abs(dx * entrance.getStepZ() - dz * entrance.getStepX());
		return along >= hall - 1 && along <= hall + 6 && across <= halfWidth;
	}

	private static double flat(BlockPos a, BlockPos b) {
		return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
	}

	/** The main hall's radius, which the doorway is cut through. */
	public int hall() {
		return chambers.getFirst().radius();
	}

	/** How far from the middle the farthest of its chambers reaches. */
	public int reach() {
		double reach = 0;
		for (Chamber c : chambers) reach = Math.max(reach, flat(c.center(), origin) + c.radius());
		return (int) Math.ceil(reach);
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
		int tube = tube(x, z);
		if (floor || (dy == 0 && tube <= 2)) return Cell.FLOOR;
		if (shell || (dy <= 4 && tube <= 2)) return Cell.SHELL;
		return Cell.OUTSIDE;
	}

	/** The doorway through the main chamber's wall and the tunnels to the side chambers. */
	private boolean passage(int x, int z, int dy) {
		int dx = x - origin.getX();
		int dz = z - origin.getZ();
		int along = dx * entrance.getStepX() + dz * entrance.getStepZ();
		int across = Math.abs(dx * entrance.getStepZ() - dz * entrance.getStepX());
		if (along >= hall() - 2 && along <= hall() + 1 && across <= (dy == 3 ? 0 : 1)) return true;
		return tube(x, z) <= (dy == 3 ? 0 : 1);
	}

	/** How far a column is off the middle line of the nearest tunnel; {@code Integer.MAX_VALUE} beside none. */
	private int tube(int x, int z) {
		int nearest = Integer.MAX_VALUE;
		for (Tunnel t : tunnels) {
			int lx = t.bx - t.ax;
			int lz = t.bz - t.az;
			int px = x - t.ax;
			int pz = z - t.az;
			int length = Math.abs(lx) + Math.abs(lz);
			int at = (px * lx + pz * lz) / Math.max(1, length);
			if (at < 0 || at > length) continue;
			nearest = Math.min(nearest, Math.abs(px * Integer.signum(lz) - pz * Integer.signum(lx)));
		}
		return nearest;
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
		if (along >= hall() - 2 && across <= 2) return false;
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
		return tube(x, z) <= 2;
	}

	/** Whether this column stands under chamber {@code index} or the tunnel dug to it. */
	public boolean footprint(int index, int x, int z) {
		Chamber c = chambers.get(index);
		double dx = x - c.center.getX();
		double dz = z - c.center.getZ();
		if (dx * dx + dz * dz <= sq(c.radius + 0.5)) return true;
		if (index == 0) return false;
		Tunnel t = tunnels.get(index - 1);
		int lx = t.bx - t.ax;
		int lz = t.bz - t.az;
		int px = x - t.ax;
		int pz = z - t.az;
		int length = Math.abs(lx) + Math.abs(lz);
		int at = (px * lx + pz * lz) / Math.max(1, length);
		return at >= 0 && at <= length && Math.abs(px * Integer.signum(lz) - pz * Integer.signum(lx)) <= 2;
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
