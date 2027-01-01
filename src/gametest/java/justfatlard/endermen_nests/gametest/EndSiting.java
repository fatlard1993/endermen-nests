package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.NestPiece;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseColumn;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Where nests go, as the End's own generator places them: on the outer islands and never on the
 * dragon's island, on land, with every column of the footprint finding the island within reach of
 * its foundation, so no part of a nest at its floor's level hangs over the void; with the island's
 * depth under the hall measured to its underside, which the deepest rooms hang below; and the same
 * chunk gives the same nest.
 */
public final class EndSiting implements FabricClientGameTest {
	private static final int SPOTS = 400;

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> session.onServer(server -> {
			ServerLevel end = server.getLevel(Level.END);
			check(end != null, "the test world has no End");
			for (NestKind kind : NestKind.values()) {
				Holder<Structure> structure = end.registryAccess().lookupOrThrow(Registries.STRUCTURE)
					.getOrThrow(ResourceKey.create(Registries.STRUCTURE, EndermenNests.id(kind.id)));

				int nests = 0;
				List<Integer> depths = new ArrayList<>();
				int lower = 0;
				int hanging = 0;
				for (NestLayout layout : sited(end, kind, structure)) {
					nests++;
					depths.add(layout.depth);
					for (NestLayout.Chamber c : layout.chambers) {
						if (layout.hangs(c)) hanging++;
						else if (c.center().getY() < layout.origin.getY()) lower++;
					}
				}
				// The outer islands are mostly void: a fair few tries land, never all of them.
				check(nests >= 10 && nests < SPOTS, kind.id + "s sat down on " + nests + " of " + SPOTS + " outer chunks");
				Collections.sort(depths);
				EndermenNests.LOGGER.info("{}s on islands {} deep under the hall: {} chambers dug lower, {} hanging", kind.id, depths, lower, hanging);

				for (int x = -30; x <= 30; x += 3) {
					for (int z = -30; z <= 30; z += 3) {
						StructureStart start = generate(end, structure, new ChunkPos(x, z));
						check(start == null || start.getPieces().isEmpty(), "a " + kind.id + " came up on the dragon's island at chunk " + x + ", " + z);
					}
				}
			}
		}));
	}

	/** Every nest of a kind that the spots round the outer islands give, each looked at as it is laid out: a few at a time, as the game lays out land. */
	private static List<NestLayout> sited(ServerLevel end, NestKind kind, Holder<Structure> structure) {
		try (ExecutorService few = Executors.newFixedThreadPool(3)) {
			List<Future<NestLayout>> spots = new ArrayList<>();
			for (int i = 0; i < SPOTS; i++) {
				int spot = i;
				spots.add(few.submit(() -> at(end, kind, structure, spot)));
			}
			List<NestLayout> nests = new ArrayList<>();
			for (Future<NestLayout> spot : spots) {
				try {
					if (spot.get() != null) nests.add(spot.get());
				} catch (ExecutionException e) {
					few.shutdownNow();
					throw e.getCause() instanceof Error found ? found : new AssertionError(e.getCause());
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
			return nests;
		}
	}

	private static NestLayout at(ServerLevel end, NestKind kind, Holder<Structure> structure, int spot) {
		double angle = spot * 2.39996;
		int distance = 1100 + (spot * 37) % 2200;
		ChunkPos chunk = ChunkPos.containing(BlockPos.containing(Math.cos(angle) * distance, 64, Math.sin(angle) * distance));
		StructureStart start = generate(end, structure, chunk);
		if (start == null || start.getPieces().isEmpty()) return null;
		NestLayout layout = ((NestPiece) start.getPieces().getFirst()).layout();
		grounded(end, layout, kind.id + " at " + layout.origin);
		underside(end, layout, kind.id + " at " + layout.origin);
		// Laying one out is most of the work, so only some are laid out twice.
		if (spot % 5 != 0) return layout;
		NestLayout twice = ((NestPiece) generate(end, structure, chunk).getPieces().getFirst()).layout();
		check(twice.origin.equals(layout.origin) && twice.seed == layout.seed,
			"the same chunk gave a " + kind.id + " at " + layout.origin + " and then at " + twice.origin);
		return layout;
	}

	/** The island goes down {@code depth} blocks under the hall's floor and no further. */
	private static void underside(ServerLevel end, NestLayout layout, String what) {
		NoiseColumn column = end.getChunkSource().getGenerator().getBaseColumn(layout.origin.getX(), layout.origin.getZ(), end,
			end.getChunkSource().randomState());
		int bottom = layout.origin.getY() - layout.depth;
		// The column holds null for the default block, end stone.
		BlockState under = column.getBlock(bottom);
		BlockState past = column.getBlock(bottom - 1);
		check(layout.depth > 0 && (under == null || !under.isAir()) && past != null && past.isAir(),
			what + " takes its island to be " + layout.depth + " deep, but it has " + under + " at its underside and " + past + " under that");
	}

	/** Under every column of the footprint the island is no deeper than the foundation reaches. */
	private static void grounded(ServerLevel end, NestLayout layout, String what) {
		ChunkGenerator generator = end.getChunkSource().getGenerator();
		RandomState random = end.getChunkSource().randomState();
		var box = layout.box();
		int floor = layout.origin.getY();
		for (int x = box.minX(); x <= box.maxX(); x++) {
			for (int z = box.minZ(); z <= box.maxZ(); z++) {
				if (!layout.footprint(x, z)) continue;
				int top = generator.getFirstOccupiedHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, end, random);
				check(top >= floor - NestLayout.FOUNDATION,
					what + " hangs over the void at " + x + ", " + z + ": the island there is at " + top + ", its floor at " + floor);
			}
		}
	}

	/** Exactly as the {@code /place structure} command lays one out, biomes and all. */
	private static StructureStart generate(ServerLevel level, Holder<Structure> structure, ChunkPos chunk) {
		ChunkGenerator generator = level.getChunkSource().getGenerator();
		RandomState random = level.getChunkSource().randomState();
		return structure.value().generate(structure, level.dimension(), level.registryAccess(), generator,
			generator.getBiomeSource(), random.createClimateSampler(SamplerContext.EMPTY_UNCACHED), random,
			level.getStructureTemplateManager(), level.getSeed(), chunk, level, biome -> structure.value().biomes().contains(biome));
	}
}
