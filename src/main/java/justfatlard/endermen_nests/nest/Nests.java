package justfatlard.endermen_nests.nest;

import justfatlard.endermen_nests.EndermenNests;
import net.fabricmc.fabric.api.event.registry.RegistryAttribute;
import net.fabricmc.fabric.api.event.registry.RegistryAttributeHolder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;

/**
 * The nest structure as the game knows it.
 *
 * <p>The dens and warrens themselves, where they may go and how far apart, are datapack objects under
 * {@code data/endermen-nests-justfatlard/worldgen/}; only the codecs they are read through are code.
 */
public final class Nests {

	private Nests() {}

	public static StructureType<NestStructure> NEST;
	public static StructurePieceType NEST_PIECE;

	public static void register() {
		NEST_PIECE = Registry.register(BuiltInRegistries.STRUCTURE_PIECE, EndermenNests.id("nest"),
			(context, tag) -> new NestPiece(tag));
		NEST = Registry.register(BuiltInRegistries.STRUCTURE_TYPE, EndermenNests.id("ender_nest"), () -> NestStructure.CODEC);
		// Built from vanilla blocks, so a client never needs to know either exists.
		RegistryAttributeHolder.get(BuiltInRegistries.STRUCTURE_TYPE).addAttribute(RegistryAttribute.OPTIONAL);
		RegistryAttributeHolder.get(BuiltInRegistries.STRUCTURE_PIECE).addAttribute(RegistryAttribute.OPTIONAL);
	}
}
