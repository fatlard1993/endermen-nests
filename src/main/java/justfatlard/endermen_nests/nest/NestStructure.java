package justfatlard.endermen_nests.nest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureType;

/**
 * A nest, sat on solid ground on an outer island.
 *
 * <p>The ground is read under every column of the footprint, so a nest is never left hanging over
 * the void: each has to be land no more than {@link #MAX_DROP} below the middle. Five samples a
 * chamber let a den hang a corner out over a cliff, between them. Higher ground is fine; the chambers dig into it.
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
		NestLayout layout = new NestLayout(kind, new BlockPos(x, floor, z), seed);
		BoundingBox box = layout.box();
		for (int bx = box.minX(); bx <= box.maxX(); bx++) {
			for (int bz = box.minZ(); bz <= box.maxZ(); bz++) {
				if (layout.footprint(bx, bz) && top(context, bx, bz) < floor - MAX_DROP) return Optional.empty();
			}
		}
		return Optional.of(new GenerationStub(layout.origin, builder -> builder.addPiece(new NestPiece(layout))));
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
