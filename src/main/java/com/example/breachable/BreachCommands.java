package com.example.breachable;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class BreachCommands {
    private BreachCommands() {}

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();

        dispatcher.register(Commands.literal("breach")
                .then(Commands.literal("menu")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            MatchManager.openMenuForPlayer(ctx.getSource().getLevel(), player);
                            return 1;
                        }))
                .then(Commands.literal("start")
                        .requires(s -> s.hasPermission(2))
                        .executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getEntity() instanceof ServerPlayer sp ? sp : null;
                            return MatchManager.startMatch(ctx.getSource().getLevel(), p) ? 1 : 0;
                        }))
                .then(Commands.literal("stop")
                        .requires(s -> s.hasPermission(2))
                        .executes(ctx -> {
                            MatchManager.stopMatch(ctx.getSource().getLevel(), Component.translatable("cmd.breachable.match_stopped"));
                            return 1;
                        }))
                .then(Commands.literal("skip")
                        .requires(s -> s.hasPermission(2))
                        .executes(ctx -> {
                            MatchManager.skipCurrentPhase(ctx.getSource().getLevel());
                            return 1;
                        }))
                .then(Commands.literal("kit")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("save")
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                                .executes(ctx -> {
                                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                                    String team = ArenaData.KitDefinition.normalizeTeam(StringArgumentType.getString(ctx, "team"));
                                                    String name = ArenaData.sanitizeId(StringArgumentType.getString(ctx, "name"));
                                                    ArenaData data = ArenaData.get(ctx.getSource().getLevel());
                                                    ArenaData.KitDefinition existing = data.getKits().get(name);
                                                    ArenaData.KitDefinition captured = ArenaData.KitDefinition.captureFromPlayer(name, team, player);
                                                    if (existing != null) captured.description = existing.description;
                                                    data.saveKit(captured);
                                                    ctx.getSource().sendSuccess(
                                                            () -> Component.translatable("msg.breachable.kit_saved", name, team),
                                                            true
                                                    );
                                                    MatchManager.broadcastSync(ctx.getSource().getLevel());
                                                    return 1;
                                                }))))
                        .then(Commands.literal("rename")
                                .then(Commands.argument("oldName", StringArgumentType.word())
                                        .then(Commands.argument("newName", StringArgumentType.greedyString())
                                                .executes(ctx -> {
                                                    String oldName = StringArgumentType.getString(ctx, "oldName");
                                                    String newName = StringArgumentType.getString(ctx, "newName");
                                                    String res = MatchManager.renameKitGlobal(ctx.getSource().getLevel(), oldName, newName);
                                                    if (res == null) {
                                                        ctx.getSource().sendFailure(Component.translatable("msg.breachable.kit_rename_failed"));
                                                        return 0;
                                                    }
                                                    ctx.getSource().sendSuccess(
                                                            () -> Component.translatable("msg.breachable.kit_renamed", oldName, res),
                                                            true
                                                    );
                                                    return 1;
                                                }))))
                        .then(Commands.literal("edit")
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String name = StringArgumentType.getString(ctx, "name").trim();
                                            MatchManager.openKitEditor(ctx.getSource().getLevel(), player, name);
                                            return 1;
                                        })))
                        .then(Commands.literal("desc")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .then(Commands.argument("description", StringArgumentType.greedyString())
                                                .executes(ctx -> {
                                                    ServerLevel lvl = ctx.getSource().getLevel();
                                                    String name = StringArgumentType.getString(ctx, "name");
                                                    String desc = StringArgumentType.getString(ctx, "description");
                                                    ArenaData data = ArenaData.get(lvl);
                                                    ArenaData.KitDefinition kit = data.getKits().get(name);
                                                    if (kit == null) {
                                                        ctx.getSource().sendFailure(Component.translatable("cmd.breachable.kit_not_found", name));
                                                        return 0;
                                                    }
                                                    kit.description = ArenaData.KitDefinition.sanitizeDescription(desc);
                                                    GlobalKitStore.onKitDescriptionUpdated(kit);
                                                    data.markDirty();
                                                    MatchManager.broadcastSync(lvl);
                                                    ctx.getSource().sendSuccess(
                                                            () -> Component.translatable("msg.breachable.kit_desc_saved", kit.name),
                                                            true
                                                    );
                                                    return 1;
                                                })))))
                .then(Commands.literal("generate")
                        .requires(s -> s.hasPermission(2))
                        .executes(ctx -> runGenerate(ctx.getSource(),
                                TacticalMapGenerator.DEFAULT_SIDE,
                                TacticalMapGenerator.DEFAULT_FLOORS,
                                "office", null))
                        .then(Commands.argument("size", IntegerArgumentType.integer(TacticalMapGenerator.MIN_SIDE, TacticalMapGenerator.MAX_SIDE))
                                .executes(ctx -> runGenerate(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "size"),
                                        TacticalMapGenerator.DEFAULT_FLOORS,
                                        "office", null))
                                .then(Commands.argument("floors", IntegerArgumentType.integer(TacticalMapGenerator.MIN_FLOORS, TacticalMapGenerator.MAX_FLOORS))
                                        .executes(ctx -> runGenerate(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "size"),
                                                IntegerArgumentType.getInteger(ctx, "floors"),
                                                "office", null))
                                        .then(Commands.argument("theme", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(TacticalMapGenerator.Theme.names(), b))
                                                .executes(ctx -> runGenerate(ctx.getSource(),
                                                        IntegerArgumentType.getInteger(ctx, "size"),
                                                        IntegerArgumentType.getInteger(ctx, "floors"),
                                                        StringArgumentType.getString(ctx, "theme"), null))
                                                .then(Commands.argument("seed", StringArgumentType.word())
                                                        .executes(ctx -> runGenerate(ctx.getSource(),
                                                                IntegerArgumentType.getInteger(ctx, "size"),
                                                                IntegerArgumentType.getInteger(ctx, "floors"),
                                                                StringArgumentType.getString(ctx, "theme"),
                                                                StringArgumentType.getString(ctx, "seed"))))))))
                .then(Commands.literal("bots")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.argument("atk", IntegerArgumentType.integer(0, MatchManager.MAX_BOTS_PER_TEAM))
                                .then(Commands.argument("def", IntegerArgumentType.integer(0, MatchManager.MAX_BOTS_PER_TEAM))
                                        .executes(ctx -> {
                                            int atk = IntegerArgumentType.getInteger(ctx, "atk");
                                            int def = IntegerArgumentType.getInteger(ctx, "def");
                                            MatchManager.setMatchBotCounts(ctx.getSource().getLevel(), atk, def);
                                            ctx.getSource().sendSuccess(
                                                    () -> Component.translatable("cmd.breachable.bots_set", atk, def),
                                                    true
                                            );
                                            return 1;
                                        }))))
                .then(Commands.literal("squad")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            SquadManager.openConfigScreen(ctx.getSource().getLevel(), player);
                            return 1;
                        }))
                .then(Commands.literal("spawn")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("add")
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                                .executes(ctx -> {
                                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                                    String t = StringArgumentType.getString(ctx, "team").trim().toUpperCase();
                                                    boolean isAtk = t.equals("ATK") || t.equals("T");
                                                    String name = StringArgumentType.getString(ctx, "name");
                                                    String saved = MatchManager.addNamedSpawn(ctx.getSource().getLevel(), player, isAtk, name);
                                                    ctx.getSource().sendSuccess(
                                                            () -> Component.translatable(isAtk ? "msg.breachable.atk_spawn_added" : "msg.breachable.def_spawn_added", saved),
                                                            true
                                                    );
                                                    return 1;
                                                }))))
                        .then(Commands.literal("rename")
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .then(Commands.argument("number", IntegerArgumentType.integer(1, 50))
                                                .then(Commands.argument("newName", StringArgumentType.greedyString())
                                                        .executes(ctx -> {
                                                            String t = StringArgumentType.getString(ctx, "team").trim().toUpperCase();
                                                            boolean isAtk = t.equals("ATK") || t.equals("T");
                                                            int num = IntegerArgumentType.getInteger(ctx, "number");
                                                            String newName = StringArgumentType.getString(ctx, "newName");
                                                            String res = MatchManager.renameNamedSpawn(ctx.getSource().getLevel(), isAtk, num - 1, newName);
                                                            if (res == null) {
                                                                ctx.getSource().sendFailure(Component.translatable("cmd.breachable.spawn_not_found", num));
                                                                return 0;
                                                            }
                                                            ctx.getSource().sendSuccess(
                                                                    () -> Component.translatable("cmd.breachable.spawn_renamed", num, res),
                                                                    true
                                                            );
                                                            return 1;
                                                        }))))))
                .then(Commands.literal("site")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("add")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String name = StringArgumentType.getString(ctx, "name");
                                            ArenaData.PlantSite site = MatchManager.addNamedSite(ctx.getSource().getLevel(), player, name, null);
                                            ctx.getSource().sendSuccess(
                                                    () -> Component.translatable("msg.breachable.site_set", site.name(), String.format("%.1f", site.radius())),
                                                    true
                                            );
                                            return 1;
                                        })
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(2.0, 20.0))
                                                .executes(ctx -> {
                                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                                    String name = StringArgumentType.getString(ctx, "name");
                                                    double radius = DoubleArgumentType.getDouble(ctx, "radius");
                                                    ArenaData.PlantSite site = MatchManager.addNamedSite(ctx.getSource().getLevel(), player, name, radius);
                                                    ctx.getSource().sendSuccess(
                                                            () -> Component.translatable("msg.breachable.site_set", site.name(), String.format("%.1f", site.radius())),
                                                            true
                                                    );
                                                    return 1;
                                                }))))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("site", StringArgumentType.greedyString())
                                        .suggests((ctx, builder) -> {
                                            ArenaData.ArenaConfig arena = ArenaData.get(ctx.getSource().getLevel()).getSelectedArena();
                                            if (arena != null) {
                                                for (ArenaData.PlantSite s : arena.plantSites) {
                                                    builder.suggest(s.name());
                                                }
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> {
                                            String target = StringArgumentType.getString(ctx, "site");
                                            String removed = MatchManager.deleteSiteByNameOrNumber(ctx.getSource().getLevel(), target);
                                            if (removed == null) {
                                                ctx.getSource().sendFailure(Component.translatable("cmd.breachable.site_not_found", target));
                                                return 0;
                                            }
                                            ctx.getSource().sendSuccess(
                                                    () -> Component.translatable("msg.breachable.site_deleted", removed),
                                                    true
                                            );
                                            return 1;
                                        })))
                        .then(Commands.literal("clear")
                                .executes(ctx -> {
                                    int count = MatchManager.clearAllSites(ctx.getSource().getLevel());
                                    ctx.getSource().sendSuccess(
                                            () -> Component.translatable("msg.breachable.sites_cleared", count),
                                            true
                                    );
                                    return count;
                                }))
                        .then(Commands.literal("list")
                                .executes(ctx -> {
                                    ArenaData.ArenaConfig arena = ArenaData.get(ctx.getSource().getLevel()).getSelectedArena();
                                    if (arena == null || arena.plantSites.isEmpty()) {
                                        ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.site_list_empty"), false);
                                        return 0;
                                    }
                                    StringBuilder sb = new StringBuilder();
                                    for (int i = 0; i < arena.plantSites.size(); i++) {
                                        ArenaData.PlantSite s = arena.plantSites.get(i);
                                        if (i > 0) sb.append(" §7| ");
                                        sb.append("§e#").append(i + 1).append(" ").append(s.name())
                                                .append(" §7(").append(s.center().getX()).append(",")
                                                .append(s.center().getY()).append(",").append(s.center().getZ())
                                                .append(" r=").append(String.format("%.1f", s.radius())).append(")");
                                    }
                                    String summary = sb.toString();
                                    ctx.getSource().sendSuccess(
                                            () -> Component.translatable("cmd.breachable.site_list_header", arena.name, summary),
                                            false
                                    );
                                    return arena.plantSites.size();
                                })))
                .then(Commands.literal("reset")
                        .requires(s -> s.hasPermission(2))
                        .executes(ctx -> {
                            ServerLevel level = ctx.getSource().getLevel();
                            int count = ResetData.get(level).restoreAll(level);
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("cmd.breachable.reset_done", count),
                                    true
                            );
                            return count;
                        }))
                .then(Commands.literal("clear")
                        .requires(s -> s.hasPermission(2))
                        .executes(ctx -> {
                            ServerLevel level = ctx.getSource().getLevel();
                            ResetData.clearAllModData(level);
                            ResetData.get(level).clearTrackedOnly();
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("cmd.breachable.clear_done"),
                                    true
                            );
                            return 1;
                        }))
                .then(Commands.literal("status")
                        .requires(s -> s.hasPermission(2))
                        .executes(ctx -> {
                            ServerLevel level = ctx.getSource().getLevel();
                            int tracked = ResetData.get(level).getTrackedCount();
                            int barricades = BarricadeData.get(level).getGroupCount();
                            int reinforcements = ReinforcementData.get(level).getGroupCount();
                            int miras = MiraData.get(level).getWindowCount();
                            int bandits = BanditData.get(level).getCount();
                            int mutes = MuteData.get(level).getCount();
                            int charges = BreachChargeData.get(level).getCount();
                            int thermites = ThermiteData.get(level).getCount();
                            int shields = ShieldData.get(level).getCount();
                            int wires = RazorWireData.get(level).getCount();
                            int traps = EntryTrapData.get(level).getCount();
                            int drones = DroneManager.getDroneCount(level);
                            int foam = FoamData.get(level).getCount();
                            ctx.getSource().sendSuccess(
                                    () -> Component.literal(
                                            "§b[Breachable] §fPhase: §e" + MatchManager.getPhase().name()
                                                    + " §7| §fReset: §e" + tracked
                                                    + " §7| §fBarricades: §e" + barricades
                                                    + " §7| §fReinf.: §e" + reinforcements
                                                    + " §7| §fMira: §e" + miras
                                                    + " §7| §fBandit: §e" + bandits
                                                    + " §7| §fMute: §e" + mutes
                                                    + " §7| §fCharges: §e" + charges
                                                    + " §7| §fThermite: §e" + thermites
                                                    + " §7| §fShields: §e" + shields
                                                    + " §7| §fWire: §e" + wires
                                                    + " §7| §fTraps: §e" + traps
                                                    + " §7| §fDrones: §e" + drones
                                                    + " §7| §fFoam: §e" + foam
                                    ),
                                    false
                            );
                            return 1;
                        }))
        );
    }

    private static int runGenerate(
            CommandSourceStack source,
            int side,
            int floors,
            String rawTheme,
            @org.jetbrains.annotations.Nullable String rawSeed
    ) {
        ServerLevel level = source.getLevel();
        TacticalMapGenerator.Theme theme = TacticalMapGenerator.Theme.parse(rawTheme);
        long seed = TacticalMapGenerator.parseSeed(rawSeed);
        TacticalMapGenerator.GenerationResult res;
        if (source.getEntity() instanceof ServerPlayer player) {
            res = TacticalMapGenerator.generateAroundPlayer(level, player, side, floors, theme, seed);
        } else {
            res = TacticalMapGenerator.generateAt(level, net.minecraft.core.BlockPos.containing(source.getPosition()), side, floors, theme, seed, null);
        }
        source.sendSuccess(
                () -> Component.translatable(
                        "cmd.breachable.generate_done",
                        res.arenaName(),
                        res.side(),
                        res.side(),
                        res.floors(),
                        res.theme().id,
                        String.valueOf(res.seed()),
                        res.siteFloor()
                ),
                true
        );
        return 1;
    }
}
