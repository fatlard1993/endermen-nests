package justfatlard.endermen_nests.nest;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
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
 *
 * <p>A chamber's {@link Chamber#center} is the middle of its own floor. Some rooms are dug lower than
 * the one they lead off, down a ramp that drops no more than a block a block, so an enderman walks
 * it: into the island, and where the island's thickness under the hall is known ({@link #depth}), on
 * down through it and out of its underside, where the last rooms hang below the island on a
 * tapering plug of earth. Islands are mostly too thick for that, so a warren may sink a well
 * ({@link Well}): a shaft from a room at the hall's level straight down through the island, a ramp
 * winding down its wall, to a room hanging under the island's underside.
 */
public final class NestLayout {

	/** How far under the floor a foundation of end stone reaches down to meet the island. */
	public static final int FOUNDATION = 8;
	/** Room over the tallest dome for the flowers on its top and for it to grow. */
	static final int HEADROOM = 4;
	/**
	 * How far across from the middle any part of a warren reaches: seven chunks, within the eight a
	 * structure's start is looked for from every chunk it reaches.
	 */
	public static final int MAX_REACH = 108;
	/** How far under the hall's floor a room's floor may go: under the thickest outer island, and a hanging room's height. */
	public static final int MAX_DEPTH = 72;
	/** How far from the hall's middle any part of a nest can be, across and down together. */
	public static final int FARTHEST = (int) Math.ceil(Math.hypot(MAX_REACH, MAX_DEPTH + 10));

	public enum Cell { OUTSIDE, FLOOR, SHELL, ROOM, PASSAGE }

	public record Chamber(BlockPos center, int radius, int height) {}

	/**
	 * A shaft down from the floor of the room at {@code top}, at the hall's level, to the floor of the
	 * room at {@code bottom} hanging under the island, {@link #SHAFT} across. A ramp winds down its
	 * wall from where the tunnel comes in ({@code start}, an angle), a turn every {@link #TURN}
	 * blocks down, so it drops less than a block a block wherever an enderman walks it.
	 */
	public record Well(int x, int z, int top, int bottom, double start) {}

	/** A well's radius, inside its wall. */
	static final int SHAFT = 5;
	/** How far down a well's ramp goes per radian round it: a turn every 9 or 10 blocks down. */
	static final double TURN = 1.5;

	/** A stash barrel, where it stands, which way it opens, and the hoard it holds. */
	public record Stash(BlockPos pos, Direction facing, ResourceKey<LootTable> loot) {}

	/**
	 * A straight run from the middle of one chamber's floor to the middle of another's, level along
	 * each room and sloping between them, from a block inside the first one's wall ({@code from})
	 * to a block inside the second one's ({@code to}), counted along its length.
	 */
	private record Tunnel(int ax, int ay, int az, int bx, int by, int bz, int from, int to) {
		int length() {
			return Math.abs(bx - ax) + Math.abs(bz - az);
		}

		/** How far along the run a column is, or -1 off its ends. */
		int along(int x, int z) {
			int length = length();
			int at = ((x - ax) * (bx - ax) + (z - az) * (bz - az)) / Math.max(1, length);
			return at < 0 || at > length ? -1 : at;
		}

		/** How far off the run's middle line a column is. */
		int off(int x, int z) {
			return Math.abs((x - ax) * Integer.signum(bz - az) - (z - az) * Integer.signum(bx - ax));
		}

		/** The run's floor at that far along it. */
		int floor(int at) {
			if (at <= from) return ay;
			if (at >= to) return by;
			return ay + Math.round((float) (by - ay) * (at - from) / (to - from));
		}
	}

	/** A chamber of the plan, the one it was dug from (-1 for the main hall), and which way. */
	private record Dug(Chamber chamber, int from, @Nullable Direction way, Part part) {
		Dug(Chamber chamber, int from, @Nullable Direction way) {
			this(chamber, from, way, Part.ROOM);
		}
	}

	/** What a planned chamber is: a room, or the room a well is sunk from, or the one it comes out in. */
	private enum Part { ROOM, WELL_TOP, WELL_BOTTOM }

	public final NestKind kind;
	public final BlockPos origin;
	public final long seed;
	/** How many of its planned chambers were dug: the main hall and as many of the rest as fit. */
	public final int rooms;
	/** How far the island goes down under the hall's floor; 0 where that is not known, and no room is dug out of its underside. */
	public final int depth;
	public final Direction entrance;
	public final List<Chamber> chambers = new ArrayList<>();
	public final List<Stash> stashes = new ArrayList<>();
	public final List<BlockPos> residents = new ArrayList<>();
	/** Where the young are, as many as make the household {@link #ADULTS} grown: never anywhere but a nest. */
	public final List<BlockPos> young = new ArrayList<>();

	/** The share of a household that is grown, the rest young; a nest breeds and grows back to it. */
	public static final float ADULTS = 0.6F;
	private final List<Tunnel> tunnels = new ArrayList<>();
	public final List<Well> wells = new ArrayList<>();
	private final BoundingBox box;

	/** How many live here, grown and young, when the nest is as it should be. */
	/** Whether a grown one lives in the warren's room {@code i} past the hall: every other room, starting with the first. */
	private static boolean housed(int i) {
		return i % 2 == 1;
	}

	public int population() {
		return residents.size() + young.size();
	}

	/** The whole plan, on an island of no known depth. */
	public NestLayout(NestKind kind, BlockPos origin, long seed) {
		this(kind, origin, seed, Integer.MAX_VALUE, 0);
	}

	/** The plan dug as far as its first {@code rooms} chambers, on an island {@code depth} deep under the hall. */
	public NestLayout(NestKind kind, BlockPos origin, long seed, int rooms, int depth) {
		this.kind = kind;
		this.origin = origin.immutable();
		this.seed = seed;
		this.depth = Math.max(0, depth);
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
			if (dug.part() == Part.WELL_BOTTOM) {
				// The well is the way down; the tunnel is a stub at its top, inside the room it is sunk from.
				Direction way = dug.way();
				tunnels.add(new Tunnel(from.center().getX(), from.center().getY(), from.center().getZ(),
					from.center().getX() + way.getStepX(), from.center().getY(), from.center().getZ() + way.getStepZ(), 0, 1));
				Well well = new Well(room.center().getX(), room.center().getZ(), from.center().getY(), room.center().getY(),
					Math.atan2(-way.getStepZ(), -way.getStepX()));
				wells.add(well);
				// Half a turn before where the ramp comes down, where it is highest over the floor.
				double end = well.start() + (well.top() - well.bottom()) / TURN + Math.PI;
				BlockPos under = room.center().offset((int) Math.round(Math.cos(end) * 3), 1, (int) Math.round(Math.sin(end) * 3));
				if (housed(i)) residents.add(under);
				nursery.add(under.offset((int) Math.round(-Math.sin(end) * 2), 0, (int) Math.round(Math.cos(end) * 2)));
				continue;
			}
			int length = from.center().distManhattan(room.center()) - Math.abs(from.center().getY() - room.center().getY());
			tunnels.add(new Tunnel(from.center().getX(), from.center().getY(), from.center().getZ(),
				room.center().getX(), room.center().getY(), room.center().getZ(), from.radius() - 1, length - room.radius() + 1));
			if (dug.part() == Part.WELL_TOP) {
				// On the bridge the tunnel makes over the well.
				if (housed(i)) residents.add(room.center().relative(dug.way().getOpposite(), 2).above());
				continue;
			}
			// Off both of the room's middle lines, where no tunnel in or out runs.
			if (roll(500 + i) < 0.5) {
				stashes.add(new Stash(room.center().relative(dug.way(), 2).relative(dug.way().getClockWise(), 2).above(),
					dug.way().getOpposite(), NestKind.DEN_HOARD));
			}
			if (housed(i)) residents.add(room.center().relative(dug.way().getClockWise()).above());
			nursery.add(room.center().above());
		}
		int household = Math.round(residents.size() / ADULTS);
		for (int i = 0; i < household - residents.size() && i < nursery.size(); i++) young.add(nursery.get(i));

		int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		int bottom = Integer.MAX_VALUE, top = Integer.MIN_VALUE;
		for (Chamber c : chambers) {
			minX = Math.min(minX, c.center.getX() - c.radius - 1 - GROWTH);
			maxX = Math.max(maxX, c.center.getX() + c.radius + 1 + GROWTH);
			minZ = Math.min(minZ, c.center.getZ() - c.radius - 1 - GROWTH);
			maxZ = Math.max(maxZ, c.center.getZ() + c.radius + 1 + GROWTH);
			bottom = Math.min(bottom, c.center.getY());
			top = Math.max(top, c.center.getY() + c.height);
		}
		box = new BoundingBox(minX, bottom - FOUNDATION, minZ, maxX, top + HEADROOM, maxZ);
	}

	/**
	 * Every chamber this nest could have, in the order they are dug. A den is one, radius 4 to 7. A
	 * warren is a hall of radius 6 to 8 and 2 to 14 rooms of radius 4 or 5 beyond it, most warrens at
	 * the small end: each room dug a block to three past the shell of one already there, along one of
	 * its sides, never back the way it came, never across the way in, and clear of every other room
	 * and tunnel. A third of the rooms dug off one at the hall's level, and most dug off one already
	 * below it, go 3 to 8 lower, as far again from it as they go down, so the ramp to them is never
	 * steeper than a block a block: no lower than {@link #deepest}.
	 */
	private List<Dug> plan() {
		List<Dug> plan = new ArrayList<>();
		int hall = kind == NestKind.DEN ? 4 + (int) (Math.pow(roll(5), 1.5) * 7) : 6 + (int) (Math.pow(roll(5), 1.5) * 8);
		plan.add(new Dug(new Chamber(origin, hall, hall + 2), -1, null));
		if (kind == NestKind.DEN) return plan;
		double size = roll(6);
		int wanted = 2 + (int) (46 * size * size * size);
		if (depth > 0 && roll(7) < WELLS) well(plan);
		for (int attempt = 0; plan.size() <= wanted && attempt < wanted * 10; attempt++) {
			int from = (int) (roll(100 + attempt) * plan.size());
			Direction way = Direction.from2DDataValue((int) (roll(200 + attempt) * 4));
			Dug parent = plan.get(from);
			if (parent.part() == Part.WELL_TOP) continue;
			if (from == 0 && way == entrance) continue;
			if (parent.way() != null && way == parent.way().getOpposite()) continue;
			int radius = 4 + (int) (Math.pow(roll(300 + attempt), 2) * 8);
			int above = parent.chamber().center().getY();
			double down = above == origin.getY() ? 0.33 : depth > 0 ? 0.75 : 0.5;
			int drop = roll(600 + attempt) < down ? 3 + (int) (roll(700 + attempt) * 6) : 0;
			if (above - drop < deepest()) drop = 0;
			int gap = drop > 0 ? drop : 1 + (int) (roll(400 + attempt) * 3);
			BlockPos center = parent.chamber().center().relative(way, parent.chamber().radius() + radius + gap + 1).below(drop);
			Chamber room = new Chamber(center, radius, radius + 2);
			if (fits(plan, from, room)) plan.add(new Dug(room, from, way));
		}
		return plan;
	}

	/** The lowest floor a well's bottom room may have: the End's world starts at 0. */
	static final int LOWEST = 2;

	/** The share of warrens on an island of known depth that sink a well through it. */
	static final double WELLS = 0.6;

	/**
	 * A well, the first thing dug after the hall: a room off it, at its level, and under that room,
	 * past the island's underside, the room the well comes out in. None where the island goes too
	 * near the bottom of the world.
	 */
	private void well(List<Dug> plan) {
		Chamber hall = plan.getFirst().chamber();
		int radius = SHAFT + 1 + (int) (roll(810) * 3);
		// The room underneath wholly under the underside, a block of the drip's clear of it, and two
		// over the bottom of the world: smaller where the island comes down near it.
		int underside = origin.getY() - depth;
		int below = Math.min(SHAFT + 1 + (int) (roll(811) * 4), underside - 6 - LOWEST);
		int bottom = underside - (below + 2) - 2;
		if (below < SHAFT + 1 || origin.getY() - bottom > MAX_DEPTH) return;
		for (int turn = 0; turn < 4; turn++) {
			Direction way = Direction.from2DDataValue(((int) (roll(812) * 4) + turn) % 4);
			if (way == entrance) continue;
			BlockPos at = origin.relative(way, hall.radius() + radius + 2 + (int) (roll(813) * 3));
			Chamber top = new Chamber(at, radius, radius + 2);
			if (!fits(plan, 0, top)) continue;
			plan.add(new Dug(top, 0, way, Part.WELL_TOP));
			plan.add(new Dug(new Chamber(at.atY(bottom), below, below + 2), plan.size() - 1, way, Part.WELL_BOTTOM));
			return;
		}
	}


	/**
	 * How low a room's floor may go: ten under the island's underside where its depth is known, so
	 * the deepest rooms hang below it, and twelve under the hall otherwise; never past {@link #MAX_DEPTH}.
	 */
	private int deepest() {
		return origin.getY() - Math.min(MAX_DEPTH, depth > 0 ? depth + 10 : 12);
	}

	/** Whether a room dug off {@code from} keeps clear of the rest of the plan and of the way in. */
	private boolean fits(List<Dug> plan, int from, Chamber room) {
		if (flat(room.center(), origin) + room.radius() > MAX_REACH) return false;
		int hall = plan.getFirst().chamber().radius();
		for (int i = 0; i < plan.size(); i++) {
			if (i == from) continue;
			if (flat(room.center(), plan.get(i).chamber().center()) < wide(plan.get(i)) + room.radius() + 3
				&& level(plan, i, room.center().getY() - 1, room.center().getY() + room.height() + 1)) return false;
		}
		BlockPos a = plan.get(from).chamber().center();
		int length = a.distManhattan(room.center());
		for (int t = 0; t <= length; t++) {
			double x = a.getX() + (room.center().getX() - a.getX()) * (double) t / length;
			double z = a.getZ() + (room.center().getZ() - a.getZ()) * (double) t / length;
			int y = a.getY() + (int) Math.round((room.center().getY() - a.getY()) * (double) t / length);
			for (int i = 0; i < plan.size(); i++) {
				if (i == from) continue;
				Chamber other = plan.get(i).chamber();
				if (Math.hypot(x - other.center().getX(), z - other.center().getZ()) < wide(plan.get(i)) + 3.5
					&& level(plan, i, y - 1, y + 5)) return false;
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

	/** How wide a planned chamber is across, and the well over it if it is one's bottom. */
	private static int wide(Dug dug) {
		return dug.part() == Part.WELL_BOTTOM ? Math.max(dug.chamber().radius(), SHAFT + 1) : dug.chamber().radius();
	}

	/**
	 * Whether a planned chamber, with the well over it if it is one's bottom, reaches anywhere from
	 * {@code low} to {@code high}: rooms over or under each other a few blocks apart do not meet.
	 */
	private static boolean level(List<Dug> plan, int index, int low, int high) {
		Dug dug = plan.get(index);
		int bottom = dug.chamber().center().getY() - 1;
		int top = dug.part() == Part.WELL_BOTTOM ? plan.get(dug.from()).chamber().center().getY() : dug.chamber().center().getY() + dug.chamber().height() + 1;
		return low <= top + 1 && high >= bottom - 1;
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

	private static double distance(BlockPos a, BlockPos b) {
		return Math.sqrt(a.distSqr(b));
	}

	/** The main hall's radius, which the doorway is cut through. */
	public int hall() {
		return chambers.getFirst().radius();
	}

	/** How far from the middle the farthest of its chambers reaches. */
	public int reach() {
		double reach = 0;
		for (Chamber c : chambers) reach = Math.max(reach, distance(c.center(), origin) + c.radius());
		return (int) Math.ceil(reach);
	}

	public BoundingBox box() {
		return box;
	}

	/** What a block of the nest is. Each chamber's floor is at its centre's height, each tunnel's where it runs. */
	public Cell cell(int x, int y, int z) {
		boolean floor = false;
		boolean shell = false;
		boolean room = false;
		boolean step = false;
		boolean shaft = false;
		for (Well w : wells) {
			if (y < w.bottom() || y > w.top()) continue;
			double dx = x - w.x();
			double dz = z - w.z();
			double out = Math.sqrt(dx * dx + dz * dz);
			if (out < SHAFT - 0.5) {
				if (y == w.bottom()) continue;
				shaft = true;
				// Not down the middle, where a ramp has no way round.
				if (out >= 0.75 && step(w, Math.atan2(dz, dx), y)) step = true;
			} else if (out < SHAFT + 0.5 && y < w.top()) shell = true;
		}
		if (step) return Cell.FLOOR;
		for (Chamber c : chambers) {
			int dy = y - c.center.getY();
			if (dy < 0) continue;
			double dx = x - c.center.getX();
			double dz = z - c.center.getZ();
			double flat = dx * dx + dz * dz;
			double outer = flat / sq(c.radius + 0.5) + dy * dy / sq(c.height + 0.5);
			if (outer > 1) continue;
			if (dy == 0) {
				// The floor of the room a well is sunk from is open over it.
				if (!shaft) floor = true;
				continue;
			}
			double inner = flat / sq(c.radius - 0.5) + dy * dy / sq(c.height - 0.5);
			if (inner <= 1) room = true;
			else shell = true;
		}
		boolean passage = door(x, y, z);
		for (Tunnel t : tunnels) {
			int at = t.along(x, z);
			if (at < 0) continue;
			int off = t.off(x, z);
			if (off > 2) continue;
			int ty = y - t.floor(at);
			if (ty >= 1 && ty <= 3 && off <= (ty == 3 ? 0 : 1)) passage = true;
			else if (ty == 0) floor = true;
			else if (ty >= 1 && ty <= 4) shell = true;
		}
		if (passage) return Cell.PASSAGE;
		if (room) return Cell.ROOM;
		if (floor) return Cell.FLOOR;
		if (shaft) return Cell.PASSAGE;
		if (shell) return Cell.SHELL;
		return Cell.OUTSIDE;
	}

	/**
	 * Whether a well's ramp is underfoot at this angle and height: from its top, where the tunnel
	 * comes in, down {@link #TURN} a radian round, to its bottom.
	 */
	private static boolean step(Well w, double angle, int y) {
		double round = 2 * Math.PI;
		double from = ((angle - w.start()) % round + round) % round;
		long turns = Math.round(((w.top() - y) / TURN - from) / round);
		return turns >= 0 && w.top() - Math.round((from + turns * round) * TURN) == y;
	}

	/** The doorway through the hall's wall. */
	private boolean door(int x, int y, int z) {
		int dy = y - origin.getY();
		if (dy < 1 || dy > 3) return false;
		int dx = x - origin.getX();
		int dz = z - origin.getZ();
		int along = dx * entrance.getStepX() + dz * entrance.getStepZ();
		int across = Math.abs(dx * entrance.getStepZ() - dz * entrance.getStepX());
		return along >= hall() - 2 && along <= hall() + 1 && across <= (dy == 3 ? 0 : 1);
	}

	/**
	 * Every spot at this height a chamber's own growing band takes in, and so all that {@link #growth}
	 * could say yes to there. It has the last word: one chamber's band may be another's room. A spot
	 * between two chambers comes once for each.
	 */
	public void bandsAt(int y, Consumer<BlockPos> each) {
		for (Chamber c : chambers) {
			int dy = y - c.center.getY();
			double outer = (1 - dy * dy / sq(c.height + 0.5 + GROWTH)) * sq(c.radius + 0.5 + GROWTH);
			if (dy < 1 || outer < 0) continue;
			double inner = (1 - dy * dy / sq(c.height + 0.5)) * sq(c.radius + 0.5);
			int reach = c.radius + 1 + GROWTH;
			for (int dx = -reach; dx <= reach; dx++) {
				for (int dz = -reach; dz <= reach; dz++) {
					int flat = dx * dx + dz * dz;
					if (flat > inner - ROUNDING && flat < outer + ROUNDING) each.accept(new BlockPos(c.center.getX() + dx, y, c.center.getZ() + dz));
				}
			}
		}
	}

	/** More than the two ways of working out an edge could differ by, so a spot right on it is never missed. */
	private static final double ROUNDING = 1E-6;

	/**
	 * Where the nest may grow: the band of {@link #GROWTH} blocks just outside its walls, where
	 * residents set down what they bring home. Never in front of the way in, so it is never walled up.
	 */
	public boolean growth(int x, int y, int z) {
		if (cell(x, y, z) != Cell.OUTSIDE) return false;
		int dx = x - origin.getX();
		int dz = z - origin.getZ();
		int along = dx * entrance.getStepX() + dz * entrance.getStepZ();
		int across = Math.abs(dx * entrance.getStepZ() - dz * entrance.getStepX());
		if (along >= hall() - 2 && across <= 2) return false;
		for (Chamber c : chambers) {
			int dy = y - c.center.getY();
			if (dy < 1) continue;
			double cx = x - c.center.getX();
			double cz = z - c.center.getZ();
			if ((cx * cx + cz * cz) / sq(c.radius + 0.5 + GROWTH) + dy * dy / sq(c.height + 0.5 + GROWTH) <= 1) return true;
		}
		return false;
	}

	/** How many blocks thicker a nest's walls may grow. */
	public static final int GROWTH = 2;

	/** Whether a chamber hangs below the island: its whole dome under the hall's underside, where that is known. */
	public boolean hangs(Chamber c) {
		return depth > 0 && c.center.getY() + c.height < origin.getY() - depth;
	}

	/**
	 * Whether this column stands under the part of the nest at the hall's level, which has to have
	 * the island under it: the rooms dug lower dig into it, or hang below it.
	 */
	public boolean footprint(int x, int z) {
		for (int i = 0; i < chambers.size(); i++) if (footprint(i, x, z)) return true;
		return false;
	}

	/** Whether this column stands under chamber {@code index}, or the tunnel dug to it, at the hall's level. */
	public boolean footprint(int index, int x, int z) {
		Chamber c = chambers.get(index);
		if (c.center.getY() != origin.getY()) return false;
		double dx = x - c.center.getX();
		double dz = z - c.center.getZ();
		if (dx * dx + dz * dz <= sq(c.radius + 0.5)) return true;
		if (index == 0) return false;
		Tunnel t = tunnels.get(index - 1);
		int at = t.along(x, z);
		return at >= 0 && t.off(x, z) <= 2 && t.floor(at) == origin.getY();
	}

	/**
	 * What goes under a column's floors: for each floor over it at the hall's level, and each lower
	 * chamber's, the floor's height and how far down a foundation goes. At the hall's level it
	 * reaches {@link #FOUNDATION} down to meet the island; under a lower chamber, which is in the
	 * island where it is solid and out of it where it is not, it tapers from the middle to the rim,
	 * a drip of earth under whatever part of it hangs.
	 */
	public List<int[]> foundations(int x, int z) {
		List<int[]> under = new ArrayList<>();
		for (int i = 0; i < chambers.size(); i++) {
			Chamber c = chambers.get(i);
			if (footprint(i, x, z)) under.add(new int[] {origin.getY(), FOUNDATION});
			else if (c.center.getY() < origin.getY()) {
				double out = Math.sqrt(sq(x - c.center.getX()) + sq(z - c.center.getZ()));
				if (out <= c.radius + 0.5) under.add(new int[] {c.center.getY(), (int) Math.round((c.radius + 0.5 - out) * 1.2) + 1});
			}
		}
		return under;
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
