package justfatlard.endermen_nests.nest;

import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.resident.Nesting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * One whole nest, as a single structure piece: its {@link NestLayout} is rebuilt from the kind, the
 * origin, the seed, how many of its chambers were dug and how deep its island is, which is all the piece saves.
 */
public class NestPiece extends StructurePiece {

	private static final String TAG_KIND = "Kind";
	private static final String TAG_SEED = "Seed";
	private static final String TAG_X = "X";
	private static final String TAG_Y = "Y";
	private static final String TAG_Z = "Z";
	private static final String TAG_ROOMS = "Rooms";
	private static final String TAG_DEPTH = "Depth";

	private final NestLayout layout;

	public NestPiece(NestLayout layout) {
		super(Nests.NEST_PIECE, 0, layout.box());
		this.layout = layout;
	}

	public NestPiece(CompoundTag tag) {
		super(Nests.NEST_PIECE, tag);
		this.layout = new NestLayout(NestKind.byId(tag.getStringOr(TAG_KIND, NestKind.DEN.id)),
			new BlockPos(tag.getIntOr(TAG_X, 0), tag.getIntOr(TAG_Y, 64), tag.getIntOr(TAG_Z, 0)),
			tag.getLongOr(TAG_SEED, 0L), tag.getIntOr(TAG_ROOMS, Integer.MAX_VALUE), tag.getIntOr(TAG_DEPTH, 0));
	}

	public NestLayout layout() {
		return layout;
	}

	@Override
	protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
		tag.putString(TAG_KIND, layout.kind.id);
		tag.putLong(TAG_SEED, layout.seed);
		tag.putInt(TAG_X, layout.origin.getX());
		tag.putInt(TAG_Y, layout.origin.getY());
		tag.putInt(TAG_Z, layout.origin.getZ());
		tag.putInt(TAG_ROOMS, layout.rooms);
		tag.putInt(TAG_DEPTH, layout.depth);
	}

	@Override
	public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
			RandomSource random, BoundingBox chunkBB, ChunkPos chunkPos, BlockPos referencePos) {
		BoundingBox box = layout.box();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = Math.max(box.minX(), chunkBB.minX()); x <= Math.min(box.maxX(), chunkBB.maxX()); x++) {
			for (int z = Math.max(box.minZ(), chunkBB.minZ()); z <= Math.min(box.maxZ(), chunkBB.maxZ()); z++) {
				for (int[] under : layout.foundations(x, z)) {
					for (int y = under[0] - 1; y >= under[0] - under[1]; y--) {
						pos.set(x, y, z);
						if (!level.getBlockState(pos).isAir()) break;
						level.setBlock(pos, held(level, pos, Stolen.floor(layout.roll(x, y, z, 10))), 2);
					}
				}
				for (int y = box.minY() + NestLayout.FOUNDATION; y <= box.maxY(); y++) {
					pos.set(x, y, z);
					switch (layout.cell(x, y, z)) {
						case FLOOR -> level.setBlock(pos, held(level, pos, Stolen.floor(layout.roll(x, y, z, 10))), 2);
						case SHELL -> {
							BlockState wall = Stolen.wall(layout.roll(x, y, z, 11));
							// Sand and gravel only where the wall below holds them up, or the roof rains down.
							NestLayout.Cell under = layout.cell(x, y - 1, z);
							if (wall.getBlock() instanceof FallingBlock && under != NestLayout.Cell.SHELL && under != NestLayout.Cell.FLOOR) {
								wall = Blocks.COARSE_DIRT.defaultBlockState();
							}
							level.setBlock(pos, wall, 2);
							if (layout.cell(x, y + 1, z) == NestLayout.Cell.OUTSIDE && layout.roll(x, y, z, 12) < 0.3 && y + 1 <= box.maxY()) {
								BlockPos above = pos.above();
								BlockState flower = Stolen.flower(layout.roll(x, y, z, 13));
								if (level.getBlockState(above).isAir() && flower.canSurvive(level, above)) level.setBlock(above, flower, 2);
							}
						}
						case ROOM -> {
							BlockState kept = room(x, y, z);
							if (!kept.isAir() && !kept.canSurvive(level, pos)) kept = Blocks.PUMPKIN.defaultBlockState();
							level.setBlock(pos, kept, 2);
						}
						case PASSAGE -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
						case OUTSIDE -> {}
					}
				}
			}
		}

		for (NestLayout.Stash stash : layout.stashes) stash(level, chunkBB, stash);
		for (int i = 0; i < layout.residents.size(); i++) {
			BlockPos at = layout.residents.get(i);
			if (!chunkBB.isInside(at)) continue;
			try {
				Nesting.spawnResident(level, at, layout, Stolen.carried(layout.roll(at.getX(), at.getY(), at.getZ(), 20)),
					random);
			} catch (Exception e) {
				// A missing resident is a quieter nest, not a broken chunk.
				EndermenNests.LOGGER.error("Could not place a resident at {}", at, e);
			}
		}
		for (BlockPos at : layout.young) {
			if (!chunkBB.isInside(at)) continue;
			try {
				Nesting.spawnBaby(level, at, layout, random);
			} catch (Exception e) {
				EndermenNests.LOGGER.error("Could not place a young enderman at {}", at, e);
			}
		}
	}

	/** Gravel only on something: over air, out under the island, it is coarse dirt, or it falls. */
	private static BlockState held(WorldGenLevel level, BlockPos pos, BlockState state) {
		return state.getBlock() instanceof FallingBlock && level.getBlockState(pos.below()).isAir() ? Blocks.COARSE_DIRT.defaultBlockState() : state;
	}

	/**
	 * Inside a chamber: air, but along the foot of the walls, away from the way in and the tunnels and
	 * clear of the stashes, now and then something kept: a flower, a mushroom, a pumpkin.
	 */
	private BlockState room(int x, int y, int z) {
		BlockState air = Blocks.AIR.defaultBlockState();
		if (layout.cell(x, y - 1, z) != NestLayout.Cell.FLOOR) return air;
		boolean byWall = false;
		for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
			NestLayout.Cell next = layout.cell(x + step[0], y, z + step[1]);
			if (next == NestLayout.Cell.PASSAGE) return air;
			if (next == NestLayout.Cell.SHELL) byWall = true;
		}
		if (!byWall) return air;
		for (NestLayout.Stash stash : layout.stashes) {
			if (stash.pos().distManhattan(new BlockPos(x, y, z)) <= 1) return air;
		}
		if (layout.roll(x, y, z, 14) >= 0.35) return air;
		return Stolen.kept(layout.roll(x, y, z, 15));
	}

	/**
	 * A barrel carrying its hoard's loot table unrolled, as every structure chest does, so Loot Ender
	 * rolls it per player.
	 */
	private void stash(WorldGenLevel level, BoundingBox chunkBB, NestLayout.Stash stash) {
		if (!chunkBB.isInside(stash.pos())) return;
		level.setBlock(stash.pos(), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, stash.facing()), 2);
		if (level.getBlockEntity(stash.pos()) instanceof RandomizableContainerBlockEntity barrel) {
			BlockPos p = stash.pos();
			barrel.setLootTable(stash.loot(), (long) (layout.roll(p.getX(), p.getY(), p.getZ(), 40) * Long.MAX_VALUE));
		}
	}

	private static void put(WorldGenLevel level, BoundingBox chunkBB, BlockPos pos, BlockState state) {
		if (chunkBB.isInside(pos)) level.setBlock(pos, state, 2);
	}
}
