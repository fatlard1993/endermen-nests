package justfatlard.endermen_nests.adoption;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Locale;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Nesting;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** {@code /nest trust}: an op's standing with the nest they are at, without the days it takes. */
final class NestCommand {

	private NestCommand() {}

	static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		LiteralArgumentBuilder<CommandSourceStack> trust = Commands.literal("trust");
		for (Tier tier : Tier.values()) {
			trust.then(Commands.literal(name(tier)).executes(context -> trust(context.getSource(), tier)));
		}
		dispatcher.register(Commands.literal("nest")
			.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
			.then(trust));
	}

	private static String name(Tier tier) {
		return tier.name().toLowerCase(Locale.ROOT);
	}

	private static int trust(CommandSourceStack source, Tier tier) throws CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();
		ServerLevel level = player.level();
		NestLayout nest = Nesting.nestNear(level, player.position());
		if (nest == null) {
			source.sendFailure(Component.literal("There is no nest here with an enderman at home."));
			return 0;
		}
		Adoptions adoptions = Adoptions.of(level);
		Tier before = adoptions.tier(nest.origin, player.getUUID());
		adoptions.set(nest, player.getUUID(), tier);
		source.sendSuccess(() -> Component.literal("The nest at " + nest.origin.toShortString() + " takes you for " + name(tier)
			+ " now. Before, it was " + name(before) + "."), true);
		return 1;
	}
}
