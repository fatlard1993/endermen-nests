package justfatlard.endermen_nests.nest;

import java.util.List;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a nest is made of and filled with: only blocks an enderman can pick up
 * ({@code #minecraft:enderman_holdable}), by weight. Endermen built it, so they carried every block
 * of it.
 */
public final class Stolen {

	private Stolen() {}

	private record Weighted(Block block, int weight) {}

	/** The walls: earth and sand and clay, with moss, a pumpkin or melon, and the Nether's nylium. */
	private static final List<Weighted> WALL = List.of(
		new Weighted(Blocks.GRASS_BLOCK, 14),
		new Weighted(Blocks.DIRT, 10),
		new Weighted(Blocks.COARSE_DIRT, 5),
		new Weighted(Blocks.ROOTED_DIRT, 3),
		new Weighted(Blocks.PODZOL, 4),
		new Weighted(Blocks.MYCELIUM, 2),
		new Weighted(Blocks.MOSS_BLOCK, 7),
		new Weighted(Blocks.SAND, 6),
		new Weighted(Blocks.RED_SAND, 3),
		new Weighted(Blocks.GRAVEL, 5),
		new Weighted(Blocks.CLAY, 5),
		new Weighted(Blocks.MUD, 4),
		new Weighted(Blocks.PUMPKIN, 2),
		new Weighted(Blocks.MELON, 2),
		new Weighted(Blocks.CRIMSON_NYLIUM, 1),
		new Weighted(Blocks.WARPED_NYLIUM, 1));

	/** The floor, and the foundation under it: trodden earth. */
	private static final List<Weighted> FLOOR = List.of(
		new Weighted(Blocks.DIRT, 8),
		new Weighted(Blocks.COARSE_DIRT, 4),
		new Weighted(Blocks.ROOTED_DIRT, 2),
		new Weighted(Blocks.MOSS_BLOCK, 3),
		new Weighted(Blocks.MUD, 2),
		new Weighted(Blocks.GRAVEL, 2));

	/** What a resident walks about with: something it took and has not put down. */
	private static final List<Weighted> CARRIED = List.of(
		new Weighted(Blocks.GRASS_BLOCK, 4),
		new Weighted(Blocks.DIRT, 2),
		new Weighted(Blocks.SAND, 2),
		new Weighted(Blocks.POPPY, 2),
		new Weighted(Blocks.DANDELION, 2),
		new Weighted(Blocks.CORNFLOWER, 1),
		new Weighted(Blocks.RED_MUSHROOM, 1),
		new Weighted(Blocks.PUMPKIN, 1),
		new Weighted(Blocks.MELON, 1),
		new Weighted(Blocks.MOSS_BLOCK, 1));

	private static final List<Block> FLOWERS = List.of(Blocks.POPPY, Blocks.DANDELION, Blocks.CORNFLOWER,
		Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.ALLIUM, Blocks.BLUE_ORCHID, Blocks.RED_TULIP,
		Blocks.LILY_OF_THE_VALLEY, Blocks.TORCHFLOWER);

	/** Kept along the foot of the walls inside: flowers, mushrooms and fungus, pumpkins and melons. */
	private static final List<Block> KEPT = List.of(Blocks.RED_MUSHROOM, Blocks.BROWN_MUSHROOM, Blocks.CRIMSON_FUNGUS,
		Blocks.WARPED_FUNGUS, Blocks.CRIMSON_ROOTS, Blocks.WARPED_ROOTS, Blocks.POPPY, Blocks.DANDELION, Blocks.TORCHFLOWER,
		Blocks.PUMPKIN, Blocks.CARVED_PUMPKIN, Blocks.MELON, Blocks.CLAY);

	public static BlockState wall(double roll) {
		return pick(WALL, roll);
	}

	public static BlockState floor(double roll) {
		return pick(FLOOR, roll);
	}

	public static BlockState carried(double roll) {
		return pick(CARRIED, roll);
	}

	public static BlockState flower(double roll) {
		return FLOWERS.get((int) (roll * FLOWERS.size())).defaultBlockState();
	}

	/** Something kept on the floor inside; a plant only where it can grow, so check it before setting it. */
	public static BlockState kept(double roll) {
		return KEPT.get((int) (roll * KEPT.size())).defaultBlockState();
	}

	private static BlockState pick(List<Weighted> list, double roll) {
		int total = 0;
		for (Weighted w : list) total += w.weight;
		double at = roll * total;
		for (Weighted w : list) {
			at -= w.weight;
			if (at < 0) return w.block.defaultBlockState();
		}
		return list.getFirst().block.defaultBlockState();
	}
}
