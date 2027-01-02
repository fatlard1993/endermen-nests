package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.adoption.Tier;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.pandorical.gametest.Smoke;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** A den in the End with one of its endermen up and about, a pad in front of it, and the player on the pad. */
final class Den {

	/** Clear of the islands, and of the dragon's. */
	private static final BlockPos SITE = new BlockPos(3000, 150, 3000);

	final Smoke.Session session;
	NestLayout nest;
	Enderman resident;
	BlockPos pad;

	Den(Smoke.Session session) {
		this.session = session;
		Stage.noSpawning(session);
		Keeper.useTripInterval(Integer.MAX_VALUE / 2);
		Keeper.useBreedInterval(Integer.MAX_VALUE / 2);
		Keeper.useMoveOutChance(Integer.MAX_VALUE);
		// What is put on land that is not running yet is a stray copy once it is.
		hold(true);
		check(until(1200, () -> Stage.running(session.player().level().getServer().getLevel(Level.END), SITE, 32)), "the End the den goes in never started running");
		session.onServer(server -> {
			ServerLevel end = server.getLevel(Level.END);
			nest = Stage.build(end, NestKind.DEN, SITE, 31337L);
			pad = nest.origin.relative(nest.entrance, nest.hall() + 5).above();
			for (BlockPos pos : BlockPos.betweenClosed(pad.offset(-7, -1, -7), pad.offset(7, -1, 7))) {
				if (end.getBlockState(pos).isAir()) end.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
			}
			List<Enderman> household = Stage.residents(end, nest);
			resident = household.getFirst();
			for (Enderman other : household) if (other != resident) other.setNoAi(true);
			for (Enderman young : Stage.babies(end, nest)) young.setNoAi(true);
			Stage.unharmable(session.player());
			ready();
		});
		session.waitTicks(20);
		// The player keeps it from here, so that it can unload when they leave.
		hold(false);
		session.waitTicks(20);
		check(until(1200, () -> Stage.running(end(), SITE, 32)), "the den's land stopped running with the player in it");
	}

	private void hold(boolean held) {
		session.onServer(server -> {
			for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) server.getLevel(Level.END).setChunkForced((SITE.getX() >> 4) + x, (SITE.getZ() >> 4) + z, held);
		});
	}

	static void done() {
		Keeper.useTripInterval(Keeper.TRIP_INTERVAL);
		Keeper.useBreedInterval(Keeper.BREED_INTERVAL);
		Keeper.useMoveOutChance(Keeper.MOVE_OUT_CHANCE);
	}

	ServerLevel end() {
		return (ServerLevel) resident.level();
	}

	ServerPlayer player() {
		return session.player();
	}

	Adoptions adoptions() {
		return Adoptions.of(end());
	}

	/** Everybody in place, calm and empty-handed, with nothing lying about. */
	void ready() {
		resident.setTarget(null);
		resident.stopBeingAngry();
		resident.setCarriedBlock(null);
		resident.getNavigation().stop();
		resident.snapTo(pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5, 0F, 0F);
		playerTo(pad.relative(nest.entrance, 6));
		player().getInventory().clearContent();
		for (ItemEntity item : lying()) item.discard();
	}

	void playerTo(BlockPos at) {
		player().teleportTo(end(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Set.of(), 0F, 0F, true);
	}

	/** What the nest makes of somebody from here on, by days of dealing and living there. */
	void befriend(UUID who, Tier tier) {
		Adoptions adoptions = adoptions();
		adoptions.ended(nest.origin, who);
		int days = switch (tier) {
			case STRANGER -> 0;
			case KNOWN -> 2;
			case NEIGHBOUR -> 4;
			case FAMILY -> 9;
		};
		for (int day = 1000; day < 1000 + days; day++) {
			adoptions.dealt(nest, who, true, day);
			adoptions.dealt(nest, who, true, day);
			adoptions.near(nest.origin, who, 24000, day);
		}
		check(adoptions.tier(nest.origin, who) == tier, days + " days of dealing and living there made a " + adoptions.tier(nest.origin, who) + ", not " + tier);
	}

	/** An anchor of the nest's in its main chamber, as if {@code giver} had given it. */
	BlockPos plant(UUID giver, int charge) {
		BlockPos at = nest.origin.above();
		end().setBlock(at, Blocks.AIR.defaultBlockState(), 3);
		end().setBlock(at, Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, charge), 3);
		adoptions().placed(nest, new Adoptions.Anchor(at, named(1), giver));
		return at;
	}

	static ItemStack named(int count) {
		ItemStack stack = new ItemStack(Items.RESPAWN_ANCHOR, count);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Home"));
		return stack;
	}

	ItemEntity throwIn(ItemStack stack) {
		BlockPos at = resident.blockPosition().relative(nest.entrance, 2);
		ItemEntity item = new ItemEntity(end(), at.getX() + 0.5, at.getY() + 0.2, at.getZ() + 0.5, stack, 0, 0, 0);
		item.setThrower(player());
		item.setPickUpDelay(40);
		end().addFreshEntity(item);
		return item;
	}

	List<ItemEntity> lying() {
		return end().getEntitiesOfClass(ItemEntity.class, new AABB(nest.origin).inflate(64), ItemEntity::isAlive);
	}

	/** How many named anchors there are as items, lying about or in the player's hands: what was given, given back. */
	int givenBack() {
		int count = 0;
		for (ItemEntity item : lying()) if (ItemStack.isSameItemSameComponents(item.getItem(), named(1))) count += item.getItem().getCount();
		Inventory hands = player().getInventory();
		for (int i = 0; i < hands.getContainerSize(); i++) {
			if (ItemStack.isSameItemSameComponents(hands.getItem(i), named(1))) count += hands.getItem(i).getCount();
		}
		return count;
	}

	/** Everything the player holds or that lies about and is no named anchor. */
	List<String> otherThings() {
		List<String> things = new java.util.ArrayList<>();
		for (ItemEntity item : lying()) if (!ItemStack.isSameItemSameComponents(item.getItem(), named(1))) things.add(item.getItem().toString());
		Inventory hands = player().getInventory();
		for (int i = 0; i < hands.getContainerSize(); i++) {
			ItemStack stack = hands.getItem(i);
			if (!stack.isEmpty() && !ItemStack.isSameItemSameComponents(stack, named(1))) things.add(stack.toString());
		}
		return things;
	}

	/** Every respawn anchor standing in the nest or on the pad. */
	List<BlockPos> standing() {
		List<BlockPos> found = new java.util.ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(nest.origin.offset(-20, -2, -20), nest.origin.offset(20, 12, 20))) {
			if (end().getBlockState(pos).is(Blocks.RESPAWN_ANCHOR)) found.add(pos.immutable());
		}
		return found;
	}

	static int charge(BlockState state) {
		return state.is(Blocks.RESPAWN_ANCHOR) ? state.getValue(RespawnAnchorBlock.CHARGE) : -1;
	}

	/** A right click on a block with whatever is in the player's hand. */
	void use(BlockPos pos) {
		ServerPlayer player = player();
		player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
			new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
		player.closeContainer();
	}

	void stareAt(Enderman enderman) {
		player().lookAt(EntityAnchorArgument.Anchor.EYES, enderman.getEyePosition());
	}

	/** Waits for something to come true on the server, looking every few ticks. */
	boolean until(int ticks, java.util.function.BooleanSupplier what) {
		boolean[] so = new boolean[1];
		for (int t = 0; t < ticks && !so[0]; t += 5) {
			session.waitTicks(5);
			session.onServer(server -> so[0] = what.getAsBoolean());
		}
		return so[0];
	}

	String whereabouts() {
		return "the resident is at " + resident.blockPosition() + (resident.isAlive() ? "" : ", dead,") + " holding " + resident.getCarriedBlock()
			+ ", after " + resident.getTarget() + "; the nest at " + nest.origin + ", the player at " + player().blockPosition()
			+ "; anchors standing " + standing() + ", given back " + givenBack() + "; also about: " + otherThings();
	}
}
