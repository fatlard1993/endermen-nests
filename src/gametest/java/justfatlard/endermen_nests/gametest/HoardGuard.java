package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.List;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import net.minecraft.world.entity.monster.Enderman;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The guarded hoard, through the player's own hands: opening a stash while a resident can see you
 * sets every resident of the nest on you; in a carved pumpkin, or with none of them in sight, it
 * sets none; breaking the stash counts as opening it; and a barrel that is no nest's, or a
 * chest of the player's own in the nest, is left alone.
 */
public final class HoardGuard implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> session.onServer(server -> {
			ServerLevel level = server.overworld();
			ServerPlayer player = session.player();
			player.setGameMode(GameType.SURVIVAL);
			Stage.unharmable(player);
			BlockPos origin = player.blockPosition().offset(0, 40, 30);
			NestLayout layout = Stage.build(level, NestKind.WARREN, origin, 777L);
			List<Enderman> household = Stage.residents(level, layout);
			check(household.size() >= 4, "the warren has " + household.size() + " residents");
			BlockPos stash = layout.stashes.getFirst().pos();
			BlockPos front = stash.relative(layout.stashes.getFirst().facing());

			// Seen: every resident inside, in plain view of the stash.
			calm(household, layout.origin.above());
			stand(player, front, stash);
			use(player, level, stash);
			for (Enderman r : household) check(r.getTarget() == player, "a resident did not come for somebody raiding its hoard in plain view");

			// In a carved pumpkin.
			calm(household, layout.origin.above());
			player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));
			use(player, level, stash);
			for (Enderman r : household) check(r.getTarget() == null, "a resident saw through the pumpkin");
			player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);

			// Unseen: every resident out behind the walls, nobody with a line to the stash.
			BlockPos behind = layout.origin.relative(layout.entrance.getOpposite(), 20);
			for (BlockPos pos : BlockPos.betweenClosed(behind.offset(-3, -1, -3), behind.offset(3, -1, 3))) {
				level.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
			}
			for (BlockPos pos : BlockPos.betweenClosed(behind.offset(-4, 0, -4), behind.offset(4, 4, 4))) {
				if (Math.abs(pos.getX() - behind.getX()) == 4 || Math.abs(pos.getZ() - behind.getZ()) == 4 || pos.getY() == behind.getY() + 4) {
					level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), 3);
				}
			}
			calm(household, behind);
			use(player, level, stash);
			for (Enderman r : household) check(r.getTarget() == null, "a resident walled off out of sight still saw the raid");

			// Breaking it, seen.
			calm(household, layout.origin.above());
			player.gameMode.destroyBlock(stash);
			check(level.getBlockState(stash).isAir(), "the stash did not break");
			for (Enderman r : household) check(r.getTarget() == player, "a resident let somebody break its stash in plain view");

			// A barrel that is nobody's hoard.
			calm(household, layout.origin.above());
			BlockPos lone = origin.offset(0, 0, 60);
			level.setBlock(lone.below(), Blocks.STONE.defaultBlockState(), 3);
			level.setBlock(lone, Blocks.BARREL.defaultBlockState(), 3);
			stand(player, lone.relative(Direction.NORTH), lone);
			use(player, level, lone);
			for (Enderman r : household) check(r.getTarget() == null, "a resident took offence at a barrel that is not its hoard");

			// The player's own chest and barrel, kept in the nest itself.
			for (var own : List.of(Blocks.CHEST, Blocks.BARREL)) {
				calm(household, layout.origin.above());
				level.setBlock(front, own.defaultBlockState(), 3);
				stand(player, front.above(), front);
				use(player, level, front);
				player.gameMode.destroyBlock(front);
				for (Enderman r : household) check(r.getTarget() == null, "a resident took offence at a player's own " + own);
			}
			calm(household, layout.origin.above());
			player.setGameMode(GameType.CREATIVE);
			System.out.println("[endermen-nests test] PASSED HoardGuard");
		}));
	}

	/** Everyone back at the given spot, angry at nobody. */
	private static void calm(List<Enderman> household, BlockPos at) {
		for (Enderman r : household) {
			r.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
			r.setTarget(null);
			r.stopBeingAngry();
		}
	}

	private static void stand(ServerPlayer player, BlockPos at, BlockPos facing) {
		player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
		player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(facing));
	}

	/** A right click on the block, as the game hands one to the server. */
	private static void use(ServerPlayer player, ServerLevel level, BlockPos pos) {
		player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
			new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
		player.closeContainer();
	}
}
