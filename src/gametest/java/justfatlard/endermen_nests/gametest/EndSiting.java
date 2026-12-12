package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.NestPiece;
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
 * its foundation, so no part of a nest hangs over the void; and the same chunk gives the same nest.
 */
public final class EndSiting implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> session.onServer(server -> {
			ServerLevel end = server.getLevel(Level.END);
			check(end != null, "the test world has no End");
			for (NestKind kind : NestKind.values()) {
				Holder<Structure> structure = end.registryAccess().lookupOrThrow(Registries.STRUCTURE)
					.getOrThrow(ResourceKey.create(Registries.STRUCTURE, EndermenNests.id(kind.id)));

				int nests = 0;
				int tried = 0;
				for (int i = 0; i < 400; i++) {
					double angle = i * 2.39996;
					int distance = 1100 + (i * 37) % 2200;
					ChunkPos chunk = ChunkPos.containing(BlockPos.containing(Math.cos(angle) * distance, 64, Math.sin(angle) * distance));
					tried++;
					StructureStart start = generate(end, structure, chunk);
					if (start == null || start.getPieces().isEmpty()) continue;
					nests++;
					NestLayout layout = ((NestPiece) start.getPieces().getFirst()).layout();
					grounded(end, layout, kind.id + " at " + layout.origin);
					StructureStart again = generate(end, structure, chunk);
					NestLayout twice = ((NestPiece) again.getPieces().getFirst()).layout();
					check(twice.origin.equals(layout.origin) && twice.seed == layout.seed,
						"the same chunk gave a " + kind.id + " at " + layout.origin + " and then at " + twice.origin);
				}
				// The outer islands are mostly void: a fair few tries land, never all of them.
				check(nests >= 10 && nests < tried, kind.id + "s sat down on " + nests + " of " + tried + " outer chunks");

				for (int x = -30; x <= 30; x += 3) {
					for (int z = -30; z <= 30; z += 3) {
						StructureStart start = generate(end, structure, new ChunkPos(x, z));
						check(start == null || start.getPieces().isEmpty(), "a " + kind.id + " came up on the dragon's island at chunk " + x + ", " + z);
					}
				}
			}
		}));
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
