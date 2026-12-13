package justfatlard.endermen_nests.nest;

import justfatlard.endermen_nests.EndermenNests;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;

/** The two kinds of nest: a den of one chamber, and the rarer warren, a colony of them. */
public enum NestKind {
	/** One mound of one chamber, small and tall to a hall: one stash barrel, two to four residents. */
	DEN("den"),
	/** A colony: a hall and rooms dug off it and off each other, a resident in each and a barrel in some. */
	WARREN("warren");

	public final String id;

	NestKind(String id) {
		this.id = id;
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
