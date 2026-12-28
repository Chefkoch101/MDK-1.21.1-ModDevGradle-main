package com.example.breachable;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.Collection;
import java.util.List;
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
                .then(Commands.literal("sanity")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("get")
                                .executes(ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    float val = SanityManager.getSanity(p.getUUID());
                                    ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_get", p.getGameProfile().getName(), String.format("%.2f", val)), false);
                                    return 1;
                                })
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> {
                                            ServerPlayer p = EntityArgument.getPlayer(ctx, "target");
                                            float val = SanityManager.getSanity(p.getUUID());
                                            ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_get", p.getGameProfile().getName(), String.format("%.2f", val)), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("set")
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0, 1.0))
                                        .executes(ctx -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            float val = (float) DoubleArgumentType.getDouble(ctx, "value");
                                            SanityManager.setSanity(p, val);
                                            ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_set", p.getGameProfile().getName(), String.format("%.2f", SanityManager.getSanity(p.getUUID()))), true);
                                            return 1;
                                        })
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(ctx -> {
                                                    float val = (float) DoubleArgumentType.getDouble(ctx, "value");
                                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                    for (ServerPlayer p : targets) SanityManager.setSanity(p, val);
                                                    ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_set_multi", targets.size(), String.format("%.2f", val)), true);
                                                    return targets.size();
                                                }))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("delta", DoubleArgumentType.doubleArg(-1.0, 1.0))
                                        .executes(ctx -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            float delta = (float) DoubleArgumentType.getDouble(ctx, "delta");
                                            float next = SanityManager.addSanity(p, delta);
                                            ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_set", p.getGameProfile().getName(), String.format("%.2f", next)), true);
                                            return 1;
                                        })
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(ctx -> {
                                                    float delta = (float) DoubleArgumentType.getDouble(ctx, "delta");
                                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                                    for (ServerPlayer p : targets) SanityManager.addSanity(p, delta);
                                                    ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_add_multi", targets.size(), String.format("%+.2f", delta)), true);
                                                    return targets.size();
                                                }))))
                        .then(Commands.literal("sitepair")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("create")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String name = StringArgumentType.getString(ctx, "name");
                                            ArenaData.SitePair pair = MatchManager.createOrGetSitePair(ctx.getSource().getLevel(), name);
                                            if (pair == null) {
                                                ctx.getSource().sendFailure(Component.translatable("msg.breachable.create_arena_first"));
                                                return 0;
                                            }
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_created", pair.name), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("setA")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String name = StringArgumentType.getString(ctx, "name");
                                            ArenaData.SitePair pair = MatchManager.setSitePairBomb(ctx.getSource().getLevel(), player, name, true, null);
                                            if (pair == null) return 0;
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_point_set", pair.name, "A"), true);
                                            return 1;
                                        })
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.5, 64.0))
                                                .executes(ctx -> {
                                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                                    String name = StringArgumentType.getString(ctx, "name");
                                                    double radius = DoubleArgumentType.getDouble(ctx, "radius");
                                                    ArenaData.SitePair pair = MatchManager.setSitePairBomb(ctx.getSource().getLevel(), player, name, true, radius);
                                                    if (pair == null) return 0;
                                                    ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_point_set", pair.name, "A"), true);
                                                    return 1;
                                                }))))
                        .then(Commands.literal("setB")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String name = StringArgumentType.getString(ctx, "name");
                                            ArenaData.SitePair pair = MatchManager.setSitePairBomb(ctx.getSource().getLevel(), player, name, false, null);
                                            if (pair == null) return 0;
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_point_set", pair.name, "B"), true);
                                            return 1;
                                        })
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.5, 64.0))
                                                .executes(ctx -> {
                                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                                    String name = StringArgumentType.getString(ctx, "name");
                                                    double radius = DoubleArgumentType.getDouble(ctx, "radius");
                                                    ArenaData.SitePair pair = MatchManager.setSitePairBomb(ctx.getSource().getLevel(), player, name, false, radius);
                                                    if (pair == null) return 0;
                                                    ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_point_set", pair.name, "B"), true);
                                                    return 1;
                                                }))))
                        .then(Commands.literal("addspawn")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String name = StringArgumentType.getString(ctx, "name");
                                            ArenaData.SitePair pair = MatchManager.addSitePairDefSpawn(ctx.getSource().getLevel(), player, name);
                                            if (pair == null) return 0;
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_spawn_added", pair.name, pair.defSpawns.size()), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("clearspawns")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String name = StringArgumentType.getString(ctx, "name");
                                            int n = MatchManager.clearSitePairDefSpawns(ctx.getSource().getLevel(), name);
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_spawns_cleared", name, n), true);
                                            return n;
                                        })))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String name = StringArgumentType.getString(ctx, "name");
                                            boolean ok = MatchManager.deleteSitePair(ctx.getSource().getLevel(), name);
                                            if (!ok) {
                                                ctx.getSource().sendFailure(Component.translatable("cmd.breachable.site_not_found", name));
                                                return 0;
                                            }
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_pair_deleted", name), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("mode")
                                .executes(ctx -> {
                                    ArenaData.ArenaConfig arena = ArenaData.get(ctx.getSource().getLevel()).getSelectedArena();
                                    if (arena == null) {
                                        ctx.getSource().sendFailure(Component.translatable("msg.breachable.create_arena_first"));
                                        return 0;
                                    }
                                    String eff = MatchManager.usesSitePairs(arena) ? "PAIRS" : "LEGACY";
                                    String ov = MatchManager.getGlobalSiteSystemOverride();
                                    ctx.getSource().sendSuccess(() -> Component.translatable(
                                            "msg.breachable.site_mode_status", arena.name, arena.siteSystemMode, eff, ov), false);
                                    return 1;
                                })
                                .then(Commands.literal("pairs")
                                        .executes(ctx -> {
                                            String res = MatchManager.setArenaSiteSystemMode(ctx.getSource().getLevel(), "PAIRS");
                                            if (res == null) {
                                                ctx.getSource().sendFailure(Component.translatable("msg.breachable.create_arena_first"));
                                                return 0;
                                            }
                                            String ov = MatchManager.getGlobalSiteSystemOverride();
                                            ArenaData.ArenaConfig arena = ArenaData.get(ctx.getSource().getLevel()).getSelectedArena();
                                            String an = arena != null ? arena.name : "?";
                                            if (!"ARENA".equals(ov)) {
                                                ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_mode_set_overridden", res, ov), true);
                                            } else {
                                                ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_mode_set", an, res), true);
                                            }
                                            return 1;
                                        }))
                                .then(Commands.literal("legacy")
                                        .executes(ctx -> {
                                            String res = MatchManager.setArenaSiteSystemMode(ctx.getSource().getLevel(), "LEGACY");
                                            if (res == null) {
                                                ctx.getSource().sendFailure(Component.translatable("msg.breachable.create_arena_first"));
                                                return 0;
                                            }
                                            String ov = MatchManager.getGlobalSiteSystemOverride();
                                            ArenaData.ArenaConfig arena = ArenaData.get(ctx.getSource().getLevel()).getSelectedArena();
                                            String an = arena != null ? arena.name : "?";
                                            if (!"ARENA".equals(ov)) {
                                                ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_mode_set_overridden", res, ov), true);
                                            } else {
                                                ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.site_mode_set", an, res), true);
                                            }
                                            return 1;
                                        })))
                        .then(Commands.literal("list")
                                .executes(ctx -> {
                                    ArenaData.ArenaConfig arena = ArenaData.get(ctx.getSource().getLevel()).getSelectedArena();
                                    if (arena == null || arena.sitePairs.isEmpty()) {
                                        ctx.getSource().sendSuccess(() -> Component.translatable("gui.breachable.admin.pairs_empty"), false);
                                        return 0;
                                    }
                                    StringBuilder sb = new StringBuilder();
                                    for (int i = 0; i < arena.sitePairs.size(); i++) {
                                        ArenaData.SitePair p = arena.sitePairs.get(i);
                                        if (i > 0) sb.append(" §7| ");
                                        sb.append("§b").append(p.name)
                                                .append(" §7[A:").append(p.siteA != null ? "§aOK" : "§c--")
                                                .append("§7 B:").append(p.siteB != null ? "§aOK" : "§c--")
                                                .append("§7 Spawns:").append(p.defSpawns.size()).append("]");
                                    }
                                    String msg = sb.toString();
                                    ctx.getSource().sendSuccess(() -> Component.literal("§6[SitePairs] " + msg), false);
                                    return arena.sitePairs.size();
                                })))
                .then(Commands.literal("cam")
                        .requires(s -> s.hasPermission(2))
                        .then(Commands.literal("add")
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    ArenaData.DefaultCam cam = MatchManager.addDefaultCamFromLook(ctx.getSource().getLevel(), player, null);
                                    if (cam == null) {
                                        ctx.getSource().sendFailure(Component.translatable("msg.breachable.create_arena_first"));
                                        return 0;
                                    }
                                    ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.default_cam_added", cam.name()), true);
                                    return 1;
                                })
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            String name = StringArgumentType.getString(ctx, "name");
                                            ArenaData.DefaultCam cam = MatchManager.addDefaultCamFromLook(ctx.getSource().getLevel(), player, name);
                                            if (cam == null) {
                                                ctx.getSource().sendFailure(Component.translatable("msg.breachable.create_arena_first"));
                                                return 0;
                                            }
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.default_cam_added", cam.name()), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("delete")
                                .then(Commands.argument("cam", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String target = StringArgumentType.getString(ctx, "cam");
                                            String removed = MatchManager.deleteDefaultCamByNameOrNumber(ctx.getSource().getLevel(), target);
                                            if (removed == null) {
                                                ctx.getSource().sendFailure(Component.translatable("cmd.breachable.site_not_found", target));
                                                return 0;
                                            }
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.default_cam_deleted", removed), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("clear")
                                .executes(ctx -> {
                                    int n = MatchManager.clearDefaultCams(ctx.getSource().getLevel());
                                    ctx.getSource().sendSuccess(() -> Component.translatable("msg.breachable.default_cams_cleared", n), true);
                                    return n;
                                }))
                        .then(Commands.literal("list")
                                .executes(ctx -> {
                                    ArenaData.ArenaConfig arena = ArenaData.get(ctx.getSource().getLevel()).getSelectedArena();
                                    if (arena == null || arena.defaultCams.isEmpty()) {
                                        ctx.getSource().sendSuccess(() -> Component.translatable("gui.breachable.admin.cams_empty"), false);
                                        return 0;
                                    }
                                    StringBuilder sb = new StringBuilder();
                                    for (int i = 0; i < arena.defaultCams.size(); i++) {
                                        ArenaData.DefaultCam c = arena.defaultCams.get(i);
                                        if (i > 0) sb.append(" §7| ");
                                        sb.append("§3#").append(i + 1).append(" ").append(c.name())
                                                .append(" §7(").append(c.attachBlock().getX()).append(",")
                                                .append(c.attachBlock().getY()).append(",").append(c.attachBlock().getZ()).append(")");
                                    }
                                    String msg = sb.toString();
                                    ctx.getSource().sendSuccess(() -> Component.literal("§b[DefaultCams] " + msg), false);
                                    return arena.defaultCams.size();
                                })))
                .then(Commands.literal("reset")
                                .executes(ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    SanityManager.resetPlayer(p);
                                    ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_reset", p.getGameProfile().getName()), true);
                                    return 1;
                                })
                                .then(Commands.literal("all")
                                        .executes(ctx -> {
                                            SanityManager.resetAll(ctx.getSource().getLevel());
                                            ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_reset_all"), true);
                                            return 1;
                                        }))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(ctx -> {
                                            Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                            for (ServerPlayer p : targets) SanityManager.resetPlayer(p);
                                            ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.sanity_reset_multi", targets.size()), true);
                                            return targets.size();
                                        })))
                        .then(Commands.literal("fumble")
                                .executes(ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    SanityManager.triggerFumbleNow(p, SanityClientState.FUMBLE_MISSED_MAGWELL);
                                    return 1;
                                })
                                .then(Commands.literal("missed")
                                        .executes(ctx -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            SanityManager.triggerFumbleNow(p, SanityClientState.FUMBLE_MISSED_MAGWELL);
                                            return 1;
                                        }))
                                .then(Commands.literal("drop")
                                        .executes(ctx -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            SanityManager.triggerFumbleNow(p, SanityClientState.FUMBLE_DROPPED_MAG);
                                            return 1;
                                        })))
                        .then(Commands.literal("trip")
                                .executes(ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    PsychologistManager.triggerTestTrip(p, p);
                                    return 1;
                                })
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> {
                                            ServerPlayer src = ctx.getSource().getPlayerOrException();
                                            ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
                                            PsychologistManager.triggerTestTrip(src, target);
                                            return 1;
                                        }))))
                .then(buildDoctorDiseaseCommand("disease"))
                .then(buildDoctorDiseaseCommand("doctor"))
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
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(0.5, 512.0))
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
                            Wave8ResetHelper.resetAll(level);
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
                            Wave8ResetHelper.resetAll(level);
                            ResetData.get(level).clearTrackedOnly();
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("cmd.breachable.clear_done"),
                                    true
                            );
                            return 1;
                        }))
                .then(Commands.literal("stats")
                        .executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            CareerStatsStore.CareerRecord rec = CareerStatsStore.getByUuid(p.getUUID());
                            if (rec == null || rec.roundsPlayed == 0) {
                                ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.stats_empty", p.getGameProfile().getName()), false);
                                return 0;
                            }
                            sendCareerStatsChat(ctx.getSource(), rec);
                            return 1;
                        })
                        .then(Commands.literal("reset")
                                .requires(s -> s.hasPermission(2))
                                .executes(ctx -> {
                                    int cleared = CareerStatsStore.resetAll();
                                    ctx.getSource().sendSuccess(() -> Component.translatable("cmd.breachable.stats_reset", cleared), true);
                                    return cleared;
                                }))
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(CareerStatsStore.getKnownPlayerNames(), b))
                                .executes(ctx -> {
                                    String target = StringArgumentType.getString(ctx, "player");
                                    CareerStatsStore.CareerRecord rec = CareerStatsStore.findByName(target);
                                    if (rec == null) {
                                        ctx.getSource().sendFailure(Component.translatable("cmd.breachable.stats_empty", target));
                                        return 0;
                                    }
                                    sendCareerStatsChat(ctx.getSource(), rec);
                                    return 1;
                                })))
                .then(Commands.literal("top")
                        .executes(ctx -> sendLeaderboardChat(ctx.getSource(), "POINTS"))
                        .then(Commands.argument("sort", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"points", "kills", "kd", "wins"}, b))
                                .executes(ctx -> sendLeaderboardChat(ctx.getSource(), StringArgumentType.getString(ctx, "sort")))))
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
                            int suryas = SuryaGateData.get(level).getAll().size();
                            int snapTraps = SnapTrapData.get(level).getCount();
                            int barriers = KineticBarrierData.get(level).getCount();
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
                                                    + " §7| §fGates: §e" + suryas
                                                    + " §7| §fSnapTraps: §e" + snapTraps
                                                    + " §7| §fBarriers: §e" + barriers
                                    ),
                                    false
                            );
                            return 1;
                        }))
        );
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildDoctorDiseaseCommand(String literal) {
        return Commands.literal(literal)
                .requires(s -> s.hasPermission(2))
                .then(Commands.argument("disease", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                new String[]{"cough", "sensitivity", "migraine", "weakness", "delirium", "fever", "random", "cure"},
                                b
                        ))
                        .executes(ctx -> {
                            ServerPlayer self = ctx.getSource().getPlayerOrException();
                            String arg = StringArgumentType.getString(ctx, "disease");
                            return BadDoctorManager.applyDiseaseFromCommand(ctx.getSource(), List.of(self), arg);
                        })
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> {
                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                    String arg = StringArgumentType.getString(ctx, "disease");
                                    return BadDoctorManager.applyDiseaseFromCommand(ctx.getSource(), targets, arg);
                                })));
    }

    private static void sendCareerStatsChat(CommandSourceStack source, CareerStatsStore.CareerRecord r) {
        double winPct = r.roundsPlayed > 0 ? (r.roundsWon * 100.0 / r.roundsPlayed) : 0.0;
        source.sendSuccess(() -> Component.literal(
                "§b=== " + r.name + " (Lifetime Round Stats) ===\n"
                        + "§ePoints: §f" + r.points
                        + "  §7|  §aK/D/A: §f" + r.kills + "§7/§c" + r.deaths + "§7/§e" + r.assists
                        + " §7(§b" + String.format("%.2f", r.kdRatio()) + " K/D§7)\n"
                        + "§6Rounds: §f" + r.roundsWon + "/" + r.roundsPlayed + " §7(" + String.format("%.0f%%", winPct) + ")"
                        + "  §7|  §dMatches: §f" + r.matchesWon + "/" + r.matchesPlayed
                        + "  §7|  §eMVPs: §f" + r.mvps + "\n"
                        + "§7Plants: §f" + r.plants + "  §7|  Defuses: §f" + r.defuses + "  §7|  Damage: §f" + r.damage
        ), false);
    }

    private static int sendLeaderboardChat(CommandSourceStack source, String rawSort) {
        String sort = CareerStatsStore.normalizeSort(rawSort);
        var list = CareerStatsStore.getSortedLeaderboard(sort, 10);
        if (list.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("cmd.breachable.top_empty"), false);
            return 0;
        }
        StringBuilder sb = new StringBuilder("§b=== BREACHABLE LEADERBOARD (" + sort + ") ===");
        for (int i = 0; i < list.size(); i++) {
            CareerStatsStore.CareerRecord r = list.get(i);
            sb.append("\n§7#").append(i + 1).append(" §f").append(r.name)
                    .append(" §7— §e").append(r.points).append(" PTS")
                    .append(" §7| §a").append(r.kills).append("§7/§c").append(r.deaths).append("§7/§e").append(r.assists)
                    .append(" §7(§b").append(String.format("%.2f", r.kdRatio())).append("§7)")
                    .append(" §7| §6").append(r.roundsWon).append("W");
        }
        String out = sb.toString();
        source.sendSuccess(() -> Component.literal(out), false);
        return list.size();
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
