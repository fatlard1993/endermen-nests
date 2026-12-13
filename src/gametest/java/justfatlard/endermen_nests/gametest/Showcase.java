package justfatlard.endermen_nests.gametest;

import java.util.List;

import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.NestPiece;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Pictures;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The pictures for the readme: a den and a warren where the End's own generator puts them, placed by
 * {@code /place structure} as worldgen would, a warren come out under its island seen from below, a
 * look in at a den's hoard, and a resident turning over a block somebody threw it.
 */
public final class Showcase implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!Pictures.wanted()) return;
		try (TestSingleplayerContext world = Pictures.world(context, 26121212L)) {
			TestServerContext server = world.getServer();
			TestServerConnection connection = world.getConnection();
			connection.waitForChunksRender();
			Pictures.stage(context, server, Pictures.MORNING);

			NestLayout den = place(server, NestKind.DEN, 0, layout -> true);
			NestLayout warren = place(server, NestKind.WARREN, 1, layout -> true);
			NestLayout through = place(server, NestKind.WARREN, 0, Showcase::outUnder);
			context.waitTicks(20);

			Vec3 denMid = Vec3.atBottomCenterOf(den.origin).add(0, 2, 0);
			Vec3 denFront = denMid.add(Vec3.atLowerCornerOf(den.entrance.getUnitVec3i()).scale(den.hall() * 2 + 5)).add(4, den.hall() * 0.5, 4);
			look(server, denFront, denMid);
			Pictures.shoot(context, connection, "den");

			Vec3 warrenMid = Vec3.atBottomCenterOf(warren.origin).add(0, 2, 0);
			// Back and up as far as the colony is wide, so all of it is in the picture.
			Vec3 warrenFront = warrenMid.add(Vec3.atLowerCornerOf(warren.entrance.getUnitVec3i()).scale(warren.reach() + 12))
				.add(6, warren.reach() * 0.6 + 6, 6);
			look(server, warrenFront, warrenMid);
			Pictures.shoot(context, connection, "warren");

			// From under the island, up at the lowest room and what it hangs from.
			NestLayout.Chamber low = through.chambers.stream().min(java.util.Comparator.comparingInt(c -> c.center().getY())).orElseThrow();
			Vec3 lowMid = Vec3.atBottomCenterOf(low.center());
			Vec3 away = lowMid.subtract(Vec3.atBottomCenterOf(through.origin)).multiply(1, 0, 1).normalize();
			look(server, lowMid.add(away.scale(44)).add(away.z * 14, -26, -away.x * 14), lowMid.add(0, 10, 0));
			Pictures.shoot(context, connection, "underneath");

			// In through the way in, the stash at the back.
			Vec3 door = Vec3.atBottomCenterOf(den.origin.relative(den.entrance, den.hall())).add(0, -0.4, 0);
			look(server, door, Vec3.atCenterOf(den.stashes.getFirst().pos()));
			Pictures.shoot(context, connection, "hoard");

			// A barter: grass thrown in front of a resident, which has come for it and is turning it over.
			Vec3 spot = Vec3.atBottomCenterOf(den.origin.relative(den.entrance, den.hall() + 3));
			server.runOnServer(s -> {
				ServerLevel end = s.getLevel(Level.END);
				List<Enderman> residents = end.getEntitiesOfClass(Enderman.class, AABB.of(den.box()).inflate(8), Nesting::isResident);
				if (residents.isEmpty()) throw new AssertionError("the den at " + den.origin + " has no residents to barter with; endermen about: "
					+ end.getEntitiesOfClass(Enderman.class, AABB.of(den.box()).inflate(64)).stream().map(e -> e.blockPosition().toShortString()).toList());
				Enderman resident = residents.getFirst();
				resident.setNoAi(false);
				resident.snapTo(spot.x + 1.5, spot.y + 1, spot.z, 0F, 0F);
				ItemEntity grass = new ItemEntity(end, spot.x, spot.y + 1.2, spot.z, new ItemStack(Items.GRASS_BLOCK, 4), 0, 0, 0);
				grass.setThrower(connection.getServerPlayer());
				end.addFreshEntity(grass);
			});
			context.waitTicks(30);
			look(server, spot.add(Vec3.atLowerCornerOf(den.entrance.getUnitVec3i()).scale(6)).add(2, 0.5, 2), spot.add(0, 1.6, 0));
			Pictures.shoot(context, connection, "barter");
		}
	}

	/** Whether a room of the nest has its floor below the island's underside. */
	private static boolean outUnder(NestLayout layout) {
		return layout.chambers.stream().anyMatch(c -> c.center().getY() < layout.origin.getY() - layout.depth);
	}

	/** The camera in the End, at {@code from}, looking at {@code at}. */
	private static void look(TestServerContext server, Vec3 from, Vec3 at) {
		double dx = at.x - from.x;
		double dy = at.y - (from.y + 1.62);
		double dz = at.z - from.z;
		double yaw = -Math.toDegrees(Math.atan2(dx, dz));
		double pitch = -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
		server.runCommand("execute in minecraft:the_end run tp @a %.2f %.2f %.2f %.1f %.1f".formatted(from.x, from.y, from.z, yaw, pitch));
	}

	/**
	 * The {@code skip}th chunk out on the islands where this kind of nest sits down, and the nest
	 * placed there by the command, its residents stood still.
	 */
	private static NestLayout place(TestServerContext server, NestKind kind, int skip, java.util.function.Predicate<NestLayout> wanted) {
		return server.computeOnServer(s -> {
			ServerLevel end = s.getLevel(Level.END);
			Holder<Structure> structure = end.registryAccess().lookupOrThrow(Registries.STRUCTURE)
				.getOrThrow(ResourceKey.create(Registries.STRUCTURE, EndermenNests.id(kind.id)));
			ChunkGenerator generator = end.getChunkSource().getGenerator();
			RandomState random = end.getChunkSource().randomState();
			int found = 0;
			for (int i = 0; i < 2000; i++) {
				ChunkPos chunk = new ChunkPos(80 + i % 40, -20 + i / 40);
				StructureStart start = structure.value().generate(structure, end.dimension(), end.registryAccess(), generator,
					generator.getBiomeSource(), random.createClimateSampler(SamplerContext.EMPTY_UNCACHED), random,
					end.getStructureTemplateManager(), end.getSeed(), chunk, end, biome -> structure.value().biomes().contains(biome));
				if (start == null || start.getPieces().isEmpty()) continue;
				NestLayout layout = ((NestPiece) start.getPieces().getFirst()).layout();
				if (!wanted.test(layout) || found++ < skip) continue;
				// Placed as found, chunk by chunk, as the place command does: the command sites a nest
				// afresh for whatever chunk it is pointed at, which need not come out the same.
				BoundingBox box = start.getBoundingBox();
				// Every chunk round it loaded first: a carved pumpkin set in a live world looks round it for a golem.
				ChunkPos.rangeClosed(new ChunkPos(SectionPos.blockToSectionCoord(box.minX()) - 1, SectionPos.blockToSectionCoord(box.minZ()) - 1),
					new ChunkPos(SectionPos.blockToSectionCoord(box.maxX()) + 1, SectionPos.blockToSectionCoord(box.maxZ()) + 1))
					.forEach(at -> end.getChunk(at.x(), at.z()));
				ChunkPos.rangeClosed(new ChunkPos(SectionPos.blockToSectionCoord(box.minX()), SectionPos.blockToSectionCoord(box.minZ())),
					new ChunkPos(SectionPos.blockToSectionCoord(box.maxX()), SectionPos.blockToSectionCoord(box.maxZ()))).forEach(at -> {
					end.getChunk(at.x(), at.z());
					start.placeInChunk(end, end.structureManager(), generator, end.getRandom(),
						new BoundingBox(at.getMinBlockX(), end.getMinY(), at.getMinBlockZ(), at.getMaxBlockX(), end.getMaxY(), at.getMaxBlockZ()), at);
				});
				int built = 0;
				for (BlockPos pos : BlockPos.betweenClosed(layout.box().minX(), layout.box().minY(), layout.box().minZ(),
						layout.box().maxX(), layout.box().maxY(), layout.box().maxZ())) {
					BlockState state = end.getBlockState(pos);
					if (!state.isAir() && !state.is(Blocks.END_STONE)) built++;
				}
				if (built == 0) throw new AssertionError("no " + kind.id + " was built at " + layout.origin);
				for (Enderman r : end.getEntitiesOfClass(Enderman.class, AABB.of(layout.box()).inflate(8))) r.setNoAi(true);
				return layout;
			}
			throw new AssertionError("no " + kind.id + " anywhere near");
		});
	}
}
