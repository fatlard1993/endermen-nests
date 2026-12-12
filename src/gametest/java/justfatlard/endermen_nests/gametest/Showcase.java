package justfatlard.endermen_nests.gametest;

import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.nest.NestPiece;
import justfatlard.endermen_nests.resident.Resident;
import justfatlard.pandorical.gametest.Pictures;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The pictures for the readme: a den and a warren where the End's own generator puts them, placed by
 * {@code /place structure} as worldgen would, a look in at a den's hoard, and a resident turning over
 * a block somebody threw it.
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

			NestLayout den = place(server, NestKind.DEN, 0);
			NestLayout warren = place(server, NestKind.WARREN, 1);
			context.waitTicks(20);

			Vec3 denMid = Vec3.atBottomCenterOf(den.origin).add(0, 2, 0);
			Vec3 denFront = denMid.add(Vec3.atLowerCornerOf(den.entrance.getUnitVec3i()).scale(13)).add(4, 2, 4);
			look(server, denFront, denMid);
			Pictures.shoot(context, connection, "den");

			Vec3 warrenMid = Vec3.atBottomCenterOf(warren.origin).add(0, 2, 0);
			Vec3 warrenFront = warrenMid.add(Vec3.atLowerCornerOf(warren.entrance.getUnitVec3i()).scale(20)).add(6, 9, 6);
			look(server, warrenFront, warrenMid);
			Pictures.shoot(context, connection, "warren");

			// In through the way in, the stash at the back.
			Vec3 door = Vec3.atBottomCenterOf(den.origin.relative(den.entrance, den.kind.radius)).add(0, -0.4, 0);
			look(server, door, Vec3.atCenterOf(den.stashes.getFirst().pos()));
			Pictures.shoot(context, connection, "hoard");

			// A barter: grass thrown in front of a resident, which has come for it and is turning it over.
			Vec3 spot = Vec3.atBottomCenterOf(den.origin.relative(den.entrance, den.kind.radius + 3));
			server.runOnServer(s -> {
				ServerLevel end = s.getLevel(Level.END);
				Resident resident = end.getEntitiesOfClass(Resident.class, AABB.of(den.box()).inflate(8)).getFirst();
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
	private static NestLayout place(TestServerContext server, NestKind kind, int skip) {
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
				if (start == null || start.getPieces().isEmpty() || found++ < skip) continue;
				NestLayout layout = ((NestPiece) start.getPieces().getFirst()).layout();
				s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),
					"execute in minecraft:the_end run place structure %s %d %d %d".formatted(
						EndermenNests.id(kind.id), layout.origin.getX(), layout.origin.getY(), layout.origin.getZ()));
				for (Resident r : end.getEntitiesOfClass(Resident.class, AABB.of(layout.box()).inflate(8))) r.setNoAi(true);
				return layout;
			}
			throw new AssertionError("no " + kind.id + " anywhere near");
		});
	}
}
