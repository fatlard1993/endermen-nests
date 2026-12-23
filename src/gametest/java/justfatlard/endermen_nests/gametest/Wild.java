package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import justfatlard.endermen_nests.chase.Chase;
import justfatlard.endermen_nests.chase.Chases;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

/** Open flat country by night, a plain enderman in it, and a player with their eyes on the ground. */
final class Wild {

	final ClientGameTestContext context;
	final TestSingleplayerContext world;
	/** Where the player starts, and the enderman is five blocks east of. */
	BlockPos start;
	Enderman enderman;

	Wild(ClientGameTestContext context, TestSingleplayerContext world) {
		this.context = context;
		this.world = world;
		world.getConnection().waitForChunksDownload();
		onServer(server -> {
			GameRules rules = level().getGameRules();
			rules.set(GameRules.ADVANCE_TIME, false, server);
			rules.set(GameRules.ADVANCE_WEATHER, false, server);
			rules.set(GameRules.SPAWN_MOBS, false, server);
		});
		command("weather clear");
		time("midnight", false);
		Chase.useBreaks(0);
		onServer(server -> start = player().blockPosition());
	}

	static void done() {
		Chase.useBreaks(Chase.BREAKS);
		Chase.usePatience(Chase.PATIENCE);
		Chase.useSearch(null);
	}

	void onServer(Consumer<MinecraftServer> what) {
		world.getServer().runOnServer(what::accept);
	}

	/** Checked, since a command that is refused only says so in chat. */
	void time(String time, boolean bright) {
		command("time set " + time);
		context.waitTicks(2);
		onServer(server -> check(level().isBrightOutside() == bright, "it is " + (bright ? "not day" : "not night") + " after /time set " + time));
	}

	/** From the server's console: the test player has no permission for commands. */
	void command(String command) {
		world.getServer().runCommand(command);
	}

	ServerPlayer player() {
		return world.getConnection().getServerPlayer();
	}

	ServerLevel level() {
		return world.getConnection().getServerLevel();
	}

	/** Nobody and nothing about but one plain enderman, calm, and the player beside it. */
	void ready() {
		onServer(server -> {
			for (Enderman other : level().getEntitiesOfClass(Enderman.class, about())) other.discard();
			for (ItemEntity item : lying()) item.discard();
			Stage.unharmable(player());
			player().getInventory().clearContent();
			playerTo(start);
			enderman = spawn(start.east(5));
		});
		context.waitTicks(5);
	}

	Enderman spawn(BlockPos at) {
		Enderman spawned = EntityTypes.ENDERMAN.create(level(), EntitySpawnReason.COMMAND);
		spawned.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
		level().addFreshEntity(spawned);
		return spawned;
	}

	/** To a spot, eyes on the ground. */
	void playerTo(BlockPos at) {
		player().teleportTo(level(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Set.of(), 0F, 90F, true);
	}

	AABB about() {
		return new AABB(start).inflate(250);
	}

	static ItemStack eyes(int count) {
		ItemStack stack = new ItemStack(Items.ENDER_EYE, count);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Seer"));
		return stack;
	}

	ItemEntity throwEyes(int count) {
		return lay(eyes(count), start.east(3), player());
	}

	ItemEntity lay(ItemStack stack, BlockPos at, ServerPlayer from) {
		ItemEntity item = new ItemEntity(level(), at.getX() + 0.5, at.getY() + 0.2, at.getZ() + 0.5, stack, 0, 0, 0);
		if (from != null) item.setThrower(from);
		item.setNeverPickUp();
		level().addFreshEntity(item);
		return item;
	}

	List<ItemEntity> lying() {
		return level().getEntitiesOfClass(ItemEntity.class, about(), ItemEntity::isAlive);
	}

	/** The eyes thrown that are still about, on the ground or in the player's hands, names and all. */
	int eyesAbout() {
		int count = 0;
		for (ItemEntity item : lying()) if (ItemStack.isSameItemSameComponents(item.getItem(), eyes(1))) count += item.getItem().getCount();
		Inventory hands = player().getInventory();
		for (int i = 0; i < hands.getContainerSize(); i++) {
			if (ItemStack.isSameItemSameComponents(hands.getItem(i), eyes(1))) count += hands.getItem(i).getCount();
		}
		return count;
	}

	Chase chase() {
		return Chases.of(enderman);
	}

	boolean leading() {
		return chase() != null && chase().isLeading();
	}

	/** One eye thrown and taken, and the enderman off on its first hop toward {@code target}. */
	void setOff(BlockPos target) {
		Chase.useSearch((level, at) -> target);
		ready();
		onServer(server -> throwEyes(1));
		check(until(200, () -> chase() != null && chase().hops() == 1), "an enderman given an eye never set off; " + whereabouts());
	}

	static double across(BlockPos a, BlockPos b) {
		return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
	}

	boolean until(int ticks, BooleanSupplier what) {
		boolean[] so = new boolean[1];
		for (int t = 0; t < ticks && !so[0]; t += 2) {
			context.waitTicks(2);
			onServer(server -> so[0] = what.getAsBoolean());
		}
		return so[0];
	}

	/** From either thread: a check on the test's own reads it with the rest of what went wrong. */
	String whereabouts() {
		String[] said = new String[1];
		if (Thread.currentThread().getName().equals("Server thread")) return about(chase());
		onServer(server -> said[0] = about(chase()));
		return said[0];
	}

	private String about(Chase chase) {
		return "the enderman is at " + enderman.blockPosition() + (enderman.isRemoved() ? ", removed (" + enderman.getRemovalReason() + ")" : "")
			+ ", after " + enderman.getTarget() + ", " + (chase == null ? "on no chase" : "leading " + chase.isLeading() + ", sinking " + chase.isSinking()
			+ ", kept " + chase.isKept() + ", " + chase.hops() + " hops, to " + chase.target())
			+ "; the player at " + player().blockPosition() + " from " + start + "; eyes about " + eyesAbout();
	}
}
