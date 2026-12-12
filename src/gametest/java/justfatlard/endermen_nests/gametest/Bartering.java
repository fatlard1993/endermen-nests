package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.List;
import java.util.Map;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Resident;
import justfatlard.endermen_nests.resident.Resident.Offer;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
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
			Resident[] resident = new Resident[1];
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
				List<Resident> household = Stage.residents(level, layout);
				resident[0] = household.getFirst();
				for (Resident other : household) if (other != resident[0]) other.setNoAi(true);
				BlockPos spot = layout.origin.relative(layout.entrance, layout.kind.radius + 3).above();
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
				check(resident[0].isExamining() && resident[0].getCarriedBlock() != null
					&& resident[0].getCarriedBlock().is(Blocks.GRASS_BLOCK), "a resident did not take the grass: holding " + resident[0].getCarriedBlock());
				check(thrown[0].getItem().getCount() == 2, "a resident took " + (3 - thrown[0].getItem().getCount()) + " of three grass blocks, not one");
			});
			session.waitTicks(Resident.EXAMINE + 20);
			session.onServer(server -> {
				List<ItemEntity> paid = paidOut(server.overworld(), around[0], resident[0]);
				check(paid.isEmpty(), "a resident paid " + paid.stream().map(ItemEntity::getItem).toList() + " for grass it could have picked up itself");
				thrown[0].discard();
			});

			// One it never could: taken, and paid for.
			give(session, resident, thrown, new ItemStack(Items.COBBLESTONE, 3));
			session.waitTicks(40 + Resident.EXAMINE + 20);
			session.onServer(server -> {
				check(thrown[0].getItem().getCount() == 2, "a resident took " + (3 - thrown[0].getItem().getCount()) + " of three cobblestone, not one");
				List<ItemEntity> paid = paidOut(server.overworld(), around[0], resident[0]);
				check(!paid.isEmpty(), "a resident took cobblestone and paid nothing");
				check(!resident[0].wants(paid.getFirst()), "a resident would take back what it paid with");
				check(resident[0].getCarriedBlock() == null || !resident[0].getCarriedBlock().is(Blocks.COBBLESTONE),
					"a resident is still holding the cobblestone it paid for");
				for (ItemEntity item : paid) item.discard();
				thrown[0].discard();
			});

			// One it covets: paid for, and set in the middle of its nest.
			give(session, resident, thrown, new ItemStack(Items.AMETHYST_BLOCK));
			session.waitTicks(40 + Resident.EXAMINE + 20);
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				check(!thrown[0].isAlive(), "a resident left an amethyst block lying");
				List<ItemEntity> paid = paidOut(level, around[0], resident[0]);
				check(!paid.isEmpty(), "a resident took an amethyst block and paid nothing");
				boolean kept = resident[0].getCarriedBlock() != null && resident[0].getCarriedBlock().is(Blocks.AMETHYST_BLOCK);
				for (BlockPos pos : BlockPos.betweenClosed(nest[0].origin.offset(-1, 1, -1), nest[0].origin.offset(1, Resident.TREASURE_HEIGHT, 1))) {
					kept |= level.getBlockState(pos).is(Blocks.AMETHYST_BLOCK);
				}
				check(kept, "a resident paid for an amethyst block and did not keep it, nor set it in the middle of its nest");
				for (ItemEntity item : paid) item.discard();
			});

			// A chest, named: thrown straight back, whole and as it came.
			chest[0] = new ItemStack(Items.CHEST, 2);
			chest[0].set(DataComponents.CUSTOM_NAME, Component.literal("Granny's things"));
			give(session, resident, thrown, chest[0].copy());
			session.waitTicks(60);
			session.onServer(server -> {
				check(resident[0].getCarriedBlock() == null || !resident[0].getCarriedBlock().is(Blocks.CHEST), "a resident is holding a chest");
				List<ItemEntity> back = server.overworld().getEntitiesOfClass(ItemEntity.class, around[0],
					item -> item.isAlive() && ItemStack.matches(item.getItem(), chest[0]));
				check(back.size() == 1 && back.getFirst().getOwner() == resident[0],
					"a thrown chest did not come back from the resident whole: " + back);
				back.getFirst().discard();
			});

			// Somebody it is after: their cobblestone is left lying.
			session.onServer(server -> resident[0].angerAt(session.player()));
			give(session, resident, thrown, new ItemStack(Items.COBBLESTONE, 3));
			session.onServer(server -> {
				check(!resident[0].wants(thrown[0]), "a resident would take a block from somebody it is after");
				resident[0].setTarget(null);
				resident[0].stopBeingAngry();
				thrown[0].discard();
				session.player().setGameMode(GameType.CREATIVE);
			});
		});
	}

	/** How it judges what it is thrown, block by block. */
	private static void judging() {
		Map<Item, Offer> expected = Map.ofEntries(
			Map.entry(Items.GRASS_BLOCK, Offer.KEEP), Map.entry(Items.SAND, Offer.KEEP), Map.entry(Items.POPPY, Offer.KEEP),
			Map.entry(Items.PUMPKIN, Offer.KEEP), Map.entry(Items.MOSS_BLOCK, Offer.KEEP),
			Map.entry(Items.COBBLESTONE, Offer.PAY), Map.entry(Items.DIAMOND_BLOCK, Offer.PAY), Map.entry(Items.OAK_LOG, Offer.PAY),
			Map.entry(Items.END_STONE, Offer.PAY),
			Map.entry(Items.TNT, Offer.REFUSE), Map.entry(Items.WITHER_ROSE, Offer.REFUSE), Map.entry(Items.CHEST, Offer.REFUSE),
			Map.entry(Items.SHULKER_BOX, Offer.REFUSE), Map.entry(Items.OAK_DOOR, Offer.REFUSE), Map.entry(Items.BED.red(), Offer.REFUSE),
			Map.entry(Items.TORCH, Offer.REFUSE), Map.entry(Items.OAK_SLAB, Offer.REFUSE), Map.entry(Items.RAIL, Offer.REFUSE),
			Map.entry(Items.DRAGON_EGG, Offer.COVET), Map.entry(Items.ENDER_CHEST, Offer.COVET), Map.entry(Items.AMETHYST_BLOCK, Offer.COVET),
			Map.entry(Items.END_ROD, Offer.COVET), Map.entry(Items.CRYING_OBSIDIAN, Offer.COVET), Map.entry(Items.OBSIDIAN, Offer.COVET),
			Map.entry(Items.CAKE, Offer.COVET), Map.entry(Items.REINFORCED_DEEPSLATE, Offer.COVET),
			Map.entry(Items.APPLE, Offer.IGNORE), Map.entry(Items.DIAMOND, Offer.IGNORE));
		expected.forEach((item, offer) -> {
			Offer got = Resident.judge(new ItemStack(item));
			check(got == offer, "a resident makes " + got + " of " + item + ", not " + offer);
		});
	}

	/** Throws a stack two blocks in front of the resident, as the player. */
	private static void give(Smoke.Session session, Resident[] resident, ItemEntity[] thrown, ItemStack stack) {
		session.onServer(server -> thrown[0] = drop(server.overworld(),
			resident[0].blockPosition().relative(Direction.SOUTH, 2), stack, session.player()));
	}

	private static List<ItemEntity> paidOut(ServerLevel level, AABB around, Resident resident) {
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
