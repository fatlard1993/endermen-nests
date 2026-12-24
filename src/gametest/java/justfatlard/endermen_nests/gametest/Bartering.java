package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper.Offer;
import justfatlard.endermen_nests.resident.Household;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Bartering, piglin fashion, by what endermen could carry: a block one could have picked up itself
 * is taken for the nest and nothing given back; a plain block it never could is taken and paid for;
 * anything with something inside it, in parts, or not a whole block, and TNT, is thrown straight back
 * as it came. What is not a block, what nobody threw, and what is thrown by somebody it is after are
 * left lying.
 */
public final class Bartering implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			judging();
			Stage.night(session);
			Stage.noSpawning(session);
			// No trips: one off stealing is gone for seconds, and from a floating island lands far below.
			Keeper.useTripInterval(Integer.MAX_VALUE / 2);
			Enderman[] resident = new Enderman[1];
			ItemEntity[] thrown = new ItemEntity[2];
			AABB[] around = new AABB[1];
			NestLayout[] nest = new NestLayout[1];
			ItemStack[] chest = new ItemStack[1];

			session.onServer(server -> {
				ServerLevel level = server.overworld();
				ServerPlayer player = session.player();
				player.setGameMode(GameType.SURVIVAL);
				player.getAbilities().invulnerable = true;
				NestLayout layout = Stage.build(level, NestKind.DEN, player.blockPosition().offset(0, 40, -30), 31337L);
				nest[0] = layout;
				List<Enderman> household = Stage.residents(level, layout);
				resident[0] = household.getFirst();
				for (Enderman other : household) if (other != resident[0]) other.setNoAi(true);
				BlockPos spot = layout.origin.relative(layout.entrance, layout.hall() + 3).above();
				for (BlockPos pos : BlockPos.betweenClosed(spot.offset(-4, -1, -4), spot.offset(4, -1, 4))) {
					level.setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
				}
				resident[0].snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0F, 0F);
				player.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 6.5);
				// It pays, and throws back what it refuses, toward whoever threw it: anywhere between the two.
				around[0] = new AABB(Vec3.atCenterOf(spot), player.position()).inflate(16);

				// Not a block, and a block nobody threw.
				thrown[0] = drop(level, spot.relative(Direction.EAST, 2), new ItemStack(Items.APPLE, 3), player);
				thrown[1] = drop(level, spot.relative(Direction.WEST, 2), new ItemStack(Items.COBBLESTONE, 3), null);
			});
			session.waitTicks(100);
			session.onServer(server -> {
				check(thrown[0].isAlive() && thrown[0].getItem().getCount() == 3, "a resident took an apple");
				check(thrown[1].isAlive() && thrown[1].getItem().getCount() == 3, "a resident took cobblestone nobody threw");
				thrown[0].discard();
				thrown[1].discard();
			});

			// One it could have carried: kept for the nest, nothing back.
			give(session, resident, thrown, new ItemStack(Items.GRASS_BLOCK, 3));
			session.waitTicks(40);
			session.onServer(server -> {
				check(Stage.keeper(resident[0]).isExamining() && resident[0].getCarriedBlock() != null
					&& resident[0].getCarriedBlock().is(Blocks.GRASS_BLOCK), "a resident did not take the grass: holding " + resident[0].getCarriedBlock() + "; "
					+ whereabouts(server.overworld(), resident[0]) + ", placing " + Stage.keeper(resident[0]).placing()
					+ ", away " + Stage.keeper(resident[0]).isAway());
				check(thrown[0].getItem().getCount() == 2, "a resident took " + (3 - thrown[0].getItem().getCount()) + " of three grass blocks, not one");
				// The rest of the stack, and out of the player's hands if they stood near enough to have it back already: it is not pay.
				thrown[0].discard();
				session.player().getInventory().clearContent();
			});
			session.waitTicks(Keeper.EXAMINE + 20);
			session.onServer(server -> {
				List<ItemStack> paid = paidOut(server.overworld(), around[0], resident[0], session.player());
				check(paid.isEmpty(), "a resident paid " + paid + " for grass it could have picked up itself; "
					+ whereabouts(server.overworld(), resident[0]) + "; the player is at " + session.player().blockPosition());
			});

			// Busy setting the grass on its walls, it takes nothing else; the cobblestone waits until it is done.
			boolean[] walling = {true};
			for (int t = 0; t < 400 && walling[0]; t += 10) {
				session.waitTicks(10);
				session.onServer(server -> walling[0] = Stage.keeper(resident[0]).placing() != null);
			}

			// One it never could: taken, and paid for. A single one, so it has no second to come back for;
			// the grass showed it takes one off a stack.
			give(session, resident, thrown, new ItemStack(Items.COBBLESTONE));
			takes(session, resident[0], Blocks.COBBLESTONE, "a resident");
			session.waitTicks(Keeper.EXAMINE + 20);
			session.onServer(server -> {
				check(!thrown[0].isAlive(), "a resident left the cobblestone lying");
				List<ItemStack> paid = paidOut(server.overworld(), around[0], resident[0], session.player());
				check(!paid.isEmpty(), "a resident took cobblestone and paid nothing; " + whereabouts(server.overworld(), resident[0]));
				for (ItemEntity lying : lyingPaid(server.overworld(), around[0], resident[0])) {
					check(!Stage.keeper(resident[0]).wants(lying), "a resident would take back what it paid with");
				}
				check(resident[0].getCarriedBlock() == null || !resident[0].getCarriedBlock().is(Blocks.COBBLESTONE),
					"a resident is still holding the cobblestone it paid for");
				thrown[0].discard();
			});

			// One it covets: paid for, and set in the middle of its nest.
			give(session, resident, thrown, new ItemStack(Items.AMETHYST_BLOCK));
			session.waitTicks(40 + Keeper.EXAMINE + 20);
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				check(!thrown[0].isAlive(), "a resident left an amethyst block lying");
				List<ItemStack> paid = paidOut(level, around[0], resident[0], session.player());
				check(!paid.isEmpty(), "a resident took an amethyst block and paid nothing; " + whereabouts(level, resident[0]));
				boolean kept = resident[0].getCarriedBlock() != null && resident[0].getCarriedBlock().is(Blocks.AMETHYST_BLOCK);
				for (BlockPos pos : BlockPos.betweenClosed(nest[0].origin.offset(-1, 1, -1), nest[0].origin.offset(1, Keeper.TREASURE_HEIGHT, 1))) {
					kept |= level.getBlockState(pos).is(Blocks.AMETHYST_BLOCK);
				}
				check(kept, "a resident paid for an amethyst block and did not keep it, nor set it in the middle of its nest");
			});

			// Busy setting the amethyst down, it takes nothing else; the chest waits until it is done.
			boolean[] placing = {true};
			for (int t = 0; t < 400 && placing[0]; t += 10) {
				session.waitTicks(10);
				session.onServer(server -> placing[0] = Stage.keeper(resident[0]).placing() != null);
			}

			// One it cannot get to, nearest, sealed in a block of End stone too wide to reach into from
			// beside it and too tall from on top: given up on, and the next one taken. In a pen, so in
			// the time it spends trying it cannot wander off the edge of the island.
			ItemEntity[] sealed = new ItemEntity[1];
			BlockPos[] pen = new BlockPos[1];
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				session.player().getInventory().clearContent();
				BlockPos middle = nest[0].origin.relative(nest[0].entrance, nest[0].hall() + 3).above();
				pen[0] = middle;
				for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-7, -1, -7), middle.offset(7, 3, 7))) {
					boolean wall = Math.abs(pos.getX() - middle.getX()) == 7 || Math.abs(pos.getZ() - middle.getZ()) == 7;
					level.setBlock(pos, pos.getY() < middle.getY() || wall ? Blocks.END_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
				}
				resident[0].snapTo(middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5, 0F, 0F);
				resident[0].setCarriedBlock(null);
				BlockPos cell = middle.relative(Direction.EAST, 4);
				for (BlockPos pos : BlockPos.betweenClosed(cell.offset(-2, 0, -2), cell.offset(2, 3, 2))) {
					level.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
				}
				level.setBlock(cell, Blocks.AIR.defaultBlockState(), 3);
				sealed[0] = drop(level, cell, new ItemStack(Items.STONE), session.player());
				thrown[0] = drop(level, middle.relative(Direction.WEST, 6), new ItemStack(Items.COBBLESTONE), session.player());
			});
			session.waitTicks(2 * Keeper.OFFERING_TRIES + 60 + Keeper.EXAMINE + 40);
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				check(sealed[0].isAlive(), "a resident got to a block sealed in End stone");
				check(!thrown[0].isAlive(), "a resident stuck on a block it cannot get to left the next one lying; "
					+ whereabouts(level, resident[0]));
				sealed[0].discard();
				thrown[0].discard();
				for (BlockPos pos : BlockPos.betweenClosed(pen[0].offset(-7, 0, -7), pen[0].offset(7, 3, 7))) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
				}
				resident[0].snapTo(pen[0].getX() + 0.5, pen[0].getY(), pen[0].getZ() + 0.5, 0F, 0F);
				resident[0].setCarriedBlock(null);
			});

			// A chest, named: thrown straight back, whole and as it came.
			chest[0] = new ItemStack(Items.CHEST, 2);
			chest[0].set(DataComponents.CUSTOM_NAME, Component.literal("Granny's things"));
			give(session, resident, thrown, chest[0].copy());
			session.waitTicks(60);
			session.onServer(server -> {
				check(resident[0].getCarriedBlock() == null || !resident[0].getCarriedBlock().is(Blocks.CHEST), "a resident is holding a chest");
				// Back on the ground from the resident, or already in the hands of whoever threw it.
				List<ItemEntity> back = server.overworld().getEntitiesOfClass(ItemEntity.class, around[0],
					item -> item.isAlive() && ItemStack.matches(item.getItem(), chest[0]));
				Inventory hands = session.player().getInventory();
				boolean caught = false;
				for (int i = 0; i < hands.getContainerSize(); i++) caught |= ItemStack.matches(hands.getItem(i), chest[0]);
				boolean thrownBack = back.size() == 1 && back.getFirst().getOwner() == resident[0];
				if (thrownBack == caught) {
					List<String> chests = server.overworld().getEntitiesOfClass(ItemEntity.class, resident[0].getBoundingBox().inflate(96),
						item -> item.getItem().is(Items.CHEST)).stream()
						.map(item -> item.getItem() + " from " + item.getOwner() + " at " + item.blockPosition()).toList();
					check(false, "a thrown chest did not come back from the resident whole: " + back + "; chests about: " + chests
						+ "; the player holds " + session.player().getInventory().countItem(Items.CHEST)
						+ "; the resident is at " + resident[0].blockPosition() + " holding " + resident[0].getCarriedBlock()
						+ ", examining " + Stage.keeper(resident[0]).isExamining() + ", thrown at " + thrown[0].blockPosition()
						+ (thrown[0].isAlive() ? "" : " and gone"));
				}
				for (ItemEntity item : back) item.discard();
				hands.clearContent();
			});

			// Somebody it is after: their cobblestone is left lying.
			// An invulnerable player is never anybody's enemy, so this one has to be merely unharmable.
			session.onServer(server -> {
				Stage.unharmable(session.player());
				Stage.keeper(resident[0]).angerAt(session.player());
			});
			give(session, resident, thrown, new ItemStack(Items.COBBLESTONE, 3));
			session.onServer(server -> {
				check(!Stage.keeper(resident[0]).wants(thrown[0]), "a resident would take a block from somebody it is after");
				resident[0].setTarget(null);
				resident[0].stopBeingAngry();
				thrown[0].discard();
			});

			// A plain enderman near the nest deals for it as a resident would, joins nothing, and goes on its way.
			Enderman[] passer = new Enderman[1];
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				ServerPlayer player = session.player();
				player.setGameMode(GameType.SURVIVAL);
				player.removeAllEffects();
				player.getAbilities().invulnerable = true;
				for (Enderman other : Stage.residents(level, nest[0])) other.setNoAi(true);
				// On the pad in front of the nest, wherever the resident has got to: off its edge is a long fall.
				BlockPos at = nest[0].origin.relative(nest[0].entrance, nest[0].hall() + 3).above().relative(Direction.EAST, 2);
				passer[0] = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.COMMAND);
				passer[0].snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
				level.addFreshEntity(passer[0]);
				check(Nesting.keeper(passer[0]) == null, "a plain enderman came with a keeper");
				player.getInventory().clearContent();
				thrown[0] = drop(level, at.relative(Direction.SOUTH, 2), new ItemStack(Items.COBBLESTONE), player);
			});
			takes(session, passer[0], Blocks.COBBLESTONE, "a plain enderman by the nest");
			session.waitTicks(Keeper.EXAMINE + 20);
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				check(!thrown[0].isAlive(), "a plain enderman by the nest left the cobblestone lying; it is at " + passer[0].blockPosition()
					+ " with keeper " + Nesting.keeper(passer[0]));
				List<ItemStack> paid = paidOut(level, around[0], passer[0], session.player());
				check(!paid.isEmpty(), "a plain enderman by the nest took cobblestone and paid nothing");
				check(!Nesting.isResident(passer[0]), "a visitor counts as one of the nest");
				check(!Household.of(level, nest[0]).adults().contains(passer[0]),
					"a visitor counts in the nest's household");
			});
			session.waitTicks(Keeper.VISIT_LINGER + 40);
			session.onServer(server -> {
				check(Nesting.keeper(passer[0]) == null, "a visitor stayed on after its deal, not a plain enderman again");
				passer[0].discard();
				session.player().setGameMode(GameType.CREATIVE);
				Keeper.useTripInterval(Keeper.TRIP_INTERVAL);
			});
		});
	}

	/** How it judges what it is thrown, block by block. */
	private static void judging() {
		Map<Item, Offer> expected = Map.ofEntries(
			Map.entry(Items.GRASS_BLOCK, Offer.KEEP), Map.entry(Items.SAND, Offer.KEEP), Map.entry(Items.POPPY, Offer.KEEP),
			Map.entry(Items.PUMPKIN, Offer.KEEP), Map.entry(Items.MOSS_BLOCK, Offer.KEEP),
			Map.entry(Items.COBBLESTONE, Offer.PAY), Map.entry(Items.DIAMOND_BLOCK, Offer.PAY), Map.entry(Items.OAK_LOG, Offer.PAY),
			Map.entry(Items.END_STONE, Offer.REFUSE), Map.entry(Items.PURPUR_BLOCK, Offer.REFUSE), Map.entry(Items.RESPAWN_ANCHOR, Offer.ANCHOR),
			Map.entry(Items.TNT, Offer.REFUSE), Map.entry(Items.WITHER_ROSE, Offer.REFUSE), Map.entry(Items.CHEST, Offer.REFUSE),
			Map.entry(Items.SHULKER_BOX, Offer.REFUSE), Map.entry(Items.OAK_DOOR, Offer.REFUSE), Map.entry(Items.BED.red(), Offer.REFUSE),
			Map.entry(Items.TORCH, Offer.REFUSE), Map.entry(Items.OAK_SLAB, Offer.REFUSE), Map.entry(Items.RAIL, Offer.REFUSE),
			Map.entry(Items.DRAGON_EGG, Offer.COVET), Map.entry(Items.ENDER_CHEST, Offer.COVET), Map.entry(Items.AMETHYST_BLOCK, Offer.COVET),
			Map.entry(Items.END_ROD, Offer.COVET), Map.entry(Items.CRYING_OBSIDIAN, Offer.COVET), Map.entry(Items.OBSIDIAN, Offer.COVET),
			Map.entry(Items.CAKE, Offer.COVET), Map.entry(Items.REINFORCED_DEEPSLATE, Offer.COVET),
			Map.entry(Items.APPLE, Offer.IGNORE), Map.entry(Items.DIAMOND, Offer.IGNORE));
		expected.forEach((item, offer) -> {
			Offer got = Keeper.judge(new ItemStack(item));
			check(got == offer, "a resident makes " + got + " of " + item + ", not " + offer);
		});
	}

	/** Throws a stack two blocks in front of the resident, as the player. */
	private static void give(Smoke.Session session, Enderman[] resident, ItemEntity[] thrown, ItemStack stack) {
		session.onServer(server -> {
			// Empty hands and no earlier payment lying about, so all that comes after is this deal's.
			session.player().getInventory().clearContent();
			for (ItemEntity old : server.overworld().getEntitiesOfClass(ItemEntity.class, resident[0].getBoundingBox().inflate(96),
					item -> item.getOwner() == resident[0])) old.discard();
			thrown[0] = drop(server.overworld(), resident[0].blockPosition().relative(Direction.SOUTH, 2), stack, session.player());
		});
	}

	/** Waits until it is looking the block over: gone from the ground because it took it, and not back to whoever threw it. */
	private static void takes(Smoke.Session session, Enderman enderman, Block block, String who) {
		boolean[] took = new boolean[1];
		for (int t = 0; t < 100 && !took[0]; t += 5) {
			session.waitTicks(5);
			session.onServer(server -> took[0] = Nesting.keeper(enderman) != null && Nesting.keeper(enderman).isExamining()
				&& enderman.getCarriedBlock() != null && enderman.getCarriedBlock().is(block));
		}
		session.onServer(server -> check(took[0], who + " did not take the " + block.getName().getString() + " thrown for it; it is at "
			+ enderman.blockPosition() + " holding " + enderman.getCarriedBlock()));
	}

	/** What a resident is up to and every item about it, for a failure to say. */
	private static String whereabouts(ServerLevel level, Enderman resident) {
		List<String> items = level.getEntitiesOfClass(ItemEntity.class, resident.getBoundingBox().inflate(96), ItemEntity::isAlive).stream()
			.map(item -> item.getItem() + " from " + item.getOwner() + " at " + item.blockPosition()).toList();
		return "the resident is at " + resident.blockPosition() + " holding " + resident.getCarriedBlock() + ", examining "
			+ Stage.keeper(resident).isExamining() + ", after " + resident.getTarget() + "; items about: " + items;
	}

	/**
	 * What a resident has paid since the last {@link #give}: thrown toward the player, so lying about
	 * or already picked up by them.
	 */
	private static List<ItemStack> paidOut(ServerLevel level, AABB around, Enderman resident, ServerPlayer player) {
		List<ItemStack> paid = new ArrayList<>();
		for (ItemEntity item : lyingPaid(level, around, resident)) paid.add(item.getItem());
		Inventory hands = player.getInventory();
		for (int i = 0; i < hands.getContainerSize(); i++) if (!hands.getItem(i).isEmpty()) paid.add(hands.getItem(i));
		return paid;
	}

	private static List<ItemEntity> lyingPaid(ServerLevel level, AABB around, Enderman resident) {
		return level.getEntitiesOfClass(ItemEntity.class, around, item -> item.isAlive() && item.getOwner() == resident);
	}

	private static ItemEntity drop(ServerLevel level, BlockPos at, ItemStack stack, ServerPlayer by) {
		ItemEntity item = new ItemEntity(level, at.getX() + 0.5, at.getY() + 0.2, at.getZ() + 0.5, stack, 0, 0, 0);
		if (by != null) item.setThrower(by);
		item.setPickUpDelay(40);
		level.addFreshEntity(item);
		return item;
	}
}
