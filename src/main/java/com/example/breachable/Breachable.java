package com.example.breachable;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Breachable.MOD_ID)
public class Breachable {
    public static final String MOD_ID = "breachable";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, MOD_ID);

    public static final DeferredHolder<SoundEvent, SoundEvent> WHIP_CRACK_SOUND =
            SOUNDS.register("whip_crack", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MOD_ID, "whip_crack")
            ));

    public static final DeferredHolder<SoundEvent, SoundEvent> DOCTOR_COUGH_SOUND =
            SOUNDS.register("doctor_cough", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(MOD_ID, "doctor_cough")
            ));

    public static final DeferredRegister<ArmorMaterial> ARMOR_MATERIALS =
            DeferredRegister.create(Registries.ARMOR_MATERIAL, MOD_ID);

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> KING_CROWN_ARMOR_MATERIAL =
            ARMOR_MATERIALS.register("king_crown", () -> new ArmorMaterial(
                    Util.make(new EnumMap<>(ArmorItem.Type.class), map -> {
                        map.put(ArmorItem.Type.HELMET, 6);
                        map.put(ArmorItem.Type.CHESTPLATE, 8);
                        map.put(ArmorItem.Type.LEGGINGS, 6);
                        map.put(ArmorItem.Type.BOOTS, 4);
                        map.put(ArmorItem.Type.BODY, 8);
                    }),
                    18,
                    SoundEvents.ARMOR_EQUIP_GOLD,
                    () -> Ingredient.of(Items.GOLD_INGOT),
                    List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(MOD_ID, "king_crown"))),
                    4.0F,
                    0.25F
            ));

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> ECHO_VISOR_ARMOR_MATERIAL =
            ARMOR_MATERIALS.register("echo_visor", () -> new ArmorMaterial(
                    Util.make(new EnumMap<>(ArmorItem.Type.class), map -> {
                        map.put(ArmorItem.Type.HELMET, 7);
                        map.put(ArmorItem.Type.CHESTPLATE, 8);
                        map.put(ArmorItem.Type.LEGGINGS, 6);
                        map.put(ArmorItem.Type.BOOTS, 4);
                        map.put(ArmorItem.Type.BODY, 8);
                    }),
                    16,
                    SoundEvents.ARMOR_EQUIP_NETHERITE,
                    () -> Ingredient.of(Items.NETHERITE_INGOT),
                    List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(MOD_ID, "echo_visor"))),
                    5.0F,
                    0.30F
            ));

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> DEADEYE_VISOR_ARMOR_MATERIAL =
            ARMOR_MATERIALS.register("deadeye_visor", () -> new ArmorMaterial(
                    Util.make(new EnumMap<>(ArmorItem.Type.class), map -> {
                        map.put(ArmorItem.Type.HELMET, 4);
                        map.put(ArmorItem.Type.CHESTPLATE, 6);
                        map.put(ArmorItem.Type.LEGGINGS, 5);
                        map.put(ArmorItem.Type.BOOTS, 3);
                        map.put(ArmorItem.Type.BODY, 6);
                    }),
                    15,
                    SoundEvents.ARMOR_EQUIP_IRON,
                    () -> Ingredient.of(Items.REDSTONE),
                    List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(MOD_ID, "deadeye_visor"))),
                    2.0F,
                    0.05F
            ));

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, MOD_ID);

    public static final DeferredHolder<MenuType<?>, MenuType<KitEditorMenu>> KIT_EDITOR_MENU =
            MENUS.register("kit_editor", () -> IMenuTypeExtension.create(KitEditorMenu::new));

    public static final DeferredBlock<RazorWireBlock> RAZOR_WIRE_BLOCK = BLOCKS.register(
            "razor_wire",
            () -> new RazorWireBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.CHAIN)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredBlock<EntryTrapBlock> ENTRY_TRAP_BLOCK = BLOCKS.register(
            "entry_trap",
            () -> new EntryTrapBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredBlock<DefuserBlock> DEFUSER_BLOCK = BLOCKS.register(
            "defuser",
            () -> new DefuserBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredBlock<SnapTrapBlock> SNAP_TRAP_BLOCK = BLOCKS.register(
            "snap_trap",
            () -> new SnapTrapBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredBlock<SanityStationBlock> SANITY_STATION_BLOCK = BLOCKS.register(
            "sanity_station",
            () -> new SanityStationBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredBlock<ArmorPackBlock> ARMOR_PACK_BLOCK = BLOCKS.register(
            "armor_pack",
            () -> new ArmorPackBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.WOOL)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredBlock<OverclockRelayBlock> OVERCLOCK_RELAY_BLOCK = BLOCKS.register(
            "overclock_relay",
            () -> new OverclockRelayBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredBlock<BadCompositionBlock> BAD_COMPOSITION_BLOCK = BLOCKS.register(
            "bad_composition",
            () -> new BadCompositionBlock(BlockBehaviour.Properties.of()
                    .noCollission()
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.WOOL)
                    .noOcclusion()
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false))
    );

    public static final DeferredHolder<EntityType<?>, EntityType<EmpGrenadeEntity>> EMP_GRENADE_ENTITY =
            ENTITIES.register("emp_grenade", () ->
                    EntityType.Builder.<EmpGrenadeEntity>of(EmpGrenadeEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(4)
                            .updateInterval(10)
                            .build("emp_grenade")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<FoamBlobEntity>> FOAM_BLOB_ENTITY =
            ENTITIES.register("foam_blob", () ->
                    EntityType.Builder.<FoamBlobEntity>of(FoamBlobEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(4)
                            .updateInterval(10)
                            .build("foam_blob")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<ImpactGrenadeEntity>> IMPACT_GRENADE_ENTITY =
            ENTITIES.register("impact_grenade", () ->
                    EntityType.Builder.<ImpactGrenadeEntity>of(ImpactGrenadeEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(4)
                            .updateInterval(10)
                            .build("impact_grenade")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<ReconDroneEntity>> RECON_DRONE_ENTITY =
            ENTITIES.register("recon_drone", () ->
                    EntityType.Builder.<ReconDroneEntity>of(ReconDroneEntity::new, MobCategory.MISC)
                            .sized(0.45F, 0.30F)
                            .eyeHeight(0.20F)
                            .clientTrackingRange(96)
                            .updateInterval(1)
                            .build("recon_drone")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<ClusterPuckEntity>> CLUSTER_PUCK_ENTITY =
            ENTITIES.register("cluster_puck", () ->
                    EntityType.Builder.<ClusterPuckEntity>of(ClusterPuckEntity::new, MobCategory.MISC)
                            .sized(0.22F, 0.22F)
                            .clientTrackingRange(4)
                            .updateInterval(2)
                            .build("cluster_puck")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<StickyCamProjectileEntity>> STICKY_CAM_PROJECTILE_ENTITY =
            ENTITIES.register("sticky_cam_projectile", () ->
                    EntityType.Builder.<StickyCamProjectileEntity>of(StickyCamProjectileEntity::new, MobCategory.MISC)
                            .sized(0.22F, 0.22F)
                            .clientTrackingRange(4)
                            .updateInterval(10)
                            .build("sticky_cam_projectile")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<StickyCamEntity>> STICKY_CAM_ENTITY =
            ENTITIES.register("sticky_cam", () ->
                    EntityType.Builder.<StickyCamEntity>of(StickyCamEntity::new, MobCategory.MISC)
                            .sized(0.28F, 0.28F)
                            .eyeHeight(0.14F)
                            .clientTrackingRange(96)
                            .updateInterval(2)
                            .build("sticky_cam")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<GasCanisterEntity>> GAS_CANISTER_ENTITY =
            ENTITIES.register("gas_canister", () ->
                    EntityType.Builder.<GasCanisterEntity>of(GasCanisterEntity::new, MobCategory.MISC)
                            .sized(0.28F, 0.28F)
                            .clientTrackingRange(8)
                            .updateInterval(4)
                            .build("gas_canister")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<DenariConnectorEntity>> DENARI_CONNECTOR_ENTITY =
            ENTITIES.register("denari_connector", () ->
                    EntityType.Builder.<DenariConnectorEntity>of(DenariConnectorEntity::new, MobCategory.MISC)
                            .sized(0.28F, 0.28F)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("denari_connector")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<SiphonDisruptorEntity>> SIPHON_DISRUPTOR_ENTITY =
            ENTITIES.register("siphon_disruptor", () ->
                    EntityType.Builder.<SiphonDisruptorEntity>of(SiphonDisruptorEntity::new, MobCategory.MISC)
                            .sized(0.55F, 0.72F)
                            .clientTrackingRange(64)
                            .updateInterval(4)
                            .build("siphon_disruptor")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<SelmaBreacherEntity>> SELMA_BREACHER_ENTITY =
            ENTITIES.register("selma_breacher", () ->
                    EntityType.Builder.<SelmaBreacherEntity>of(SelmaBreacherEntity::new, MobCategory.MISC)
                            .sized(0.32F, 0.36F)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("selma_breacher")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<KineticDiscEntity>> KINETIC_DISC_ENTITY =
            ENTITIES.register("kinetic_disc", () ->
                    EntityType.Builder.<KineticDiscEntity>of(KineticDiscEntity::new, MobCategory.MISC)
                            .sized(0.28F, 0.28F)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("kinetic_disc")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<ElectroClawEntity>> ELECTRO_CLAW_ENTITY =
            ENTITIES.register("electro_claw", () ->
                    EntityType.Builder.<ElectroClawEntity>of(ElectroClawEntity::new, MobCategory.MISC)
                            .sized(0.28F, 0.28F)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("electro_claw")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<DemolitionDroneEntity>> DEMO_DRONE_ENTITY =
            ENTITIES.register("demo_drone", () ->
                    EntityType.Builder.<DemolitionDroneEntity>of(DemolitionDroneEntity::new, MobCategory.MISC)
                            .sized(0.50F, 0.34F)
                            .eyeHeight(0.22F)
                            .clientTrackingRange(96)
                            .updateInterval(1)
                            .build("demo_drone")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<HoloDecoyEntity>> HOLO_DECOY_ENTITY =
            ENTITIES.register("holo_decoy", () ->
                    EntityType.Builder.<HoloDecoyEntity>of(HoloDecoyEntity::new, MobCategory.MISC)
                            .sized(0.60F, 1.80F)
                            .eyeHeight(1.62F)
                            .clientTrackingRange(96)
                            .updateInterval(1)
                            .build("holo_decoy")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<TwinShellEntity>> TWIN_SHELL_ENTITY =
            ENTITIES.register("twin_shell", () ->
                    EntityType.Builder.<TwinShellEntity>of(TwinShellEntity::new, MobCategory.MISC)
                            .sized(0.60F, 1.80F)
                            .eyeHeight(1.62F)
                            .clientTrackingRange(96)
                            .updateInterval(2)
                            .build("twin_shell")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<SquadMinionEntity>> SQUAD_MINION_ENTITY =
            ENTITIES.register("squad_minion", () ->
                    EntityType.Builder.<SquadMinionEntity>of(SquadMinionEntity::new, MobCategory.CREATURE)
                            .sized(0.60F, 1.80F)
                            .eyeHeight(1.62F)
                            .clientTrackingRange(96)
                            .updateInterval(2)
                            .build("squad_minion")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<PestProjectileEntity>> PEST_PROJECTILE_ENTITY =
            ENTITIES.register("pest_projectile", () ->
                    EntityType.Builder.<PestProjectileEntity>of(PestProjectileEntity::new, MobCategory.MISC)
                            .sized(0.24F, 0.24F)
                            .clientTrackingRange(64)
                            .updateInterval(2)
                            .build("pest_projectile")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<PestBotEntity>> PEST_BOT_ENTITY =
            ENTITIES.register("pest_bot", () ->
                    EntityType.Builder.<PestBotEntity>of(PestBotEntity::new, MobCategory.MISC)
                            .sized(0.34F, 0.20F)
                            .clientTrackingRange(64)
                            .updateInterval(4)
                            .build("pest_bot")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<DeathmarkDroneEntity>> DEATHMARK_DRONE_ENTITY =
            ENTITIES.register("deathmark_drone", () ->
                    EntityType.Builder.<DeathmarkDroneEntity>of(DeathmarkDroneEntity::new, MobCategory.MISC)
                            .sized(0.32F, 0.24F)
                            .clientTrackingRange(96)
                            .updateInterval(2)
                            .build("deathmark_drone")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<OverrideDroneEntity>> OVERRIDE_DRONE_ENTITY =
            ENTITIES.register("override_drone", () ->
                    EntityType.Builder.<OverrideDroneEntity>of(OverrideDroneEntity::new, MobCategory.MISC)
                            .sized(0.48F, 0.32F)
                            .eyeHeight(0.24F)
                            .clientTrackingRange(96)
                            .updateInterval(1)
                            .build("override_drone")
            );

    public static final DeferredItem<BarricadeItem> BARRICADE_ITEM = ITEMS.register(
            "barricade",
            () -> new BarricadeItem(new Item.Properties().stacksTo(16), false)
    );

    public static final DeferredItem<BarricadeItem> CASTLE_BARRICADE_ITEM = ITEMS.register(
            "castle_barricade",
            () -> new BarricadeItem(new Item.Properties().stacksTo(16), true)
    );

    public static final DeferredItem<ThermiteItem> THERMITE_ITEM = ITEMS.register(
            "thermite_charge",
            () -> new ThermiteItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<ReinforcementItem> REINFORCEMENT_ITEM = ITEMS.register(
            "reinforcement",
            () -> new ReinforcementItem(new Item.Properties().stacksTo(8))
    );

    public static final DeferredItem<BanditItem> BANDIT_BATTERY_ITEM = ITEMS.register(
            "bandit_battery",
            () -> new BanditItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<SledgeHammerItem> SLEDGE_HAMMER_ITEM = ITEMS.register(
            "sledge_hammer",
            () -> new SledgeHammerItem(new Item.Properties().durability(25))
    );

    public static final DeferredItem<MiraItem> MIRA_WINDOW_ITEM = ITEMS.register(
            "mira_window",
            () -> new MiraItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<MuteItem> MUTE_JAMMER_ITEM = ITEMS.register(
            "mute_jammer",
            () -> new MuteItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<EmpGrenadeItem> EMP_GRENADE_ITEM = ITEMS.register(
            "emp_grenade",
            () -> new EmpGrenadeItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<BreachChargeItem> BREACH_CHARGE_ITEM = ITEMS.register(
            "breach_charge",
            () -> new BreachChargeItem(new Item.Properties().stacksTo(6))
    );

    public static final DeferredItem<BreachDetonatorItem> BREACH_DETONATOR_ITEM = ITEMS.register(
            "breach_detonator",
            () -> new BreachDetonatorItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<DeployableShieldItem> DEPLOYABLE_SHIELD_ITEM = ITEMS.register(
            "deployable_shield",
            () -> new DeployableShieldItem(new Item.Properties().stacksTo(2))
    );

    public static final DeferredItem<FoamLauncherItem> FOAM_LAUNCHER_ITEM = ITEMS.register(
            "foam_launcher",
            () -> new FoamLauncherItem(new Item.Properties().durability(24))
    );

    public static final DeferredItem<PulseSensorItem> PULSE_SENSOR_ITEM = ITEMS.register(
            "pulse_sensor",
            () -> new PulseSensorItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<ImpactGrenadeItem> IMPACT_GRENADE_ITEM = ITEMS.register(
            "impact_grenade",
            () -> new ImpactGrenadeItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<RazorWireItem> RAZOR_WIRE_ITEM = ITEMS.register(
            "razor_wire",
            () -> new RazorWireItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<EntryTrapItem> ENTRY_TRAP_ITEM = ITEMS.register(
            "entry_trap",
            () -> new EntryTrapItem(new Item.Properties().stacksTo(5))
    );

    public static final DeferredItem<ReconDroneItem> RECON_DRONE_ITEM = ITEMS.register(
            "recon_drone",
            () -> new ReconDroneItem(new Item.Properties().stacksTo(2))
    );

    public static final DeferredItem<DroneControllerItem> DRONE_CONTROLLER_ITEM = ITEMS.register(
            "drone_controller",
            () -> new DroneControllerItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<DefuserItem> DEFUSER_ITEM = ITEMS.register(
            "defuser",
            () -> new DefuserItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<MatchTabletItem> MATCH_TABLET_ITEM = ITEMS.register(
            "match_tablet",
            () -> new MatchTabletItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<RappelHookItem> RAPPEL_HOOK_ITEM = ITEMS.register(
            "rappel_hook",
            () -> new RappelHookItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<TacticalScannerItem> TACTICAL_SCANNER_ITEM = ITEMS.register(
            "tactical_scanner",
            () -> new TacticalScannerItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<SignalHackerItem> SIGNAL_HACKER_ITEM = ITEMS.register(
            "signal_hacker",
            () -> new SignalHackerItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<ClusterChargeItem> CLUSTER_CHARGE_ITEM = ITEMS.register(
            "cluster_charge",
            () -> new ClusterChargeItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<StickyCamItem> STICKY_CAM_ITEM = ITEMS.register(
            "sticky_cam",
            () -> new StickyCamItem(new Item.Properties().stacksTo(3))
    );

    public static final DeferredItem<GasCanisterItem> GAS_CANISTER_ITEM = ITEMS.register(
            "gas_canister",
            () -> new GasCanisterItem(new Item.Properties().stacksTo(3))
    );

    public static final DeferredItem<GasDetonatorItem> GAS_DETONATOR_ITEM = ITEMS.register(
            "gas_detonator",
            () -> new GasDetonatorItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<DemolitionDroneItem> DEMO_DRONE_ITEM = ITEMS.register(
            "demo_drone",
            () -> new DemolitionDroneItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<HoloDecoyItem> HOLO_DECOY_ITEM = ITEMS.register(
            "holo_decoy",
            () -> new HoloDecoyItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<TwinShellControllerItem> TWIN_SHELL_CONTROLLER_ITEM = ITEMS.register(
            "twin_shell_controller",
            () -> new TwinShellControllerItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<SilentStepItem> SILENT_STEP_ITEM = ITEMS.register(
            "acoustic_dampener",
            () -> new SilentStepItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<FootprintVisorItem> FOOTPRINT_VISOR_ITEM = ITEMS.register(
            "footprint_visor",
            () -> new FootprintVisorItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<SquadBannerItem> SQUAD_BANNER_ITEM = ITEMS.register(
            "squad_banner",
            () -> new SquadBannerItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<MaverickTorchItem> MAVERICK_TORCH_ITEM = ITEMS.register(
            "maverick_torch",
            () -> new MaverickTorchItem(new Item.Properties().stacksTo(1).durability(240))
    );

    public static final DeferredItem<SuryaGateItem> SURYA_GATE_ITEM = ITEMS.register(
            "surya_gate",
            () -> new SuryaGateItem(new Item.Properties().stacksTo(3))
    );

    public static final DeferredItem<DenariConnectorItem> DENARI_CONNECTOR_ITEM = ITEMS.register(
            "denari_connector",
            () -> new DenariConnectorItem(new Item.Properties().stacksTo(7))
    );

    public static final DeferredItem<SiphonDisruptorItem> SIPHON_DISRUPTOR_ITEM = ITEMS.register(
            "ammo_siphon",
            () -> new SiphonDisruptorItem(new Item.Properties().stacksTo(2))
    );

    public static final DeferredItem<SelmaBreacherItem> SELMA_BREACHER_ITEM = ITEMS.register(
            "selma_breacher",
            () -> new SelmaBreacherItem(new Item.Properties().stacksTo(3))
    );

    public static final DeferredItem<PocketRiftItem> POCKET_RIFT_ITEM = ITEMS.register(
            "pocket_rift",
            () -> new PocketRiftItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<RiftClawsItem> POCKET_CLAWS_ITEM = ITEMS.register(
            "rift_claws",
            () -> new RiftClawsItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<SnapTrapItem> SNAP_TRAP_ITEM = ITEMS.register(
            "snap_trap",
            () -> new SnapTrapItem(new Item.Properties().stacksTo(3))
    );

    public static final DeferredItem<KineticDiscItem> KINETIC_DISC_ITEM = ITEMS.register(
            "kinetic_disc",
            () -> new KineticDiscItem(new Item.Properties().stacksTo(5))
    );

    public static final DeferredItem<SanityStationItem> SANITY_STATION_ITEM = ITEMS.register(
            "sanity_station",
            () -> new SanityStationItem(new Item.Properties().stacksTo(2))
    );

    public static final DeferredItem<NeuraLinkTabletItem> NEURALINK_TABLET_ITEM = ITEMS.register(
            "neuralink_tablet",
            () -> new NeuraLinkTabletItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<BreachSniperItem> BREACH_SNIPER_ITEM = ITEMS.register(
            "breach_sniper",
            () -> new BreachSniperItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<ExplosiveShellItem> EXPLOSIVE_SHELL_ITEM = ITEMS.register(
            "explosive_shell",
            () -> new ExplosiveShellItem(new Item.Properties().stacksTo(16))
    );

    public static final DeferredItem<PestLauncherItem> PEST_LAUNCHER_ITEM = ITEMS.register(
            "pest_launcher",
            () -> new PestLauncherItem(new Item.Properties().stacksTo(6))
    );

    public static final DeferredItem<DeathmarkTrackerItem> DEATHMARK_TRACKER_ITEM = ITEMS.register(
            "deathmark_tracker",
            () -> new DeathmarkTrackerItem(new Item.Properties().stacksTo(6))
    );

    public static final DeferredItem<TacticalRadarItem> TACTICAL_RADAR_ITEM = ITEMS.register(
            "tactical_radar",
            () -> new TacticalRadarItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<MotionScannerItem> MOTION_SCANNER_ITEM = ITEMS.register(
            "motion_scanner",
            () -> new MotionScannerItem(new Item.Properties().stacksTo(6))
    );

    public static final DeferredItem<OverrideDroneItem> OVERRIDE_DRONE_ITEM = ITEMS.register(
            "override_drone",
            () -> new OverrideDroneItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<ElectroClawItem> ELECTRO_CLAW_ITEM = ITEMS.register(
            "electro_claw",
            () -> new ElectroClawItem(new Item.Properties().stacksTo(4))
    );

    public static final DeferredItem<KingCrownItem> KING_CROWN_ITEM = ITEMS.register(
            "king_crown",
            () -> new KingCrownItem(KING_CROWN_ARMOR_MATERIAL, new Item.Properties().durability(650))
    );

    public static final DeferredItem<GrandmasterConsoleItem> GRANDMASTER_CONSOLE_ITEM = ITEMS.register(
            "grandmaster_console",
            () -> new GrandmasterConsoleItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<EchoVisorItem> ECHO_VISOR_ITEM = ITEMS.register(
            "echo_visor",
            () -> new EchoVisorItem(ECHO_VISOR_ARMOR_MATERIAL, new Item.Properties().durability(850))
    );

    public static final DeferredItem<RegicideLinkItem> REGICIDE_LINK_ITEM = ITEMS.register(
            "regicide_link",
            () -> new RegicideLinkItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<ArmorPackItem> ARMOR_PACK_ITEM = ITEMS.register(
            "armor_pack",
            () -> new ArmorPackItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<SiphonWhipItem> SIPHON_WHIP_ITEM = ITEMS.register(
            "life_siphon_whip",
            () -> new SiphonWhipItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<OverclockRelayItem> OVERCLOCK_RELAY_ITEM = ITEMS.register(
            "overclock_relay",
            () -> new OverclockRelayItem(new Item.Properties().stacksTo(2))
    );

    public static final DeferredItem<DeadeyeVisorItem> DEADEYE_VISOR_ITEM = ITEMS.register(
            "deadeye_visor",
            () -> new DeadeyeVisorItem(DEADEYE_VISOR_ARMOR_MATERIAL, new Item.Properties().durability(550))
    );

    public static final DeferredItem<BadCompositionItem> BAD_COMPOSITION_ITEM = ITEMS.register(
            "bad_composition",
            () -> new BadCompositionItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<WendigoTotemItem> WENDIGO_TOTEM_ITEM = ITEMS.register(
            "wendigo_totem",
            () -> new WendigoTotemItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<BadDoctorTrapItem> BAD_DOCTOR_TRAP_ITEM = ITEMS.register(
            "bad_doctor_trap",
            () -> new BadDoctorTrapItem(new Item.Properties().stacksTo(4))
    );

    public Breachable(IEventBus modBus, ModContainer container) {
        SOUNDS.register(modBus);
        ARMOR_MATERIALS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        MENUS.register(modBus);
        container.registerConfig(ModConfig.Type.COMMON, BreachConfig.SPEC);
        container.registerConfig(ModConfig.Type.COMMON, Wave8Config.SPEC, "breachable-wave8.toml");
        modBus.addListener(BreachConfig::onLoad);
        modBus.addListener(BreachConfig::onReload);
        modBus.addListener(Breachable::addCreative);
        modBus.addListener(Breachable::onRegisterAttributes);
        modBus.addListener(BreachNetwork::onRegisterPayloads);
        // Unpacks breachable_guns/ into <gameDir>/tacz/ BEFORE TaCZ's pack finder scans resource/data packs (lang & icons load on launch #1!)
        modBus.addListener(EventPriority.HIGHEST, AddPackFindersEvent.class, TaczGunpackInstaller::onAddPackFinders);
        modBus.addListener(EventPriority.LOWEST, FMLCommonSetupEvent.class, TaczGunpackInstaller::onCommonSetup);

        NeoForge.EVENT_BUS.addListener(BreachCommands::onRegisterCommands);

        NeoForge.EVENT_BUS.addListener(BreachHandler::onAmmoHitBlock);
        NeoForge.EVENT_BUS.addListener(BreachHandler::onExplosionDetonate);
        NeoForge.EVENT_BUS.addListener(BreachHandler::onBlockBreak);

        NeoForge.EVENT_BUS.addListener(BarricadeManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(BarricadeManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(BarricadeManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(BarricadeManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(ThermiteManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(ThermiteManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(ThermiteManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(ThermiteManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(ReinforcementManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(ReinforcementManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(ReinforcementManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(BanditManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(BanditManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(BanditManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(ElectroClawManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(KingManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(KingManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(EchoVisorManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(EchoVisorManager::onEntitySound);
        NeoForge.EVENT_BUS.addListener(EchoVisorManager::onPositionSound);
        NeoForge.EVENT_BUS.addListener(EchoVisorManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(RegicideManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(RegicideManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(ArmorPackManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(ArmorPackManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(ArmorPackManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, ArmorPackManager::onLivingDamagePre);
        NeoForge.EVENT_BUS.addListener(ArmorPackManager::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(ArmorPackManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(SiphonWhipManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SiphonWhipManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(OverclockRelayManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(OverclockRelayManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(OverclockRelayManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(OverclockRelayManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(DeadeyeManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(DeadeyeManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(BadCompositionManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(BadCompositionManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(BadCompositionManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(WendigoManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(WendigoManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(DeadeyeHomingManager::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(DeadeyeHomingManager::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(DeadeyeHomingManager::onServerTickPre);
        NeoForge.EVENT_BUS.addListener(DeadeyeHomingManager::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(DeadeyeHomingManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(BadDoctorManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(BadDoctorManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(BadDoctorManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(BadDoctorManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(SledgeManager::onLeftClickBlock);

        NeoForge.EVENT_BUS.addListener(MiraManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(MiraManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(MiraManager::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(MiraManager::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(MiraManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(MuteManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(MuteManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(MuteManager::onLeftClickBlock);

        NeoForge.EVENT_BUS.addListener(BreachChargeManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(BreachChargeManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(BreachChargeManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(BreachChargeManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(ShieldManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(ShieldManager::onLeftClickBlock);

        NeoForge.EVENT_BUS.addListener(RazorWireManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(RazorWireManager::onRightClickBlock);

        NeoForge.EVENT_BUS.addListener(EntryTrapManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(EntryTrapManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(EntryTrapManager::onRightClickBlock);

        NeoForge.EVENT_BUS.addListener(PulseSensorManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(TacticalScannerManager::onServerTick);

        NeoForge.EVENT_BUS.addListener(RappelManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(RappelManager::onPlayerDeath);
        NeoForge.EVENT_BUS.addListener(RappelManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(DroneManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(DroneManager::onPlayerDamaged);
        NeoForge.EVENT_BUS.addListener(DroneManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(DroneManager::onPlayerLogin);

        NeoForge.EVENT_BUS.addListener(SignalHackerManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SignalHackerManager::onPlayerDeath);
        NeoForge.EVENT_BUS.addListener(SignalHackerManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(ClusterChargeManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(ClusterChargeManager::onLeftClickBlock);

        NeoForge.EVENT_BUS.addListener(GasManager::onServerTick);

        NeoForge.EVENT_BUS.addListener(MaverickTorchManager::onServerTick);

        NeoForge.EVENT_BUS.addListener(SuryaGateManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SuryaGateManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(SuryaGateManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(SuryaGateManager::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(SuryaGateManager::onPlayerChangedDimension);

        NeoForge.EVENT_BUS.addListener(DenariManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SiphonManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onPlayerDamaged);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onItemToss);
        NeoForge.EVENT_BUS.addListener(PocketDimensionManager::onLeftClickBlock);

        NeoForge.EVENT_BUS.addListener(SnapTrapManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SnapTrapManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(SnapTrapManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(SnapTrapManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(KineticBarrierManager::onLeftClickBlock);

        NeoForge.EVENT_BUS.addListener(TwinShellManager::onPlayerDeath);
        NeoForge.EVENT_BUS.addListener(TwinShellManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(SilentStepManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SilentStepManager::onEntitySound);
        NeoForge.EVENT_BUS.addListener(SilentStepManager::onPositionSound);
        NeoForge.EVENT_BUS.addListener(SilentStepManager::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(SilentStepManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(FootprintManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(FootprintManager::onPlayerDamaged);
        NeoForge.EVENT_BUS.addListener(FootprintManager::onPlayerDeath);
        NeoForge.EVENT_BUS.addListener(FootprintManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(SquadManager::onPlayerLogout);

        NeoForge.EVENT_BUS.addListener(SuperbWarfareCompat::onProjectileImpact);
        NeoForge.EVENT_BUS.addListener(SuperbWarfareCompat::onServerTick);

        NeoForge.EVENT_BUS.addListener(MatchManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(MatchManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(MatchManager::onPlayerDamage);
        NeoForge.EVENT_BUS.addListener(MatchManager::onPlayerDamagePost);
        NeoForge.EVENT_BUS.addListener(MatchManager::onPlayerDeath);
        NeoForge.EVENT_BUS.addListener(MatchManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(MatchManager::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(MatchManager::onServerStopped);
        NeoForge.EVENT_BUS.addListener(TacticalMapGenerator::onServerStarted);

        BarricadeManager.registerTaczMeleeHook();
        RazorWireManager.registerTaczMeleeHook();
        KineticBarrierManager.registerTaczMeleeHook();
        NeoForge.EVENT_BUS.addListener(SanityManager::onLivingDamagePost);
        NeoForge.EVENT_BUS.addListener(SanityManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SanityManager::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(SanityManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(SanityStationManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SanityStationManager::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(SanityStationManager::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(SanityStationManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(PsychologistManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(BreachSniperManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(BreachSniperManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(SpectatorHudManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(SpectatorHudManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(LeanManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(LeanManager::onPlayerTickPost);
        NeoForge.EVENT_BUS.addListener(LeanManager::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(LeanManager::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(LeanManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(LeanManager::onPlayerDeath);
        NeoForge.EVENT_BUS.addListener(TacticalInventoryManager::onPlayerTickPost);
        NeoForge.EVENT_BUS.addListener(TacticalInventoryManager::onItemToss);
        NeoForge.EVENT_BUS.addListener(TacticalInventoryManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(DeimosManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(DeimosManager::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(DeimosManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(TacticalRadarManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(TacticalRadarManager::onPlayerLogout);
        NeoForge.EVENT_BUS.addListener(MotionScannerManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(MotionScannerManager::onPlayerLogout);
        RealisticReloadHandler.registerTaczReloadHook();
        EchoVisorManager.registerTaczGunFireHook();
        LeanManager.registerTaczReloadCancelHook();
        SanityManager.registerTaczFumbleHook();
        SuperbWarfareCompat.registerHooks();
    }

    private static void onRegisterAttributes(EntityAttributeCreationEvent event) {
        event.put(RECON_DRONE_ENTITY.get(), ReconDroneEntity.createAttributes().build());
        event.put(STICKY_CAM_ENTITY.get(), StickyCamEntity.createAttributes().build());
        event.put(DEMO_DRONE_ENTITY.get(), DemolitionDroneEntity.createAttributes().build());
        event.put(HOLO_DECOY_ENTITY.get(), HoloDecoyEntity.createAttributes().build());
        event.put(TWIN_SHELL_ENTITY.get(), TwinShellEntity.createAttributes().build());
        event.put(SQUAD_MINION_ENTITY.get(), SquadMinionEntity.createAttributes().build());
        event.put(OVERRIDE_DRONE_ENTITY.get(), OverrideDroneEntity.createAttributes().build());
    }

    private static void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.COMBAT || event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(BARRICADE_ITEM);
            event.accept(CASTLE_BARRICADE_ITEM);
            event.accept(REINFORCEMENT_ITEM);
            event.accept(BANDIT_BATTERY_ITEM);
            event.accept(MIRA_WINDOW_ITEM);
            event.accept(MUTE_JAMMER_ITEM);
            event.accept(DEPLOYABLE_SHIELD_ITEM);
            event.accept(RAZOR_WIRE_ITEM);
            event.accept(ENTRY_TRAP_ITEM);
            event.accept(FOAM_LAUNCHER_ITEM);
            event.accept(PULSE_SENSOR_ITEM);
            event.accept(TACTICAL_SCANNER_ITEM);
            event.accept(RAPPEL_HOOK_ITEM);
            event.accept(RECON_DRONE_ITEM);
            event.accept(DRONE_CONTROLLER_ITEM);
            event.accept(DEFUSER_ITEM);
            event.accept(MATCH_TABLET_ITEM);
            event.accept(THERMITE_ITEM);
            event.accept(SLEDGE_HAMMER_ITEM);
            event.accept(EMP_GRENADE_ITEM);
            event.accept(IMPACT_GRENADE_ITEM);
            event.accept(BREACH_CHARGE_ITEM);
            event.accept(BREACH_DETONATOR_ITEM);
            event.accept(SIGNAL_HACKER_ITEM);
            event.accept(CLUSTER_CHARGE_ITEM);
            event.accept(STICKY_CAM_ITEM);
            event.accept(GAS_CANISTER_ITEM);
            event.accept(GAS_DETONATOR_ITEM);
            event.accept(DEMO_DRONE_ITEM);
            event.accept(HOLO_DECOY_ITEM);
            event.accept(TWIN_SHELL_CONTROLLER_ITEM);
            event.accept(SILENT_STEP_ITEM);
            event.accept(FOOTPRINT_VISOR_ITEM);
            event.accept(SQUAD_BANNER_ITEM);
            event.accept(MAVERICK_TORCH_ITEM);
            event.accept(SURYA_GATE_ITEM);
            event.accept(DENARI_CONNECTOR_ITEM);
            event.accept(SIPHON_DISRUPTOR_ITEM);
            event.accept(SELMA_BREACHER_ITEM);
            event.accept(POCKET_RIFT_ITEM);
            event.accept(POCKET_CLAWS_ITEM);
            event.accept(SNAP_TRAP_ITEM);
            event.accept(KINETIC_DISC_ITEM);
            event.accept(SANITY_STATION_ITEM);
            event.accept(NEURALINK_TABLET_ITEM);
            event.accept(BREACH_SNIPER_ITEM);
            event.accept(EXPLOSIVE_SHELL_ITEM);
            event.accept(PEST_LAUNCHER_ITEM);
            event.accept(DEATHMARK_TRACKER_ITEM);
            event.accept(TACTICAL_RADAR_ITEM);
            event.accept(MOTION_SCANNER_ITEM);
            event.accept(OVERRIDE_DRONE_ITEM);
            event.accept(ELECTRO_CLAW_ITEM);
            event.accept(KING_CROWN_ITEM);
            event.accept(GRANDMASTER_CONSOLE_ITEM);
            event.accept(ECHO_VISOR_ITEM);
            event.accept(REGICIDE_LINK_ITEM);
            event.accept(ARMOR_PACK_ITEM);
            event.accept(SIPHON_WHIP_ITEM);
            event.accept(OVERCLOCK_RELAY_ITEM);
            event.accept(DEADEYE_VISOR_ITEM);
            event.accept(BAD_COMPOSITION_ITEM);
            event.accept(WENDIGO_TOTEM_ITEM);
            event.accept(BAD_DOCTOR_TRAP_ITEM);
        }
    }
}
