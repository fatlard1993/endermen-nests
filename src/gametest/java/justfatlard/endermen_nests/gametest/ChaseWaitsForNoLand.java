package justfatlard.endermen_nests.gametest;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.chase.Trail;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The trail an enderman leaves over land nobody has been to, and a nest's anchor on land still on its way, are no reason for the server to stop and make it. */
public final class ChaseWaitsForNoLand implements FabricClientGameTest {
	private static int places;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!"full".equals(System.getProperty("pandorical.test.level", "smoke"))) return;
		places = 0;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			world.getServer().runOnServer(s -> {
				ServerLevel level = s.overworld();
				BlockPos at = asked(level, true);
				// From somebody's feet on the last of the made land, on over the rest.
				BlockPos last = at.west(2);
				level.setBlock(last.below(), Blocks.STONE.defaultBlockState(), 18);
				int motes = Trail.path(level, Vec3.atBottomCenterOf(last), Vec3.atBottomCenterOf(at.east(20))).size();
				check(level, at, "a trail");
				if (motes > 3) throw new AssertionError("a trail was laid over land nobody has seen");

				at = asked(level, false);
				Adoptions adoptions = Adoptions.of(level);
				BlockPos home = at.above(9);
				nests(adoptions).put(home, nest(home, new Adoptions.Anchor(at, ItemStack.EMPTY, UUID.randomUUID())));
				try {
					boolean kept = adoptions.anchor(level, home) != null;
					check(level, at, "a nest's anchor");
					if (!kept) throw new AssertionError("an anchor nobody could see was forgotten");
				} finally {
					nests(adoptions).remove(home);
				}
			});
			context.waitTicks(10);
		}
		if (places != 2) throw new AssertionError("only " + places + " of 2 were tried");
		System.out.println("[endermen-nests test] PASSED ChaseWaitsForNoLand");
	}

	@SuppressWarnings("unchecked")
	private static Map<BlockPos, Object> nests(Adoptions adoptions) {
		try {
			Field field = Adoptions.class.getDeclaredField("nests");
			field.setAccessible(true);
			return (Map<BlockPos, Object>) field.get(adoptions);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	private static Object nest(BlockPos home, Adoptions.Anchor anchor) {
		try {
			Constructor<?> make = Class.forName("justfatlard.endermen_nests.adoption.Adoptions$Nest").getDeclaredConstructors()[0];
			make.setAccessible(true);
			return make.newInstance(home, 8, Map.of(), Optional.of(anchor));
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	/** The first block, seen from the west, of land asked for and not made; at an edge, the land west of it is made. */
	private static BlockPos asked(ServerLevel level, boolean edge) {
		BlockPos at = new BlockPos(100_000 + 1600 * ++places, 120, 8);
		if (edge) level.getChunk(at.west());
		level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(at), 2);
		level.getChunkSource().tick(() -> false, false);
		if (!level.isLoaded(at) || made(level, at)) throw new AssertionError("the land at " + at + " is not on its way, so this shows nothing");
		return at;
	}

	private static void check(ServerLevel level, BlockPos unmade, String who) {
		if (made(level, unmade)) throw new AssertionError(who + " stopped the server to make the land");
	}

	private static boolean made(ServerLevel level, BlockPos at) {
		return level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null;
	}
}
