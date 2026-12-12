package justfatlard.endermen_nests.nest;

import justfatlard.endermen_nests.EndermenNests;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;

/** The two sizes of nest: a den of one chamber, and the rarer warren of several. */
public enum NestKind {
	/** One mound: a single chamber, one stash barrel, two or three residents. */
	DEN("den", 4, 4),
	/** A big mound with two or three side chambers dug off it, a barrel in each, and a resident in each. */
	WARREN("warren", 5, 5);

	public final String id;
	/** The main chamber's reach from its centre, across and up. */
	public final int radius;
	public final int height;

	NestKind(String id, int radius, int height) {
		this.id = id;
		this.radius = radius;
		this.height = height;
	}

	public static final ResourceKey<LootTable> DEN_HOARD = loot("den_hoard");
	public static final ResourceKey<LootTable> WARREN_HOARD = loot("warren_hoard");

	private static ResourceKey<LootTable> loot(String path) {
		return ResourceKey.create(Registries.LOOT_TABLE, EndermenNests.id("chests/" + path));
	}

	public static NestKind byId(String id) {
		for (NestKind kind : values()) {
			if (kind.id.equals(id)) return kind;
		}
		return DEN;
	}
}
