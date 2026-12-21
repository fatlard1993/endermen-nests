package justfatlard.endermen_nests.gametest;

import static justfatlard.endermen_nests.gametest.Stage.check;

import java.util.HashMap;
import java.util.Map;
import java.util.List;
import justfatlard.endermen_nests.nest.NestKind;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.endermen_nests.resident.Keeper;
import justfatlard.endermen_nests.resident.Nesting;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.monster.Enderman;
import justfatlard.pandorical.gametest.Smoke;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The young: half an enderman's size on the client as on the server, never after anybody, out of a
 * player's way, playing about home with blinks and tag. Killed, one goes out in a rift that hurts
 * and moves creatures and moves blocks, destroys nothing, leaves a chest and its contents be, and
 * under mobGriefing off moves only creatures.
 */
public final class Young implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		Smoke.run(context, Stage.MOD_ID, session -> {
			Enderman[] baby = new Enderman[2];
			BlockPos[] home = new BlockPos[1];
			double[] farthest = {0};
			int[] blinks = {0};
			double[] closest = {Double.MAX_VALUE};
			Vec3[] last = new Vec3[2];
			int[] astray = new int[2];
			int[] longestAstray = {0};

			session.onServer(server -> {
				ServerLevel level = server.overworld();
				ServerPlayer player = session.player();
				home[0] = player.blockPosition().offset(0, 30, 40);
				platform(level, home[0], 12);
				baby[0] = baby(level, home[0].offset(-3, 0, 0), home[0]);
				baby[1] = baby(level, home[0].offset(4, 0, 0), home[0]);
				// A young one shies only from a player it could see as an enemy, which an invulnerable one is not.
				Stage.unharmable(player);
				player.teleportTo(home[0].getX() - 1.5, home[0].getY(), home[0].getZ() + 0.5);
			});
			session.waitTicks(20);

			// Half size on the client too: drawn as an enderman, scaled down by the synced attribute.
			int id = baby[0].getId();
			float clientHeight = context.computeOnClient(client -> {
				Entity seen = client.level.getEntity(id);
				return seen == null ? -1F : seen.getBbHeight();
			});
			check(Math.abs(clientHeight - EntityTypes.ENDERMAN.getHeight() / 2) < 0.01,
				"the client draws a young enderman " + clientHeight + " tall");

			// Out of the way of a player standing by it, and never after them.
			for (int t = 0; t < 120; t++) {
				session.waitTicks(1);
				session.onServer(server -> {
					farthest[0] = Math.max(farthest[0], baby[0].distanceTo(session.player()));
					check(baby[0].getTarget() == null && baby[1].getTarget() == null, "a young enderman went for a player");
				});
			}
			check(farthest[0] > 5, "a young enderman stayed within " + farthest[0] + " blocks of a player");

			// Playing, with nobody near: blinking about, and running at each other.
			session.onServer(server -> {
				Keeper.useBlinkChance(40);
				Keeper.useTagChance(80);
				// Near enough that a young one landed off the platform still ticks, and so comes home.
				session.player().teleportTo(home[0].getX() + 0.5, home[0].getY() + 12, home[0].getZ() + 24.5);
				session.player().setGameMode(GameType.CREATIVE);
				last[0] = baby[0].position();
				last[1] = baby[1].position();
			});
			for (int t = 0; t < 400; t++) {
				session.waitTicks(1);
				session.onServer(server -> {
					for (int i = 0; i < 2; i++) {
						if (baby[i].position().distanceTo(last[i]) > 1.5) blinks[0]++;
						last[i] = baby[i].position();
						astray[i] = home[0].closerToCenterThan(baby[i].position(), Keeper.BABY_TELEPORT_HOME) ? 0 : astray[i] + 1;
						longestAstray[0] = Math.max(longestAstray[0], astray[i]);
					}
					closest[0] = Math.min(closest[0], baby[0].distanceTo(baby[1]));
				});
			}
			session.onServer(server -> {
				Keeper.useBlinkChance(Keeper.BLINK_CHANCE);
				Keeper.useTagChance(Keeper.TAG_CHANCE);
				// A blink can land one past the limit on any tick; what matters is that it is back the next.
				check(longestAstray[0] <= 2, "a young enderman stayed past " + Keeper.BABY_TELEPORT_HOME + " blocks from home for "
					+ longestAstray[0] + " ticks");
				check(blinks[0] >= 2, "young endermen blinked " + blinks[0] + " times in 20 seconds of play");
				check(closest[0] < 2.5, "two young endermen never came within " + closest[0] + " of each other");
				for (Enderman b : baby) b.discard();
				session.player().setGameMode(GameType.SURVIVAL);
			});

			egg(session);
			rift(session, true);
			rift(session, false);
			session.onServer(server -> session.player().setGameMode(GameType.CREATIVE));
		});
	}

	/**
	 * A young enderman killed among blocks, a chest with a diamond in it, an iron golem, a stick on
	 * the ground and the player who killed it.
	 */
	private static void rift(Smoke.Session session, boolean griefing) {
		String how = griefing ? "" : " with mobGriefing off";
		BlockPos[] at = new BlockPos[1];
		Map<BlockPos, BlockState> before = new HashMap<>();
		Entity[] moved = new Entity[3];
		Vec3[] was = new Vec3[3];
		Enderman[] baby = new Enderman[1];

		session.onServer(server -> {
			ServerLevel level = server.overworld();
			ServerPlayer player = session.player();
			server.overworld().getGameRules().set(GameRules.MOB_GRIEFING, griefing, server);
			at[0] = player.blockPosition().offset(griefing ? 60 : -60, 30, 0);
			platform(level, at[0], 12);
			level.setBlock(at[0].offset(1, 0, 0), Blocks.COBBLESTONE.defaultBlockState(), 3);
			level.setBlock(at[0].offset(1, 1, 0), Blocks.COBBLESTONE.defaultBlockState(), 3);
			level.setBlock(at[0].offset(-1, 0, 0), Blocks.CHEST.defaultBlockState(), 3);
			((Container) level.getBlockEntity(at[0].offset(-1, 0, 0))).setItem(0, new ItemStack(Items.DIAMOND));
			for (BlockPos pos : region(at[0])) {
				BlockState state = level.getBlockState(pos);
				if (!state.isAir()) before.put(pos.immutable(), state);
			}

			baby[0] = baby(level, at[0], at[0]);
			baby[0].setNoAi(true);
			LivingEntity golem = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
			golem.snapTo(at[0].getX() + 0.5, at[0].getY(), at[0].getZ() + 2.0, 0F, 0F);
			((net.minecraft.world.entity.Mob) golem).setNoAi(true);
			level.addFreshEntity(golem);
			ItemEntity stick = new ItemEntity(level, at[0].getX() + 0.5, at[0].getY() + 0.2, at[0].getZ() - 1.0, new ItemStack(Items.STICK), 0, 0, 0);
			stick.setPickUpDelay(32767);
			level.addFreshEntity(stick);
			player.getAbilities().invulnerable = false;
			player.removeEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
			player.setHealth(player.getMaxHealth());
			player.teleportTo(at[0].getX() + 2.0, at[0].getY(), at[0].getZ() + 2.0);
			moved[0] = golem;
			moved[1] = stick;
			moved[2] = player;
		});
		session.waitTicks(5);
		session.onServer(server -> {
			for (int i = 0; i < 3; i++) was[i] = moved[i].position();
			ServerLevel level = server.overworld();
			baby[0].hurtServer(level, level.damageSources().playerAttack(session.player()), 1000F);
			check(baby[0].isDeadOrDying(), "a young enderman did not die" + how);
		});
		session.waitTicks(5);
		session.onServer(server -> {
			ServerLevel level = server.overworld();
			for (int i = 0; i < 3; i++) {
				check(moved[i].isAlive() && moved[i].position().distanceTo(was[i]) > 1.5,
					"a rift" + how + " left " + moved[i].getName().getString() + " where it was, or killed it");
			}
			LivingEntity golem = (LivingEntity) moved[0];
			check(golem.getHealth() < golem.getMaxHealth(), "a rift did not hurt an iron golem" + how);
			check(session.player().getHealth() < session.player().getMaxHealth(), "a rift did not hurt the player who killed" + how);

			Map<BlockState, Integer> had = new HashMap<>();
			Map<BlockState, Integer> has = new HashMap<>();
			for (BlockState state : before.values()) had.merge(state, 1, Integer::sum);
			int shifted = 0;
			for (BlockPos pos : region(at[0])) {
				BlockState state = level.getBlockState(pos);
				if (!state.isAir()) has.merge(state, 1, Integer::sum);
				BlockState then = before.get(pos.immutable());
				if (then != null && state != then) shifted++;
			}
			check(had.equals(has), "a rift" + how + " destroyed or made blocks: " + had + " became " + has);
			BlockPos chest = at[0].offset(-1, 0, 0);
			check(level.getBlockState(chest).is(Blocks.CHEST)
				&& ((Container) level.getBlockEntity(chest)).getItem(0).is(Items.DIAMOND), "a rift moved a chest, or what was in it");
			check(level.getEntitiesOfClass(ItemEntity.class, new AABB(at[0]).inflate(14),
					item -> item != moved[1] && !item.getItem().is(Items.ENDER_PEARL)).isEmpty(),
				"a rift" + how + " broke something into items");
			if (griefing) check(shifted >= 4, "a rift moved only " + shifted + " blocks");
			else check(shifted == 0, "a rift with mobGriefing off moved " + shifted + " blocks");

			moved[0].discard();
			moved[1].discard();
			session.player().getAbilities().invulnerable = true;
			session.player().setHealth(session.player().getMaxHealth());
			server.overworld().getGameRules().set(GameRules.MOB_GRIEFING, true, server);
		});
	}

	/** A baby of a nest whose middle is {@code home}, standing at {@code at}. */
	private static Enderman baby(ServerLevel level, BlockPos at, BlockPos home) {
		Enderman baby = Nesting.spawnBaby(level, at, new NestLayout(NestKind.DEN, home, 5L), level.getRandom());
		baby.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
		return baby;
	}

	/**
	 * An enderman spawn egg used on an enderman makes a baby, a vanilla enderman that is one, with no
	 * nest; on anything else it does nothing of the sort.
	 */
	private static void egg(Smoke.Session session) {
		session.onServer(server -> {
			ServerLevel level = server.overworld();
			ServerPlayer player = session.player();
			BlockPos at = player.blockPosition().offset(0, 30, -40);
			platform(level, at, 6);
			player.setGameMode(GameType.SURVIVAL);
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDERMAN_SPAWN_EGG, 2));
			Enderman parent = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.COMMAND);
			parent.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
			parent.setNoAi(true);
			level.addFreshEntity(parent);
			InteractionResult result = UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, parent, null);
			List<Enderman> babies = level.getEntitiesOfClass(Enderman.class, new AABB(at).inflate(4), Nesting::isBaby);
			check(result.consumesAction() && babies.size() == 1, "an enderman spawn egg used on an enderman made " + babies.size() + " babies");
			Enderman baby = babies.getFirst();
			check(baby.getType() == EntityTypes.ENDERMAN && Stage.keeper(baby).home() == null, "an egg's baby is not a plain enderman with no nest");
			check(Math.abs(baby.getBbHeight() - EntityTypes.ENDERMAN.getHeight() / 2) < 0.01, "an egg's baby is " + baby.getBbHeight() + " tall");
			check(player.getMainHandItem().getCount() == 1, "the egg was not used up");
			check(!Nesting.isBaby(parent), "the enderman the egg was used on became a baby");

			Pig pig = EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND);
			pig.snapTo(at.getX() + 3.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
			level.addFreshEntity(pig);
			UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, pig, null);
			check(level.getEntitiesOfClass(Enderman.class, new AABB(at).inflate(6), Nesting::isBaby).size() == 1,
				"an enderman spawn egg used on a pig made a baby enderman");
			for (Entity e : List.of(parent, baby, pig)) e.discard();
			player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		});
	}

	/** A slab of End stone in clear air, everything round it cleared. */
	private static void platform(ServerLevel level, BlockPos center, int half) {
		Stage.clear(level, new BoundingBox(center.getX() - half - 4, center.getY() - 12, center.getZ() - half - 4,
			center.getX() + half + 4, center.getY() + 12, center.getZ() + half + 4));
		for (Entity e : level.getEntitiesOfClass(Entity.class, new AABB(center).inflate(half + 4), e -> !(e instanceof ServerPlayer))) e.discard();
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-half, -1, -half), center.offset(half, -1, half))) {
			level.setBlock(pos, Blocks.END_STONE.defaultBlockState(), 3);
		}
	}

	private static Iterable<BlockPos> region(BlockPos center) {
		return BlockPos.betweenClosed(center.offset(-14, -10, -14), center.offset(14, 10, 14));
	}
}
