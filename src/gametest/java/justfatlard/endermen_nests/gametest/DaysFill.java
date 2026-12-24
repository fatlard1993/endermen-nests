package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import justfatlard.endermen_nests.adoption.Adoptions;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/**
 * A nest pays its best for only so many coveted blocks a day from each player, however many of its
 * endermen are dealing, and what it pays is worth what the docs say.
 */
public final class DaysFill implements FabricClientGameTest {

	private static final int CROWD = 8;
	/** What only the coveted price brings. */
	private static final Set<Item> BEST = Set.of(Items.EXPERIENCE_BOTTLE, Items.SHULKER_SHELL, Items.DRAGON_BREATH,
		Items.END_CRYSTAL, Items.SHULKER_BOX);

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Den den = new Den(session);
			session.onServer(server -> {
				counting(den);
				prices(den);
			});
			crowd(den);
			Den.done();
		});
	}

	private static void counting(Den den) {
		Adoptions adoptions = den.adoptions();
		UUID who = UUID.randomUUID();
		check(best(adoptions, den.nest, who, 64, 5) == Adoptions.COVETED_A_DAY, "a nest did not stop at its eight in a day");
		check(best(adoptions, den.nest, UUID.randomUUID(), 64, 5) == Adoptions.COVETED_A_DAY, "one player's blocks used up another's");
		NestLayout other = new NestLayout(NestKind.DEN, den.nest.origin.offset(500, 0, 0), 1L, Integer.MAX_VALUE, 0);
		check(best(adoptions, other, who, 64, 5) == Adoptions.COVETED_A_DAY, "one nest's fill was another's");

		Adoptions reloaded = Adoptions.CODEC.parse(JsonOps.INSTANCE,
			Adoptions.CODEC.encodeStart(JsonOps.INSTANCE, adoptions).getOrThrow()).getOrThrow();
		check(best(reloaded, den.nest, who, 64, 5) == 0, "a restart gave the day's fill back");
		check(best(adoptions, den.nest, who, 64, 6) == Adoptions.COVETED_A_DAY, "the next day a nest was still full");

		for (int i = 0; i < 64; i++) check(!adoptions.dealt(den.nest, who, false, 7), "a plain block fetched the coveted price");
		check(best(adoptions, den.nest, who, 64, 7) == Adoptions.COVETED_A_DAY, "plain blocks used up the day's fill");
	}

	private static int best(Adoptions adoptions, NestLayout nest, UUID who, int blocks, long day) {
		int best = 0;
		for (int i = 0; i < blocks; i++) if (adoptions.dealt(nest, who, true, day)) best++;
		return best;
	}

	private static void prices(Den den) {
		Map<Item, Double> plain = perStack(den, Keeper.BARTER);
		between("pearls for 64 plain blocks", plain.getOrDefault(Items.ENDER_PEARL, 0.0), 8, 10.5);
		for (Item item : BEST) check(!plain.containsKey(item), "a plain block brought " + item);

		Map<Item, Double> best = perStack(den, Keeper.COVETED_BARTER);
		between("pearls for 64 coveted blocks", best.getOrDefault(Items.ENDER_PEARL, 0.0), 75, 92);
		between("shulker shells for 64 coveted blocks", best.getOrDefault(Items.SHULKER_SHELL, 0.0), 6, 8);
		between("shulker boxes for 64 coveted blocks", best.getOrDefault(Items.SHULKER_BOX, 0.0), 0.4, 1.0);
	}

	private static void between(String what, double got, double low, double high) {
		check(got >= low && got <= high, what + ": " + got + ", not " + low + " to " + high);
	}

	private static Map<Item, Double> perStack(Den den, ResourceKey<LootTable> key) {
		int rolls = 20000;
		LootTable table = den.end().getServer().reloadableRegistries().getLootTable(key);
		LootParams params = new LootParams.Builder(den.end())
			.withParameter(LootContextParams.THIS_ENTITY, den.resident).create(LootContextParamSets.PIGLIN_BARTER);
		Map<Item, Double> sum = new HashMap<>();
		for (int i = 0; i < rolls; i++) {
			for (ItemStack stack : table.getRandomItems(params)) sum.merge(stack.getItem(), stack.getCount() * 64.0 / rolls, Double::sum);
		}
		return sum;
	}

	/** Through the endermen themselves, a crowd of them dealing at once. */
	private static void crowd(Den den) {
		List<Enderman> crowd = new ArrayList<>();
		den.session.onServer(server -> {
			// What they keep stays in their arms, so they are free for the next.
			den.end().getGameRules().set(GameRules.MOB_GRIEFING, false, server);
			den.ready();
			den.player().setGameMode(GameType.CREATIVE);
			den.playerTo(den.pad);
			for (int i = 0; i < CROWD; i++) {
				Enderman passer = EntityTypes.ENDERMAN.create(den.end(), EntitySpawnReason.COMMAND);
				BlockPos at = den.pad.offset(i % 4 - 2, 0, i / 4 * 4 - 2);
				passer.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
				den.end().addFreshEntity(passer);
				crowd.add(passer);
			}
		});

		// Three days' worth, so that luck alone does not bring nothing but plain things.
		int best = 0;
		for (int day = 0; day < 3; day++) {
			den.session.onServer(server -> den.adoptions().ended(den.nest.origin, den.player().getUUID()));
			best += deal(den, crowd, Adoptions.COVETED_A_DAY);
		}
		check(best > 0, "three days of coveted blocks, eight a day, brought nothing but what plain ones do");
		int past = deal(den, crowd, 12);
		check(past == 0, "past the day's eight, coveted blocks still brought " + past + " of what only the best price does");

		den.session.onServer(server -> {
			den.end().getGameRules().set(GameRules.MOB_GRIEFING, true, server);
			for (Enderman passer : crowd) passer.discard();
		});
	}

	/** Throws them that many obsidian and waits until all are dealt for; how many things came back that only the best price brings. */
	private static int deal(Den den, List<Enderman> crowd, int blocks) {
		ItemEntity[] thrown = new ItemEntity[1];
		den.session.onServer(server -> {
			den.player().getInventory().clearContent();
			for (ItemEntity old : den.lying()) old.discard();
			thrown[0] = new ItemEntity(den.end(), den.pad.getX() + 0.5, den.pad.getY() + 0.2, den.pad.getZ() + 0.5,
				new ItemStack(Items.OBSIDIAN, blocks), 0, 0, 0);
			thrown[0].setThrower(den.player());
			thrown[0].setPickUpDelay(32767);
			den.end().addFreshEntity(thrown[0]);
		});
		boolean done = den.until(1600, () -> !thrown[0].isAlive() && !examining(den.resident) && crowd.stream().noneMatch(DaysFill::examining));
		int[] best = new int[1];
		den.session.onServer(server -> {
			check(done, "a crowd did not get through " + blocks + " obsidian: " + thrown[0].getItem() + " left; " + den.whereabouts());
			for (ItemEntity item : den.lying()) if (BEST.contains(item.getItem().getItem())) best[0]++;
			Inventory hands = den.player().getInventory();
			for (int i = 0; i < hands.getContainerSize(); i++) if (BEST.contains(hands.getItem(i).getItem())) best[0]++;
		});
		return best[0];
	}

	private static boolean examining(Enderman enderman) {
		Keeper keeper = Nesting.keeper(enderman);
		return keeper != null && keeper.isExamining();
	}
}
