package justfatlard.endermen_nests.nest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

/**
 * A nest, sat on solid ground on an outer island.
 *
 * <p>The ground is read under every column of the footprint, so a nest is never left hanging over
 * the void: each has to be land no more than {@link #MAX_DROP} below the middle. Five samples a
 * chamber let a den hang a corner out over a cliff, between them. Higher ground is fine; the chambers
 * dig into it. A warren's chambers are tried in the order they are dug, and it is dug as far as the
 * island holds it: a big flat island gets the whole colony, a small one the hall and its first few
 * rooms, and one without room for {@link #LEAST_WARREN} chambers no warren at all.
 */
public class NestStructure extends Structure {

	public static final MapCodec<NestStructure> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
			Structure.settingsCodec(instance),
			Codec.STRING.fieldOf("kind").forGetter(s -> s.kind.id)
	).apply(instance, NestStructure::new));

	/** Below this the middle is void, or the island's underside. */
	static final int MIN_FLOOR = 45;
	/** How far any part of a nest's footprint may fall away below its floor. */
	static final int MAX_DROP = 5;
	/** The fewest chambers a warren is dug with: fewer and it is a den. */
	static final int LEAST_WARREN = 3;

	private final NestKind kind;

	public NestStructure(StructureSettings settings, String kind) {
		super(settings);
		this.kind = NestKind.byId(kind);
	}

	public NestKind kind() {
		return kind;
	}

	@Override
	protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
		int x = context.chunkPos().getMiddleBlockX();
		int z = context.chunkPos().getMiddleBlockZ();
		if (!context.couldValidBiomeExistInTerrainColumn(x, z)) return Optional.empty();
		int floor = top(context, x, z);
		if (floor < MIN_FLOOR) return Optional.empty();

		long seed = context.random().nextLong();
		int depth = depth(context, x, z, floor);
		NestLayout plan = new NestLayout(kind, new BlockPos(x, floor, z), seed, Integer.MAX_VALUE, depth);
		Map<Long, Integer> tops = new HashMap<>();
		int rooms = 0;
		while (rooms < plan.chambers.size() && grounded(context, plan, rooms, floor, tops)) rooms++;
		if (rooms < (kind == NestKind.WARREN ? LEAST_WARREN : 1)) return Optional.empty();
		NestLayout layout = rooms == plan.chambers.size() ? plan : new NestLayout(kind, plan.origin, seed, rooms, depth);
		return Optional.of(new GenerationStub(layout.origin, builder -> builder.addPiece(new NestPiece(layout))));
	}

	/** Whether there is ground under every column of chamber {@code index} and the tunnel to it. */
	private static boolean grounded(GenerationContext context, NestLayout plan, int index, int floor, Map<Long, Integer> tops) {
		NestLayout.Chamber chamber = plan.chambers.get(index);
		// Out to the chamber it was dug from, the far end of its tunnel: the widest is 13 and 3 away.
		int reach = index == 0 ? chamber.radius() + 1 : chamber.radius() * 2 + 18;
		BlockPos c = chamber.center();
		for (int bx = c.getX() - reach; bx <= c.getX() + reach; bx++) {
			for (int bz = c.getZ() - reach; bz <= c.getZ() + reach; bz++) {
				if (!plan.footprint(index, bx, bz)) continue;
				int at = tops.computeIfAbsent(BlockPos.asLong(bx, 0, bz), k -> top(context, BlockPos.getX(k), BlockPos.getZ(k)));
				if (at < floor - MAX_DROP) return false;
			}
		}
		return true;
	}

	/** How far the island goes down under a floor: to its underside, the last solid block before the void. */
	private static int depth(GenerationContext context, int x, int z, int floor) {
		NoiseColumn column = context.chunkGenerator().getBaseColumn(x, z, context.heightAccessor(), context.randomState());
		for (int y = floor - 1; y > context.heightAccessor().getMinY(); y--) {
			// Null is the dimension's default block, end stone: the column is only air where it is void.
			BlockState state = column.getBlock(y);
			if (state != null && state.isAir()) return floor - y - 1;
		}
		return 0;
	}

	private static int top(GenerationContext context, int x, int z) {
		return context.chunkGenerator().getFirstOccupiedHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG,
			context.heightAccessor(), context.randomState());
	}

	@Override
	public StructureType<?> type() {
		return Nests.NEST;
	}
}
