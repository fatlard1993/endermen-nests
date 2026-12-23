package justfatlard.endermen_nests;

import justfatlard.endermen_nests.adoption.NestAnchor;
import justfatlard.endermen_nests.chase.Chases;
import justfatlard.endermen_nests.nest.HoardWatch;
import justfatlard.endermen_nests.nest.Nests;
import justfatlard.endermen_nests.resident.Nesting;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Endermen carry what they take home: nests of stolen blocks on the outer End islands, each with
 * its residents and the hoard they guard, and a trade for whoever comes in a carved pumpkin. In the Overworld, one
 * given an eye of ender leads the way to a stronghold.
 */
public class EndermenNests implements ModInitializer {

	public static final String MOD_ID = "endermen-nests-justfatlard";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		Nesting.register();
		Nests.register();
		HoardWatch.register();
		NestAnchor.register();
		Chases.register();
	}
}
