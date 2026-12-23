package justfatlard.endermen_nests.adoption;

import justfatlard.pandorical.api.PandoricalApi;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.portal.TeleportTransition.PostTeleportTransition;
import net.minecraft.world.level.storage.LevelData.RespawnData;
import org.jspecify.annotations.Nullable;

/** Who a nest's own respawn anchor works for, in use and at a respawn. */
public final class NestAnchor {

	private NestAnchor() {}

	/** Ticks between counts of who is living near a nest. */
	private static final int COUNT = 100;

	public static void register() {
		PandoricalApi.commandHelp().describe("/nest trust", "Be a stranger, known, a neighbour or family to the endermen's nest you are at");
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> NestCommand.register(dispatcher));
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!(level instanceof ServerLevel server) || player.isSpectator() || building(player)) return InteractionResult.PASS;
			BlockPos pos = hit.getBlockPos();
			if (!level.getBlockState(pos).is(Blocks.RESPAWN_ANCHOR)) return InteractionResult.PASS;
			if (!Adoptions.of(server).denies(pos, player.getUUID())) return InteractionResult.PASS;
			// Their client has already spent the glowstone they held.
			player.inventoryMenu.sendAllDataToRemote();
			return InteractionResult.CONSUME;
		});
		ServerTickEvents.END_LEVEL_TICK.register(level -> {
			if (level.getGameTime() % COUNT == 0) Adoptions.of(level).passTime(level, COUNT);
		});
	}

	/** Sneaking with something in hand, which the game takes as setting it against a block and not using the block. */
	private static boolean building(Player player) {
		return player.isSecondaryUseActive() && !(player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty());
	}

	/**
	 * Where a player whose spawn is a nest's anchor goes in place of it, or null to leave it to the
	 * game. Somebody the nest does not call family is told their anchor is gone, and it keeps its
	 * charge. And somebody only leaving the End leaves it: the game sends whoever takes
	 * the exit portal to their own spawn, which would be straight back in.
	 */
	public static @Nullable TeleportTransition elsewhere(ServerPlayer player, boolean died, PostTeleportTransition then) {
		ServerPlayer.RespawnConfig config = player.getRespawnConfig();
		if (config == null) return null;
		RespawnData spawn = config.respawnData();
		ServerLevel level = player.level().getServer().getLevel(spawn.dimension());
		if (level == null || !Adoptions.of(level).isNestAnchor(spawn.pos())) return null;
		if (!died) return TeleportTransition.createDefault(player, then);
		return Adoptions.of(level).denies(spawn.pos(), player.getUUID()) ? TeleportTransition.missingRespawnBlock(player, then) : null;
	}
}
