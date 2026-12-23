package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.commands.CommandSourceStack;

/** An op can take any standing with the nest they are at, and with no other; nobody else can. */
public final class TrustByCommand implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);
			session.onServer(server -> {
				for (Tier tier : new Tier[] {Tier.KNOWN, Tier.FAMILY, Tier.NEIGHBOUR, Tier.STRANGER}) {
					type(den, tier, true);
					check(tier(den) == tier, "/nest trust for a " + tier + " made a " + tier(den));
				}
				type(den, Tier.FAMILY, false);
				check(tier(den) == Tier.STRANGER, "somebody who is no op made themselves a " + tier(den));
				den.playerTo(den.nest.origin.relative(den.nest.entrance, 400));
				type(den, Tier.FAMILY, true);
				check(tier(den) == Tier.STRANGER, "/nest trust far from any nest made a " + tier(den));
			});
			Den.done();
		});
	}

	private static Tier tier(Den den) {
		return den.adoptions().tier(den.nest.origin, den.player().getUUID());
	}

	private static void type(Den den, Tier tier, boolean op) {
		var server = den.end().getServer();
		CommandSourceStack source = op ? server.createCommandSourceStack().withEntity(den.player()) : den.player().createCommandSourceStack();
		server.getCommands().performPrefixedCommand(source, "nest trust " + tier.name().toLowerCase(java.util.Locale.ROOT));
	}
}
