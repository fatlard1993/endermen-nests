package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.List;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Household;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import net.minecraft.world.entity.monster.Enderman;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/**
 * A nest keeps its numbers: kill a young one and the whole nest comes for you; take its young and
 * the grown ones have more, up to the nest's number and never past it; take a grown one and a young
 * one grows up in its place, and is replaced in turn; leave one alone and it stays alone.
 */
public final class Generations implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		splitHolds();
		Smoke.run(context, Stage.MOD_ID, session -> {
			NestLayout[] nest = new NestLayout[1];

			// A young one killed: every grown one turns on the killer, pumpkin or not.
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				ServerPlayer player = session.player();
				player.setGameMode(GameType.SURVIVAL);
				Stage.unharmable(player);
				nest[0] = Stage.build(level, NestKind.WARREN, player.blockPosition().offset(0, 40, 40), 777L);
				Household household = Household.of(level, nest[0]);
				check(household.adults().size() == nest[0].residents.size() && household.young().size() == nest[0].young.size(),
					"a new warren's household is " + household.adults().size() + " grown and " + household.young().size() + " young");
				player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CARVED_PUMPKIN));
				Enderman young = household.young().getFirst();
				young.hurtServer(level, level.damageSources().playerAttack(player), 1000F);
				for (Enderman adult : household.adults()) {
					check(adult.getTarget() == player, "a resident did not come for the player who killed its nest's young");
				}
				player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.item.ItemStack.EMPTY);
				player.setGameMode(GameType.CREATIVE);
				player.teleportTo(player.getX(), player.getY() + 60, player.getZ() - 60);
			});

			// Fresh, with the clocks quickened: the young taken, and bred back to the nest's number.
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				nest[0] = Stage.build(level, NestKind.WARREN, nest[0].origin, 777L);
				// Near enough for the nest to tick (the test's view distance is five chunks), creative and
				// flying so nobody minds.
				ServerPlayer player = session.player();
				player.getAbilities().flying = true;
				player.onUpdateAbilities();
				player.teleportTo(nest[0].origin.getX() + 0.5, nest[0].origin.getY() + 12, nest[0].origin.getZ() - 24.5);
				Keeper.useBreedInterval(20);
				Keeper.useGrowUp(40);
				for (Enderman b : Household.of(level, nest[0]).young()) b.discard();
			});
			settle(session, nest, 600, "after its young were taken");

			// A grown one taken: a young one grows up in its place, and another is bred.
			session.onServer(server -> Household.of(server.overworld(), nest[0]).adults().getFirst().discard());
			settle(session, nest, 600, "after one of its grown was taken");

			// One left alone stays alone.
			session.onServer(server -> {
				Household household = Household.of(server.overworld(), nest[0]);
				for (Enderman b : household.young()) b.discard();
				for (Enderman r : household.adults().subList(1, household.adults().size())) r.discard();
			});
			session.waitTicks(400);
			session.onServer(server -> {
				Household household = Household.of(server.overworld(), nest[0]);
				check(household.size() == 1, "a lone resident's nest grew back to " + household.size());
				Keeper.useBreedInterval(Keeper.BREED_INTERVAL);
				Keeper.useGrowUp(Keeper.GROW_UP);
			});

			// Over its number: the extra move out, one at a time, and live on as plain endermen and
			// strays, free to despawn.
			List<Enderman> everybody = new java.util.ArrayList<>();
			session.onServer(server -> {
				ServerLevel level = server.overworld();
				nest[0] = Stage.build(level, NestKind.WARREN, nest[0].origin, 777L);
				Nesting.spawnResident(level, nest[0].origin.above(), nest[0], null, level.getRandom());
				Nesting.spawnResident(level, nest[0].origin.above(), nest[0], null, level.getRandom());
				Nesting.spawnBaby(level, nest[0].origin.above(), nest[0], level.getRandom());
				Household household = Household.of(level, nest[0]);
				check(household.adults().size() == nest[0].residents.size() + 2 && household.young().size() == nest[0].young.size() + 1,
					"a warren given two grown and a young one more is " + household.adults().size() + " grown and " + household.young().size() + " young");
				everybody.addAll(household.adults());
				everybody.addAll(household.young());
				Keeper.useMoveOutChance(1);
			});
			session.waitTicks(100);
			session.onServer(server -> {
				Keeper.useMoveOutChance(Keeper.MOVE_OUT_CHANCE);
				Household household = Household.of(server.overworld(), nest[0]);
				check(household.adults().size() == nest[0].residents.size() && household.young().size() == nest[0].young.size(),
					"an over-full warren thinned to " + household.adults().size() + " grown and " + household.young().size() + " young, not "
						+ nest[0].residents.size() + " and " + nest[0].young.size());
				for (Enderman e : everybody) {
					if (household.adults().contains(e) || household.young().contains(e)) continue;
					Keeper keeper = Nesting.keeper(e);
					check(keeper == null || keeper.home() == null, "one that moved out still calls its nest home");
					check(!e.isPersistenceRequired() && !e.hasHome(), "one that moved out is still kept from despawning or kept home");
				}
			});
		});
	}

	/**
	 * Every household a den or warren can be left as, two grown or more, refills to its number by
	 * the breeding and growing rules in any order, and each step keeps it within 50 to 75% grown or
	 * brings it closer to 60%.
	 */
	private static void splitHolds() {
		for (int[] want : new int[][] {{2, 1}, {3, 2}, {4, 3}, {5, 3}}) {
			java.util.ArrayDeque<int[]> todo = new java.util.ArrayDeque<>();
			java.util.Set<List<Integer>> seen = new java.util.HashSet<>();
			for (int a = 2; a <= want[0]; a++) for (int y = 0; y <= want[1]; y++) todo.add(new int[] {a, y});
			while (!todo.isEmpty()) {
				int[] at = todo.pop();
				if (!seen.add(List.of(at[0], at[1]))) continue;
				List<int[]> next = new java.util.ArrayList<>();
				if (Household.breeds(at[0], at[1], want[0], want[1])) next.add(new int[] {at[0], at[1] + 1});
				if (Household.grows(at[0], at[1], want[0])) next.add(new int[] {at[0] + 1, at[1] - 1});
				check(!next.isEmpty() || at[0] == want[0] && at[1] == want[1],
					"a household of " + at[0] + " grown and " + at[1] + " young, meant to be " + want[0] + " and " + want[1] + ", stops there");
				for (int[] n : next) {
					float was = (float) at[0] / (at[0] + at[1]), now = (float) n[0] / (n[0] + n[1]);
					check(now >= 0.5F && now <= 0.75F || Math.abs(now - 0.6F) < Math.abs(was - 0.6F),
						"a household goes from " + at[0] + "/" + at[1] + " to " + n[0] + "/" + n[1] + ", away from 60/40");
					todo.add(n);
				}
			}
		}
	}

	/** Waits, watching the household never pass its number, and checks it is back at it, 60/40. */
	private static void settle(Smoke.Session session, NestLayout[] nest, int ticks, String when) {
		for (int t = 0; t < ticks; t += 20) {
			session.waitTicks(20);
			session.onServer(server -> {
				Household household = Household.of(server.overworld(), nest[0]);
				check(household.size() <= nest[0].population(), "a warren went to " + household.size() + " " + when);
			});
		}
		session.onServer(server -> {
			Household household = Household.of(server.overworld(), nest[0]);
			List<Enderman> adults = household.adults();
			check(adults.size() == nest[0].residents.size() && household.young().size() == nest[0].young.size(),
				"a warren is " + adults.size() + " grown and " + household.young().size() + " young " + when + ", not "
					+ nest[0].residents.size() + " and " + nest[0].young.size());
		});
	}
}
