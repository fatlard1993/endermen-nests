package justfatlard.endermen_nests.resident;

import justfatlard.endermen_nests.EndermenNests;
import justfatlard.endermen_nests.nest.NestLayout;
import justfatlard.pandorical.api.EntityRegistration;
import justfatlard.pandorical.api.ItemRegistration;
import justfatlard.pandorical.api.PandoricalApi;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The resident as the game knows it: an entity type on the vanilla enderman, its spawn egg, and how
 * Pandorical draws it (as a plain enderman, to every client).
 */
public final class Residents {

	private Residents() {}

	public static final Identifier ID = EndermenNests.id("resident");
	public static final Identifier EGG_ID = EndermenNests.id("resident_spawn_egg");

	public static final EntityType<Resident> RESIDENT = FabricEntityType.Builder.createMob(Resident::new,
			MobCategory.MONSTER, mob -> mob.defaultAttributes(Enderman::createAttributes))
		.sized(EntityTypes.ENDERMAN.getWidth(), EntityTypes.ENDERMAN.getHeight())
		.eyeHeight(EntityTypes.ENDERMAN.getDimensions().eyeHeight())
		.clientTrackingRange(EntityTypes.ENDERMAN.clientTrackingRange())
		.build(ResourceKey.create(Registries.ENTITY_TYPE, ID));

	public static final Item EGG = new SpawnEggItem(new Item.Properties()
		.setId(ResourceKey.create(Registries.ITEM, EGG_ID))
		.spawns(RESIDENT));

	public static void register() {
		Registry.register(BuiltInRegistries.ENTITY_TYPE, ID, RESIDENT);
		Registry.register(BuiltInRegistries.ITEM, EGG_ID, EGG);
		PandoricalApi.content().registerEntity(RESIDENT, new EntityRegistration()
			.base(EntityTypes.ENDERMAN)
			.vanillaFallback());
		PandoricalApi.content().registerItem(EGG_ID.toString(), new ItemRegistration());
		PandoricalApi.content().registerModAssets(EndermenNests.MOD_ID);

		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS).register(output ->
			output.insertAfter(Items.ENDERMAN_SPAWN_EGG, EGG));
	}

	/**
	 * One resident, finished before it is handed to the world: during worldgen the chunk takes its
	 * copy of an entity the moment it is added, so anything set afterwards is set on nothing.
	 */
	public static @Nullable Resident spawn(ServerLevelAccessor level, BlockPos pos, NestLayout nest,
			@Nullable BlockState carrying, RandomSource random) {
		Resident resident = RESIDENT.create(level.getLevel(), EntitySpawnReason.STRUCTURE);
		if (resident == null) return null;
		resident.snapTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
		resident.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), EntitySpawnReason.STRUCTURE, null);
		resident.setPersistenceRequired();
		resident.setNest(nest);
		resident.setCarriedBlock(carrying);
		level.addFreshEntityWithPassengers(resident);
		return resident;
	}
}
