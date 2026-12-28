package com.example.breachable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Map-agnostic tactical match engine (prep, action, defuser, kits, spawns, side swap, auto-reset). */
public final class MatchManager {
    public enum Phase {
        LOBBY,
        MAP_SELECT,
        BANNING,
        CHOOSING,
        PREP,
        ACTION,
        PLANTED,
        ROUND_END,
        MATCH_END
    }

    public static final String TEAM_ATK = "breach_atk";
    public static final String TEAM_DEF = "breach_def";

    private static final DustParticleOptions SITE_PARTICLE =
            new DustParticleOptions(new Vector3f(1.0f, 0.78f, 0.12f), 0.9f);

    private static Phase phase = Phase.LOBBY;
    @Nullable
    private static ServerLevel matchLevel = null;
    private static String activeArenaName = "";
    private static int roundNumber = 0;
    private static int atkScore = 0;
    private static int defScore = 0;
    private static int phaseTicksRemaining = 0;
    private static int phaseTotalTicks = 1;

    private static final Map<UUID, String> PLAYER_TEAM = new HashMap<>(); // "ATK", "DEF", "SPEC"
    private static final Map<UUID, String> PLAYER_KIT = new HashMap<>();
    private static final Map<UUID, String> ROUND_ACTIVE_KIT = new HashMap<>();
    private static final Set<UUID> REVEALED_TO_ATK = new HashSet<>();
    private static final Set<UUID> REVEALED_TO_DEF = new HashSet<>();
    private static final Map<UUID, Integer> PLAYER_SPAWN_IDX = new HashMap<>();
    private static final Map<UUID, ArenaData.SpawnPoint> ROUND_ANCHOR = new HashMap<>();
    private static final Set<UUID> ALIVE_THIS_ROUND = new HashSet<>();
    private static final Set<UUID> READY_IN_CHOOSING = new HashSet<>();
    private static final Set<String> BANNED_KITS = new LinkedHashSet<>();
    private static final Map<UUID, String> BAN_VOTES = new HashMap<>();
    private static final List<String> MAP_CANDIDATES = new ArrayList<>();
    private static final Map<UUID, String> MAP_VOTES = new HashMap<>();
    private static boolean pendingBanAfterMapSelect = false;
    private static boolean mapSelectedForUpcomingRound = false;
    private static final Map<UUID, UUID> SPECTATE_TARGET = new HashMap<>();
    private static final Map<UUID, String> DEF_SITE_VOTES = new HashMap<>();
    private static final Set<String> LOCKED_SITE_PAIRS = new LinkedHashSet<>();
    private static String activeSitePairName = "";
    private static boolean bombsLocatedThisRound = false;

    // Match Bots (solo testing & multiplayer team fill with random kits)
    public static final int MAX_BOTS_PER_TEAM = 64;
    private static int atkBotCount = 0;
    private static int defBotCount = 0;
    private static final Map<UUID, String> BOT_TEAM = new HashMap<>();
    private static final Map<UUID, String> BOT_NAME = new HashMap<>();
    private static final java.util.Random BOT_RNG = new java.util.Random();

    // Defuser status
    @Nullable
    private static BlockPos plantedDefuserPos = null;
    private static String plantedSiteName = "";
    @Nullable
    private static UUID defusingPlayerUuid = null;
    private static int defuseProgressTicks = 0;
    private static long lastDefuseInteractTick = -100L;

    @Nullable
    private static ServerBossEvent bossBar = null;

    private MatchManager() {}

    public static Phase getPhase() { return phase; }
    public static int getRoundNumber() { return roundNumber; }
    public static boolean isMatchRunning() { return phase != Phase.LOBBY; }
    public static boolean isPlayerAliveInRound(UUID playerId) { return ALIVE_THIS_ROUND.contains(playerId); }
    public static String getActiveRoundKit(UUID id) { return ROUND_ACTIVE_KIT.getOrDefault(id, ""); }

    public static String getActiveSitePairName() {
        return activeSitePairName;
    }

    /** Returns true if targetUuid has been identified on viewer's team roster during the current round. */
    public static boolean isTargetRevealedToPlayer(UUID viewerUuid, UUID targetUuid) {
        String side = getPlayerTeam(viewerUuid);
        if ("ATK".equals(side)) return REVEALED_TO_ATK.contains(targetUuid);
        if ("DEF".equals(side)) return REVEALED_TO_DEF.contains(targetUuid);
        return true;
    }

    public static boolean areBombsLocatedThisRound() {
        return bombsLocatedThisRound;
    }

    /** Normalized global config override: "ARENA" (default), "PAIRS", or "LEGACY". */
    public static String getGlobalSiteSystemOverride() {
        String raw = Wave8Config.SITE_PAIR_GLOBAL_MODE.get();
        if ("PAIRS".equalsIgnoreCase(raw)) return "PAIRS";
        if ("LEGACY".equalsIgnoreCase(raw)) return "LEGACY";
        return "ARENA";
    }

    /** Resolves whether the given arena currently uses Site Pairs (true) or Legacy Sites (false). */
    public static boolean usesSitePairs(@Nullable ArenaData.ArenaConfig arena) {
        if (arena == null) return false;
        String override = getGlobalSiteSystemOverride();
        if ("PAIRS".equals(override)) return true;
        if ("LEGACY".equals(override)) return false;
        return "PAIRS".equalsIgnoreCase(arena.siteSystemMode);
    }

    /**
     * Returns ONLY the active round's chosen PlantSites (Site A & Site B of the single active SitePair
     * when Site Pairs mode is active, or legacy arena.plantSites when Legacy mode is active).
     */
    public static List<ArenaData.PlantSite> getActiveRoundPlantSites(@Nullable ArenaData.ArenaConfig arena) {
        if (arena == null || !"BOMB".equals(arena.gameMode)) return List.of();
        if (usesSitePairs(arena)) {
            if (!activeSitePairName.isEmpty()) {
                ArenaData.SitePair pair = arena.findSitePair(activeSitePairName);
                if (pair != null && pair.isComplete()) {
                    return pair.getSites();
                }
            }
            // Outside an active round, never unlock all site pairs for planting
            if (phase != Phase.PREP && phase != Phase.ACTION && phase != Phase.PLANTED) {
                return List.of();
            }
            // Safety fallback during active round: lock in the first unlocked pair (still only ONE pair!)
            List<ArenaData.SitePair> playable = arena.getPlayableSitePairs();
            for (ArenaData.SitePair p : playable) {
                if (!LOCKED_SITE_PAIRS.contains(p.name)) {
                    activeSitePairName = p.name;
                    return p.getSites();
                }
            }
            if (!playable.isEmpty()) {
                activeSitePairName = playable.get(0).name;
                return playable.get(0).getSites();
            }
            return List.of();
        }
        return arena.plantSites;
    }

    /** Returns the effective Defender SpawnPoints for the current round (chosen SitePair or legacy defSpawns). */
    public static List<ArenaData.SpawnPoint> getEffectiveDefSpawnsForRound(ArenaData.ArenaConfig arena) {
        if (usesSitePairs(arena)) {
            if (!activeSitePairName.isEmpty()) {
                ArenaData.SitePair pair = arena.findSitePair(activeSitePairName);
                if (pair != null && pair.isComplete()) {
                    return pair.getEffectiveDefSpawns(arena.defSpawns);
                }
            }
            List<ArenaData.SitePair> playable = arena.getPlayableSitePairs();
            if (!playable.isEmpty()) {
                return playable.get(0).getEffectiveDefSpawns(arena.defSpawns);
            }
        }
        return arena.defSpawns;
    }
    public static String getSelectedKitForPlayer(UUID id) { return PLAYER_KIT.getOrDefault(id, ""); }
    public static int[] getSpectateAllyIndexInfo(ServerLevel level, ServerPlayer viewer, UUID targetId) {
        String side = getPlayerTeam(viewer.getUUID());
        if (!side.equals("ATK") && !side.equals("DEF")) return new int[]{0, 0};
        List<Entity> allies = findLivingAllies(level, side, viewer.getUUID());
        for (int i = 0; i < allies.size(); i++) {
            if (allies.get(i).getUUID().equals(targetId)) {
                return new int[]{i + 1, allies.size()};
            }
        }
        return new int[]{0, allies.size()};
    }
    @Nullable public static BlockPos getPlantedDefuserPos() { return plantedDefuserPos; }
    public static int getAtkBotCount() { return atkBotCount; }
    public static int getDefBotCount() { return defBotCount; }
    public static boolean isMatchBotId(UUID id) { return BOT_TEAM.containsKey(id); }
    public static boolean isKitBanned(String kitName) { return kitName != null && BANNED_KITS.contains(kitName); }

    public static void setMatchBotCounts(ServerLevel level, int atk, int def) {
        atkBotCount = Mth.clamp(atk, 0, MAX_BOTS_PER_TEAM);
        defBotCount = Mth.clamp(def, 0, MAX_BOTS_PER_TEAM);
        broadcastSync(level);
    }

    public static String defaultPlayerStatus() {
        String cfg = BreachConfig.MATCH_DEFAULT_PLAYER_STATUS.get();
        return "SPEC".equalsIgnoreCase(cfg) ? "SPEC" : "N/A";
    }

    public static String getPlayerTeam(UUID playerId) {
        return PLAYER_TEAM.getOrDefault(playerId, defaultPlayerStatus());
    }

    /** Returns true for ATK, DEF, and SPEC; returns false for N/A players who are excluded from match teleports/resets/HUD. */
    public static boolean isParticipating(UUID playerId) {
        return !"N/A".equals(getPlayerTeam(playerId));
    }

    public static void clearDroppedDefusers(@Nullable ServerLevel level) {
        if (level == null) return;
        Iterable<ServerLevel> levels = (level.getServer() != null)
                ? level.getServer().getAllLevels()
                : List.of(level);
        for (ServerLevel lvl : levels) {
            List<ItemEntity> droppedDefusers = new ArrayList<>();
            for (Entity e : lvl.getAllEntities()) {
                if (e instanceof ItemEntity ie
                        && !ie.getItem().isEmpty()
                        && ie.getItem().getItem() instanceof DefuserItem) {
                    droppedDefusers.add(ie);
                }
            }
            for (ItemEntity ie : droppedDefusers) {
                ie.discard();
            }
        }
    }

    public static void clearRuntimeState(@Nullable ServerLevel level) {
        if (plantedDefuserPos != null && level != null) {
            if (level.getBlockState(plantedDefuserPos).getBlock() instanceof DefuserBlock) {
                level.setBlock(plantedDefuserPos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        clearDroppedDefusers(level);
        plantedDefuserPos = null;
        plantedSiteName = "";
        defusingPlayerUuid = null;
        defuseProgressTicks = 0;
    }

    // =========================================================================
    // GUI SYNC & ACTIONS
    // =========================================================================

    public static void openMenuForPlayer(ServerLevel level, ServerPlayer player) {
        sendSyncToPlayer(level, player, true);
    }

    public static void broadcastSync(ServerLevel level) {
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            sendSyncToPlayer(level, sp, false);
        }
    }

    public static void sendSyncToPlayer(ServerLevel level, ServerPlayer player, boolean openGui) {
        ServerLevel targetLevel = matchLevel != null ? matchLevel : level;
        ArenaData data = ArenaData.get(targetLevel);
        ArenaData.ArenaConfig arena = data.getSelectedArena();

        List<String> arenaNames = new ArrayList<>(data.getArenas().keySet());
        List<String> atkPlayers = new ArrayList<>();
        List<String> defPlayers = new ArrayList<>();
        List<String> specPlayers = new ArrayList<>();
        List<String> naPlayers = new ArrayList<>();

        for (ServerPlayer sp : targetLevel.getServer().getPlayerList().getPlayers()) {
            String team = getPlayerTeam(sp.getUUID());
            String name = sp.getGameProfile().getName();
            if (team.equals("ATK")) atkPlayers.add(name);
            else if (team.equals("DEF")) defPlayers.add(name);
            else if (team.equals("SPEC")) specPlayers.add(name);
            else naPlayers.add(name);
        }
        for (int i = 1; i <= atkBotCount; i++) {
            atkPlayers.add("§7[BOT] ATK-" + i);
        }
        for (int i = 1; i <= defBotCount; i++) {
            defPlayers.add("§7[BOT] DEF-" + i);
        }

        String myTeam = getPlayerTeam(player.getUUID());
        String myKit = PLAYER_KIT.getOrDefault(player.getUUID(), "");
        int mySpawn = PLAYER_SPAWN_IDX.getOrDefault(player.getUUID(), 0);
        boolean uniqueKits = BreachConfig.MATCH_UNIQUE_KITS_PER_TEAM.get();

        List<String> kitNames = new ArrayList<>();
        List<String> kitTeams = new ArrayList<>();
        List<String> kitTakenBy = new ArrayList<>();
        List<String> kitDescriptions = new ArrayList<>();
        for (ArenaData.KitDefinition kit : data.getKits().values()) {
            kitNames.add(kit.name);
            kitTeams.add(kit.team);
            String owner = (uniqueKits && (myTeam.equals("ATK") || myTeam.equals("DEF")))
                    ? getKitOwnerOnTeam(targetLevel, myTeam, kit.name, player.getUUID())
                    : "";
            kitTakenBy.add(owner);
            kitDescriptions.add(kit.description != null ? kit.description : "");
        }

        List<String> atkSpawns = new ArrayList<>();
        List<String> defSpawns = new ArrayList<>();
        List<String> sites = new ArrayList<>();
        if (arena != null) {
            for (ArenaData.SpawnPoint sp : arena.atkSpawns) atkSpawns.add(sp.name());
            for (ArenaData.SpawnPoint sp : arena.defSpawns) defSpawns.add(sp.name());
            for (ArenaData.PlantSite site : arena.plantSites) {
                sites.add(site.name() + " (" + site.center().getX() + "," + site.center().getY() + "," + site.center().getZ() + " r=" + String.format("%.1f", site.radius()) + ")");
            }
        }

        List<String> bannedList = new ArrayList<>(BANNED_KITS);
        String myBanVote = BAN_VOTES.getOrDefault(player.getUUID(), "__NONE__");
        List<String> teamBanVotes = buildTeamBanVoteSummary(targetLevel, myTeam);

        String mapSelectMode = normalizeMapSelectMode();
        List<String> mapCandidates = new ArrayList<>(MAP_CANDIDATES);
        String myMapVote = MAP_VOTES.getOrDefault(player.getUUID(), "");
        List<String> mapVoteCounts = buildMapVoteSummary(targetLevel, myTeam, mapSelectMode);

        List<String> sitePairSummaries = new ArrayList<>();
        if (arena != null) {
            for (ArenaData.SitePair pair : arena.sitePairs) {
                sitePairSummaries.add(pair.name + "|" + (pair.siteA != null ? "1" : "0")
                        + "|" + (pair.siteB != null ? "1" : "0") + "|" + pair.defSpawns.size());
            }
        }
        List<String> lockedPairsList = new ArrayList<>(LOCKED_SITE_PAIRS);
        String mySiteVote = DEF_SITE_VOTES.getOrDefault(player.getUUID(), "");
        List<String> siteVoteCounts = buildDefSiteVoteSummary(targetLevel, arena);
        List<String> defaultCamNames = new ArrayList<>();
        if (arena != null) {
            for (ArenaData.DefaultCam cam : arena.defaultCams) {
                defaultCamNames.add(cam.name() + " (" + cam.attachBlock().getX() + "," + cam.attachBlock().getY() + "," + cam.attachBlock().getZ() + ")");
            }
        }

        MatchSyncPayload payload = new MatchSyncPayload(
                openGui,
                player.hasPermissions(2),
                phase.name(),
                roundNumber,
                atkScore,
                defScore,
                Math.max(0, phaseTicksRemaining / 20),
                arena != null ? arena.name : "",
                arena != null ? arena.gameMode : "BOMB",
                arena != null && arena.lobbySpawn != null,
                arenaNames,
                atkPlayers,
                defPlayers,
                specPlayers,
                naPlayers,
                myTeam,
                myKit,
                mySpawn,
                uniqueKits,
                kitNames,
                kitTeams,
                kitTakenBy,
                kitDescriptions,
                atkSpawns,
                defSpawns,
                sites,
                atkBotCount,
                defBotCount,
                bannedList,
                myBanVote,
                teamBanVotes,
                mapSelectMode,
                mapCandidates,
                myMapVote,
                mapVoteCounts,
                sitePairSummaries,
                lockedPairsList,
                mySiteVote,
                siteVoteCounts,
                activeSitePairName,
                defaultCamNames,
                arena != null ? ArenaData.ArenaConfig.normalizeSiteSystemMode(arena.siteSystemMode) : "PAIRS",
                usesSitePairs(arena),
                getGlobalSiteSystemOverride()
        );
        PacketDistributor.sendToPlayer(player, payload);
        if (openGui) {
            sendArenaMapToPlayer(targetLevel, player, "AUTO", null, myTeam);
            PacketDistributor.sendToPlayer(player, CareerStatsStore.buildPayload(player.getUUID(), player.getGameProfile().getName(), "POINTS"));
        }
    }

    public static void handleClientAction(ServerPlayer player, MatchActionPayload payload) {
        ServerLevel level = player.serverLevel();
        ArenaData data = ArenaData.get(level);
        String act = payload.action();
        String a1 = payload.arg1().trim();
        String a2 = payload.arg2().trim();

        switch (act) {
            case "REFRESH" -> {
                sendSyncToPlayer(level, player, false);
                return;
            }
            case "OPEN_MENU" -> {
                sendSyncToPlayer(level, player, true);
                return;
            }
            case "REQUEST_MAP" -> {
                String myTeam = getPlayerTeam(player.getUUID());
                String mode = "AUTO";
                String viewTeam = myTeam;
                if (!a1.isEmpty()) {
                    String[] parts = a1.split("\\|");
                    mode = parts[0];
                    if (parts.length > 1 && player.hasPermissions(2)
                            && (parts[1].equals("ATK") || parts[1].equals("DEF"))) {
                        viewTeam = parts[1];
                    }
                }
                Integer sliceY = null;
                if (!a2.isEmpty() && !a2.equalsIgnoreCase("AUTO")) {
                    try { sliceY = Integer.parseInt(a2); } catch (NumberFormatException ignored) {}
                }
                ServerLevel targetLevel = matchLevel != null ? matchLevel : level;
                sendArenaMapToPlayer(targetLevel, player, mode, sliceY, viewTeam);
                return;
            }
            case "JOIN_TEAM" -> {
                if (phase != Phase.LOBBY && !player.hasPermissions(2)) {
                    player.displayClientMessage(Component.translatable("msg.breachable.team_change_admin_only"), true);
                    return;
                }
                String side = switch (a1) {
                    case "ATK" -> "ATK";
                    case "DEF" -> "DEF";
                    case "SPEC" -> "SPEC";
                    default -> "N/A";
                };
                assignPlayerTeam(level, player, side);
                boolean isCombatTeam = side.equals("ATK") || side.equals("DEF");
                // Clear selected kit if it is invalid or already claimed on the new team
                String curKit = PLAYER_KIT.get(player.getUUID());
                if (curKit != null) {
                    ArenaData.KitDefinition kd = data.getKits().get(curKit);
                    boolean invalid = kd == null || (isCombatTeam && !kd.allowedFor(side));
                    boolean conflict = BreachConfig.MATCH_UNIQUE_KITS_PER_TEAM.get()
                            && isCombatTeam
                            && !getKitOwnerOnTeam(level, side, curKit, player.getUUID()).isEmpty();
                    if (invalid || conflict || !isCombatTeam) {
                        PLAYER_KIT.remove(player.getUUID());
                    }
                }
                if (side.equals("N/A") || side.equals("SPEC")) {
                    TacticalInventoryManager.deactivateForPlayer(player);
                }
                if (side.equals("N/A")) {
                    ALIVE_THIS_ROUND.remove(player.getUUID());
                    READY_IN_CHOOSING.remove(player.getUUID());
        SPECTATE_TARGET.remove(player.getUUID());
                    SquadManager.clearForLeader(level, player.getUUID());
                    if (bossBar != null) bossBar.removePlayer(player);
                    PacketDistributor.sendToPlayer(player, MatchRosterPayload.hide());
                    PacketDistributor.sendToPlayer(player, MatchSummaryPayload.hide());
                } else if (phase != Phase.LOBBY) {
                    if (bossBar != null) bossBar.addPlayer(player);
                    sendRosterToPlayer(matchLevel != null ? matchLevel : level, player);
                }
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 1.2f);
                broadcastSync(level);
                if (phase != Phase.LOBBY) {
                    broadcastRoster(matchLevel != null ? matchLevel : level);
                }
                return;
            }
            case "SANITY_EXTEND_RELOAD" -> {
                try {
                    long extraMs = Long.parseLong(a1);
                    SanityManager.handleClientReloadExtendRequest(player, extraMs);
                } catch (NumberFormatException ignored) {}
                return;
            }
            case "SPECTATE_CYCLE" -> {
                if (!Wave8Config.SPECTATE_LOCK_ENABLED.get()) return;
                if (phase != Phase.PREP && phase != Phase.ACTION && phase != Phase.PLANTED) return;
                String myTeam = getPlayerTeam(player.getUUID());
                if (!myTeam.equals("ATK") && !myTeam.equals("DEF")) return;
                if (ALIVE_THIS_ROUND.contains(player.getUUID()) || !player.isSpectator()) return;
                int delta = "PREV".equalsIgnoreCase(a1) ? -1 : 1;
                lockDeadPlayerToTeammate(matchLevel != null ? matchLevel : level, player, delta, true);
                return;
            }
            case "REQUEST_STATS" -> {
                String sort = a1.isEmpty() ? "POINTS" : a1;
                PacketDistributor.sendToPlayer(player, CareerStatsStore.buildPayload(player.getUUID(), player.getGameProfile().getName(), sort));
                return;
            }
            case "VOTE_MAP" -> {
                if (phase != Phase.MAP_SELECT) return;
                String myTeam = getPlayerTeam(player.getUUID());
                if (!myTeam.equals("ATK") && !myTeam.equals("DEF")) return;
                if (!MAP_CANDIDATES.contains(a1)) return;
                MAP_VOTES.put(player.getUUID(), a1);
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.2f);
                broadcastSync(level);
                return;
            }
            case "OPEN_WEAPON_MOD" -> {
                String targetKit = a1.isEmpty() ? PLAYER_KIT.getOrDefault(player.getUUID(), "") : a1;
                WeaponModManager.openForPlayer(level, player, targetKit, true);
                return;
            }
            case "VOTE_BAN" -> {
                if (phase != Phase.BANNING) return;
                String myTeam = getPlayerTeam(player.getUUID());
                if (!myTeam.equals("ATK") && !myTeam.equals("DEF")) return;
                if (!a1.isEmpty()) {
                    if (!data.getKits().containsKey(a1) || BANNED_KITS.contains(a1)) return;
                    BAN_VOTES.put(player.getUUID(), a1);
                } else {
                    BAN_VOTES.put(player.getUUID(), ""); // Explicit NO BAN vote
                }
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.15f);
                broadcastSync(level);
                return;
            }
            case "RANDOM_KIT" -> {
                if (phase == Phase.BANNING) return;
                String myTeam = getPlayerTeam(player.getUUID());
                boolean isCombatTeam = myTeam.equals("ATK") || myTeam.equals("DEF");
                boolean uniqueKits = BreachConfig.MATCH_UNIQUE_KITS_PER_TEAM.get();
                String currentKit = PLAYER_KIT.getOrDefault(player.getUUID(), "");

                List<ArenaData.KitDefinition> candidates = new ArrayList<>();
                for (ArenaData.KitDefinition kit : data.getKits().values()) {
                    if (BANNED_KITS.contains(kit.name)) continue;
                    if (isCombatTeam && !kit.allowedFor(myTeam)) continue;
                    if (uniqueKits && isCombatTeam && !getKitOwnerOnTeam(level, myTeam, kit.name, player.getUUID()).isEmpty()) {
                        continue;
                    }
                    candidates.add(kit);
                }

                if (candidates.isEmpty()) {
                    player.displayClientMessage(Component.translatable("msg.breachable.random_kit_none"), true);
                    player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
                    return;
                }

                // Prefer rolling a different kit if more than 1 valid option is available
                List<ArenaData.KitDefinition> pool = candidates;
                if (candidates.size() > 1 && !currentKit.isEmpty()) {
                    List<ArenaData.KitDefinition> others = new ArrayList<>();
                    for (ArenaData.KitDefinition k : candidates) {
                        if (!k.name.equals(currentKit)) others.add(k);
                    }
                    if (!others.isEmpty()) pool = others;
                }

                ArenaData.KitDefinition picked = pool.get(BOT_RNG.nextInt(pool.size()));
                PLAYER_KIT.put(player.getUUID(), picked.name);
                player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.75f, 1.38f);
                player.displayClientMessage(Component.translatable("msg.breachable.random_kit_picked", picked.name), true);
                broadcastSync(level);
                if (phase == Phase.CHOOSING || phase == Phase.BANNING || phase == Phase.MAP_SELECT) {
                    broadcastRoster(level);
                }
                return;
            }
            case "SELECT_KIT" -> {
                if (a1.isEmpty()) {
                    PLAYER_KIT.remove(player.getUUID());
                } else {
                    ArenaData.KitDefinition kit = data.getKits().get(a1);
                    if (kit == null) return;
                    if (BANNED_KITS.contains(kit.name)) {
                        player.displayClientMessage(Component.translatable("msg.breachable.kit_banned", kit.name), true);
                        player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.55f);
                        sendSyncToPlayer(level, player, false);
                        return;
                    }
                    String myTeam = getPlayerTeam(player.getUUID());
                    if ((myTeam.equals("ATK") || myTeam.equals("DEF")) && !kit.allowedFor(myTeam)) {
                        player.displayClientMessage(Component.translatable("msg.breachable.kit_wrong_team", kit.team), true);
                        return;
                    }
                    if (BreachConfig.MATCH_UNIQUE_KITS_PER_TEAM.get() && (myTeam.equals("ATK") || myTeam.equals("DEF"))) {
                        String takenBy = getKitOwnerOnTeam(level, myTeam, kit.name, player.getUUID());
                        if (!takenBy.isEmpty()) {
                            player.displayClientMessage(Component.translatable("msg.breachable.kit_taken", kit.name, takenBy), true);
                            player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.65f, 0.55f);
                            sendSyncToPlayer(level, player, false);
                            return;
                        }
                    }
                    PLAYER_KIT.put(player.getUUID(), kit.name);
                }
                player.playNotifySound(SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS, 0.7f, 1.25f);
                // Broadcast so teammates immediately see the updated character lock state & top roster
                broadcastSync(level);
                if (phase == Phase.CHOOSING || phase == Phase.BANNING || phase == Phase.MAP_SELECT) {
                    broadcastRoster(level);
                }
                return;
            }
            case "PLAYER_READY" -> {
                if (phase != Phase.CHOOSING && phase != Phase.BANNING && phase != Phase.MAP_SELECT) return;
                String myTeam = getPlayerTeam(player.getUUID());
                if (!myTeam.equals("ATK") && !myTeam.equals("DEF")) return;
                boolean added = READY_IN_CHOOSING.add(player.getUUID());
                if (added) {
                    player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.35f);
                } else {
                    READY_IN_CHOOSING.remove(player.getUUID());
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 0.9f);
                }
                checkAllReadyInChoosing(level);
                return;
            }
            case "VOTE_SITE_PAIR" -> {
                if ("DEF".equals(PLAYER_TEAM.get(player.getUUID())) || player.hasPermissions(2)) {
                    ArenaData.ArenaConfig arena = data.getSelectedArena();
                    if (arena != null && usesSitePairs(arena)) {
                        ArenaData.SitePair pair = arena.findSitePair(a1);
                        if (pair != null && pair.isComplete()) {
                            if (LOCKED_SITE_PAIRS.contains(pair.name)) {
                                player.displayClientMessage(Component.translatable("msg.breachable.site_pair_locked", pair.name), true);
                                player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.65f, 0.6f);
                            } else {
                                DEF_SITE_VOTES.put(player.getUUID(), pair.name);
                                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.4f);
                                broadcastSync(level);
                            }
                        }
                    }
                }
                return;
            }
            case "SELECT_SPAWN" -> {
                try {
                    int idx = Math.max(0, Integer.parseInt(a1));
                    PLAYER_SPAWN_IDX.put(player.getUUID(), idx);
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 1.35f);
                    // Reposition attacker immediately if they switch spawn during prep phase
                    if (phase == Phase.PREP && "ATK".equals(PLAYER_TEAM.get(player.getUUID()))) {
                        ArenaData.ArenaConfig arena = data.getSelectedArena();
                        if (arena != null && !arena.atkSpawns.isEmpty()) {
                            ArenaData.SpawnPoint sp = arena.atkSpawns.get(idx % arena.atkSpawns.size());
                            ROUND_ANCHOR.put(player.getUUID(), sp);
                            teleportToSpawn(level, player, sp);
                        }
                    }
                } catch (NumberFormatException ignored) {}
                sendSyncToPlayer(level, player, false);
                return;
            }
            default -> {}
        }

        // Remaining actions require OP level 2
        if (!player.hasPermissions(2)) {
            player.displayClientMessage(Component.translatable("msg.breachable.admin_only"), true);
            return;
        }

        switch (act) {
            case "CREATE_ARENA" -> {
                String name = ArenaData.sanitizeId(a1.isEmpty() ? ("arena_" + (data.getArenas().size() + 1)) : a1);
                data.getOrCreateArena(name);
                data.selectArena(name);
                player.displayClientMessage(Component.translatable("msg.breachable.arena_created", name), false);
            }
            case "SELECT_ARENA" -> {
                if (data.getArenas().containsKey(a1)) {
                    data.selectArena(a1);
                }
            }
            case "DELETE_ARENA" -> {
                if (phase != Phase.LOBBY) {
                    player.displayClientMessage(Component.translatable("msg.breachable.stop_match_first"), true);
                    return;
                }
                if (data.deleteArena(a1)) {
                    player.displayClientMessage(Component.translatable("msg.breachable.arena_deleted", a1), false);
                }
            }
            case "TOGGLE_MODE" -> {
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena != null) {
                    arena.gameMode = arena.gameMode.equals("BOMB") ? "ELIMINATION" : "BOMB";
                    data.markDirty();
                }
            }
            case "TOGGLE_SITE_MODE" -> {
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena != null) {
                    String nextMode = "LEGACY".equalsIgnoreCase(arena.siteSystemMode) ? "PAIRS" : "LEGACY";
                    arena.siteSystemMode = nextMode;
                    data.markDirty();
                    if (phase == Phase.LOBBY) {
                        DEF_SITE_VOTES.clear();
                        LOCKED_SITE_PAIRS.clear();
                        activeSitePairName = "";
                    }
                    String globalOv = getGlobalSiteSystemOverride();
                    if (!"ARENA".equals(globalOv)) {
                        player.displayClientMessage(Component.translatable("msg.breachable.site_mode_set_overridden", nextMode, globalOv), false);
                    } else {
                        player.displayClientMessage(Component.translatable("msg.breachable.site_mode_set", arena.name, nextMode), true);
                    }
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.7f, 1.35f);
                }
            }
            case "SET_LOBBY" -> {
                ArenaData.ArenaConfig arena = getOrEnsureArena(data);
                arena.lobbySpawn = captureSpawn("Lobby", player);
                data.markDirty();
                player.displayClientMessage(Component.translatable("msg.breachable.lobby_set", arena.name), true);
            }
            case "ADD_ATK_SPAWN" -> {
                ArenaData.ArenaConfig arena = getOrEnsureArena(data);
                String label = a1.isEmpty() ? ("ATK-" + (arena.atkSpawns.size() + 1)) : ArenaData.sanitizeId(a1);
                arena.atkSpawns.add(captureSpawn(label, player));
                data.markDirty();
                player.displayClientMessage(Component.translatable("msg.breachable.atk_spawn_added", label), true);
            }
            case "CLEAR_ATK_SPAWNS" -> {
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena != null) {
                    arena.atkSpawns.clear();
                    data.markDirty();
                }
            }
            case "ADD_DEF_SPAWN" -> {
                ArenaData.ArenaConfig arena = getOrEnsureArena(data);
                String label = a1.isEmpty() ? ("DEF-" + (arena.defSpawns.size() + 1)) : ArenaData.sanitizeId(a1);
                arena.defSpawns.add(captureSpawn(label, player));
                data.markDirty();
                player.displayClientMessage(Component.translatable("msg.breachable.def_spawn_added", label), true);
            }
            case "CLEAR_DEF_SPAWNS" -> {
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena != null) {
                    arena.defSpawns.clear();
                    data.markDirty();
                }
            }
            case "ADD_SITE" -> {
                ArenaData.ArenaConfig arena = getOrEnsureArena(data);
                String defaultName = arena.plantSites.isEmpty() ? "A" : (arena.plantSites.size() == 1 ? "B" : ("Site-" + (arena.plantSites.size() + 1)));
                String siteName = a1.isEmpty() ? defaultName : ArenaData.sanitizeId(a1);
                double radius = BreachConfig.MATCH_DEFAULT_SITE_RADIUS.get();
                if (!a2.isEmpty()) {
                    try { radius = Mth.clamp(Double.parseDouble(a2), 0.5, 512.0); } catch (NumberFormatException ignored) {}
                }
                arena.plantSites.removeIf(s -> s.name().equalsIgnoreCase(siteName));
                arena.plantSites.add(new ArenaData.PlantSite(siteName, player.blockPosition(), radius));
                if (arena.sitePairs.isEmpty()) {
                    arena.siteSystemMode = "LEGACY";
                }
                data.markDirty();
                player.displayClientMessage(Component.translatable("msg.breachable.site_set", siteName, String.format("%.1f", radius)), true);
            }
            case "DELETE_SITE" -> {
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena == null) return;
                String removedName = null;
                try {
                    int idx = Integer.parseInt(a1);
                    removedName = data.deleteSite(arena, idx);
                } catch (NumberFormatException ignored) {}
                if (removedName == null && !a1.isEmpty()) {
                    removedName = data.deleteSiteByName(arena, a1);
                }
                if (removedName != null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.site_deleted", removedName), true);
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 0.85f);
                }
            }
            case "CLEAR_SITES" -> {
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena != null) {
                    int cleared = arena.plantSites.size();
                    if (cleared > 0) {
                        arena.plantSites.clear();
                        data.markDirty();
                        player.displayClientMessage(Component.translatable("msg.breachable.sites_cleared", cleared), true);
                        player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 0.75f);
                    }
                }
            }
            case "CREATE_SITE_PAIR" -> {
                ArenaData.SitePair pair = createOrGetSitePair(level, a1);
                if (pair != null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.site_pair_created", pair.name), true);
                    player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.45f);
                }
            }
            case "SET_PAIR_SITE_A" -> {
                ArenaData.SitePair pair = setSitePairBomb(level, player, a1, true, null);
                if (pair != null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.site_pair_point_set", pair.name, "A"), true);
                    player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.65f, 1.5f);
                }
            }
            case "SET_PAIR_SITE_B" -> {
                ArenaData.SitePair pair = setSitePairBomb(level, player, a1, false, null);
                if (pair != null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.site_pair_point_set", pair.name, "B"), true);
                    player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.65f, 1.5f);
                }
            }
            case "ADD_PAIR_SPAWN" -> {
                ArenaData.SitePair pair = addSitePairDefSpawn(level, player, a1);
                if (pair != null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.site_pair_spawn_added", pair.name, pair.defSpawns.size()), true);
                    player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6f, 1.35f);
                }
            }
            case "CLEAR_PAIR_SPAWNS" -> {
                int cleared = clearSitePairDefSpawns(level, a1);
                player.displayClientMessage(Component.translatable("msg.breachable.site_pair_spawns_cleared", a1, cleared), true);
            }
            case "ADD_DEFAULT_CAM" -> {
                ArenaData.DefaultCam cam = addDefaultCamFromLook(level, player, a1);
                if (cam != null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.default_cam_added", cam.name()), true);
                    player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.65f, 1.55f);
                } else {
                    player.displayClientMessage(Component.translatable("msg.breachable.create_arena_first"), true);
                }
            }
            case "DELETE_DEFAULT_CAM" -> {
                String removed = deleteDefaultCamByNameOrNumber(level, a1);
                if (removed != null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.default_cam_deleted", removed), true);
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 0.8f);
                }
            }
            case "CLEAR_DEFAULT_CAMS" -> {
                int n = clearDefaultCams(level);
                player.displayClientMessage(Component.translatable("msg.breachable.default_cams_cleared", n), true);
            }
            case "DELETE_SITE_PAIR" -> {
                if (deleteSitePair(level, a1)) {
                    player.displayClientMessage(Component.translatable("msg.breachable.site_pair_deleted", a1), true);
                    player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 0.8f);
                }
            }
            case "SAVE_KIT" -> {
                String kitName = ArenaData.sanitizeId(a1.isEmpty() ? ("kit_" + (data.getKits().size() + 1)) : a1);
                String kitTeam = ArenaData.KitDefinition.normalizeTeam(a2);
                ArenaData.KitDefinition existing = data.getKits().get(kitName);
                ArenaData.KitDefinition kit = ArenaData.KitDefinition.captureFromPlayer(kitName, kitTeam, player);
                if (existing != null) kit.description = existing.description;
                data.saveKit(kit);
                player.displayClientMessage(Component.translatable("msg.breachable.kit_saved", kitName, kitTeam), false);
            }
            case "OPEN_KIT_EDITOR" -> {
                openKitEditor(level, player, a1);
                return;
            }
            case "DELETE_KIT" -> {
                if (data.deleteKit(a1)) {
                    PLAYER_KIT.values().removeIf(k -> k.equals(a1));
                    player.displayClientMessage(Component.translatable("msg.breachable.kit_deleted", a1), false);
                }
            }
            case "RENAME_KIT" -> {
                if (a2.isEmpty()) {
                    player.displayClientMessage(Component.translatable("msg.breachable.enter_kit_name_first"), true);
                    return;
                }
                String renamed = data.renameKit(a1, a2);
                if (renamed == null) {
                    player.displayClientMessage(Component.translatable("msg.breachable.kit_rename_failed"), true);
                    return;
                }
                for (Map.Entry<UUID, String> e : PLAYER_KIT.entrySet()) {
                    if (e.getValue().equals(a1)) e.setValue(renamed);
                }
                player.displayClientMessage(Component.translatable("msg.breachable.kit_renamed", a1, renamed), false);
            }
            case "RENAME_SPAWN" -> {
                if (a2.isEmpty()) {
                    player.displayClientMessage(Component.translatable("msg.breachable.enter_spawn_name_first"), true);
                    return;
                }
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena == null) return;
                String[] parts = a1.split(":");
                if (parts.length == 2) {
                    boolean isAtk = parts[0].equalsIgnoreCase("ATK");
                    try {
                        int idx = Integer.parseInt(parts[1]);
                        String newName = data.renameSpawn(arena, isAtk, idx, a2);
                        if (newName != null) {
                            player.displayClientMessage(Component.translatable("msg.breachable.spawn_renamed", newName), true);
                        }
                    } catch (NumberFormatException ignored) {}
                }
            }
            case "DELETE_SPAWN" -> {
                ArenaData.ArenaConfig arena = data.getSelectedArena();
                if (arena == null) return;
                String[] parts = a1.split(":");
                if (parts.length == 2) {
                    boolean isAtk = parts[0].equalsIgnoreCase("ATK");
                    try {
                        int idx = Integer.parseInt(parts[1]);
                        if (data.deleteSpawn(arena, isAtk, idx)) {
                            player.displayClientMessage(Component.translatable("msg.breachable.spawn_deleted"), true);
                        }
                    } catch (NumberFormatException ignored) {}
                }
            }
            case "PREVIEW_KIT" -> {
                ArenaData.KitDefinition kit = data.getKits().get(a1);
                if (kit != null) {
                    kit.applyToPlayer(player);
                    giveMatchTabletIfMissing(player);
                    syncPlayerInventory(player);
                    player.displayClientMessage(Component.translatable("msg.breachable.kit_loaded", kit.name), true);
                }
            }
            case "SET_ATK_BOTS" -> {
                if (a1.equals("+")) atkBotCount = Math.min(MAX_BOTS_PER_TEAM, atkBotCount + 1);
                else if (a1.equals("-")) atkBotCount = Math.max(0, atkBotCount - 1);
                else {
                    try { atkBotCount = Mth.clamp(Integer.parseInt(a1), 0, MAX_BOTS_PER_TEAM); } catch (NumberFormatException ignored) {}
                }
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 1.2f);
            }
            case "SET_DEF_BOTS" -> {
                if (a1.equals("+")) defBotCount = Math.min(MAX_BOTS_PER_TEAM, defBotCount + 1);
                else if (a1.equals("-")) defBotCount = Math.max(0, defBotCount - 1);
                else {
                    try { defBotCount = Mth.clamp(Integer.parseInt(a1), 0, MAX_BOTS_PER_TEAM); } catch (NumberFormatException ignored) {}
                }
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 1.2f);
            }
            case "START_MATCH" -> startMatch(level, player);
            case "STOP_MATCH" -> stopMatch(level, Component.translatable("msg.breachable.match_stopped_admin"));
            case "SKIP_PHASE" -> skipCurrentPhase(level);
            case "RESET_MAP" -> {
                int count = ResetData.get(level).restoreAll(level);
                Wave8ResetHelper.resetAll(level);
        SanityManager.resetAll(level);
                player.displayClientMessage(Component.translatable("msg.breachable.map_reset", count), false);
            }
            default -> {}
        }

        broadcastSync(level);
        if (act.contains("SPAWN") || act.contains("SITE") || act.equals("SELECT_ARENA") || act.equals("CREATE_ARENA")) {
            ServerLevel targetLevel = matchLevel != null ? matchLevel : level;
            sendArenaMapToPlayer(targetLevel, player, "AUTO", null, getPlayerTeam(player.getUUID()));
        }
    }

    // =========================================================================
    // MATCH LIFECYCLE
    // =========================================================================

    public static boolean startMatch(ServerLevel level, @Nullable ServerPlayer initiator) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) {
            if (initiator != null) initiator.displayClientMessage(Component.translatable("msg.breachable.create_arena_first"), false);
            return false;
        }
        boolean usePairs = usesSitePairs(arena);
        boolean hasDefPositions = usePairs ? (arena.hasPlayableSitePairs() || !arena.defSpawns.isEmpty()) : !arena.defSpawns.isEmpty();
        if (arena.atkSpawns.isEmpty() || !hasDefPositions) {
            if (initiator != null) initiator.displayClientMessage(Component.translatable("msg.breachable.need_spawns"), false);
            return false;
        }
        if (arena.gameMode.equals("BOMB")) {
            if (usePairs && !arena.hasPlayableSitePairs()) {
                if (initiator != null) initiator.displayClientMessage(Component.translatable("msg.breachable.need_site_pair"), false);
                return false;
            }
            if (!usePairs && arena.plantSites.isEmpty()) {
                if (initiator != null) initiator.displayClientMessage(Component.translatable("msg.breachable.need_plant_site"), false);
                return false;
            }
        }

        matchLevel = level;
        activeArenaName = arena.name;
        roundNumber = 0;
        atkScore = 0;
        defScore = 0;
        MatchStatsTracker.beginMatch();

        ensureScoreboardTeams(level.getServer());

        // Auto-split only participating players (never kidnap N/A players into a match)
        List<ServerPlayer> allPlayers = level.getServer().getPlayerList().getPlayers();
        boolean anyAssigned = false;
        List<ServerPlayer> specCandidates = new ArrayList<>();
        for (ServerPlayer sp : allPlayers) {
            String t = getPlayerTeam(sp.getUUID());
            if (t.equals("ATK") || t.equals("DEF")) {
                anyAssigned = true;
            } else if (t.equals("SPEC")) {
                specCandidates.add(sp);
            }
        }
        boolean anyBots = (atkBotCount > 0 || defBotCount > 0);
        if (!anyAssigned) {
            if (specCandidates.isEmpty() && !anyBots) {
                if (initiator != null) {
                    initiator.displayClientMessage(Component.translatable("msg.breachable.no_match_players"), false);
                }
                return false;
            }
            if (!specCandidates.isEmpty() && !anyBots) {
                for (int i = 0; i < specCandidates.size(); i++) {
                    assignPlayerTeam(level, specCandidates.get(i), (i % 2 == 0) ? "ATK" : "DEF");
                }
            }
        } else {
            for (ServerPlayer sp : allPlayers) {
                String t = getPlayerTeam(sp.getUUID());
                if (t.equals("ATK") || t.equals("DEF") || t.equals("SPEC")) {
                    assignPlayerTeam(level, sp, t);
                }
            }
        }

        BANNED_KITS.clear();
        DEF_SITE_VOTES.values().removeIf(pn -> arena.findSitePair(pn) == null);
        LOCKED_SITE_PAIRS.clear();
        activeSitePairName = "";
        bombsLocatedThisRound = false;
        BAN_VOTES.clear();
        MAP_CANDIDATES.clear();
        MAP_VOTES.clear();
        pendingBanAfterMapSelect = false;
        mapSelectedForUpcomingRound = false;
        KillfeedPayload.broadcastClear(level);
        ensureBossBar(level);
        MAP_CANDIDATES.clear();
        MAP_VOTES.clear();
        mapSelectedForUpcomingRound = false;
        List<ArenaData.ArenaConfig> playableArenas = findPlayableArenas(data);
        if (Wave8Config.MAP_SELECT_ENABLED.get()
                && Wave8Config.MAP_SELECT_SECONDS.get() > 0
                && playableArenas.size() >= Math.max(2, Wave8Config.MAP_SELECT_MIN_ARENAS.get())) {
            beginMapSelectPhase(level, data, playableArenas, true);
        } else if (Wave8Config.BAN_PHASE_ENABLED.get()
                && Wave8Config.BAN_PHASE_SECONDS.get() > 0
                && data.getKits().size() >= 2) {
            beginBanPhase(level, arena);
        } else {
            startNextRound(level);
        }
        return true;
    }

    public static void stopMatch(ServerLevel level, Component reason) {
        ServerLevel lvl = matchLevel != null ? matchLevel : level;
        clearRuntimeState(lvl);
        phase = Phase.LOBBY;
        roundNumber = 0;
        atkScore = 0;
        defScore = 0;
        phaseTicksRemaining = 0;
        ALIVE_THIS_ROUND.clear();
        ROUND_ANCHOR.clear();
        READY_IN_CHOOSING.clear();
        BANNED_KITS.clear();
        BAN_VOTES.clear();
        bombsLocatedThisRound = false;
        broadcastBombSiteMarkers(lvl);
        TacticalInventoryManager.deactivateAll(lvl.getServer());
        releaseAllSpectateLocks(lvl);
        KingManager.clearRoundState(lvl);
        ROUND_ACTIVE_KIT.clear();
        REVEALED_TO_ATK.clear();
        REVEALED_TO_DEF.clear();
        clearMatchBots(lvl);
        MatchStatsTracker.clearAll(lvl);
        KillfeedPayload.broadcastClear(lvl);
        SanityManager.resetAll(lvl);
        broadcastRoster(lvl);

        if (bossBar != null) {
            bossBar.removeAllPlayers();
            bossBar.setVisible(false);
        }

        setTeamNameTagVisibility(lvl.getServer(), Team.Visibility.ALWAYS);

        if (BreachConfig.MATCH_AUTO_RESET_MAP.get()) {
            ResetData.get(lvl).restoreAll(lvl);
        } else {
            DroneManager.clearAllDrones(lvl);
            TwinShellManager.clearAll(lvl);
            SilentStepManager.clearAll(lvl);
            FootprintManager.clearAll(lvl);
            SquadManager.clearAll(lvl);
        }
        Wave8ResetHelper.resetAll(lvl);

        ArenaData.ArenaConfig arena = ArenaData.get(lvl).getSelectedArena();
        for (ServerPlayer sp : new ArrayList<>(lvl.getServer().getPlayerList().getPlayers())) {
            if (!isParticipating(sp.getUUID())) continue;
            resetPlayerForRound(lvl, sp);
            enforceSurvivalMode(sp);
            giveMatchTabletIfMissing(sp);
            syncPlayerInventory(sp);
            if (arena != null && arena.lobbySpawn != null) {
                teleportToSpawn(lvl, sp, arena.lobbySpawn);
            }
        }

        broadcastChat(lvl, Component.translatable("msg.breachable.prefix").append(reason));
        matchLevel = null;
        broadcastSync(lvl);
    }

    public static void skipCurrentPhase(ServerLevel level) {
        if (phase == Phase.LOBBY) return;
        phaseTicksRemaining = 1;
    }

    private static String normalizeMapSelectMode() {
        String raw = Wave8Config.MAP_SELECT_MODE.get();
        return "VOTE".equalsIgnoreCase(raw) ? "VOTE" : "BAN";
    }

    private static List<ArenaData.ArenaConfig> findPlayableArenas(ArenaData data) {
        List<ArenaData.ArenaConfig> playable = new ArrayList<>();
        for (ArenaData.ArenaConfig a : data.getArenas().values()) {
            boolean up = usesSitePairs(a);
            if (a.atkSpawns.isEmpty() || (up ? (!a.hasPlayableSitePairs() && a.defSpawns.isEmpty()) : a.defSpawns.isEmpty())) continue;
            if (a.gameMode.equals("BOMB") && (up ? !a.hasPlayableSitePairs() : a.plantSites.isEmpty())) continue;
            playable.add(a);
        }
        return playable;
    }

    private static List<String> buildMapVoteSummary(ServerLevel level, String viewerTeam, String mode) {
        if (phase != Phase.MAP_SELECT) return List.of();
        Map<String, Integer> counts = new HashMap<>();
        boolean filterTeam = "BAN".equals(mode) && (viewerTeam.equals("ATK") || viewerTeam.equals("DEF"));
        for (Map.Entry<UUID, String> e : MAP_VOTES.entrySet()) {
            if (filterTeam && !viewerTeam.equals(getPlayerTeam(e.getKey()))) continue;
            String mapName = e.getValue();
            if (mapName != null && !mapName.isEmpty()) {
                counts.merge(mapName, 1, Integer::sum);
            }
        }
        List<String> out = new ArrayList<>(counts.size());
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            out.add(e.getKey() + ":" + e.getValue());
        }
        return out;
    }

    private static void beginMapSelectPhase(
            ServerLevel level,
            ArenaData data,
            List<ArenaData.ArenaConfig> playable,
            boolean runBanAfter
    ) {
        clearRuntimeState(level);
        if (BreachConfig.MATCH_AUTO_RESET_MAP.get()) {
            ResetData.get(level).restoreAll(level);
        }
        Wave8ResetHelper.resetAll(level);

        phase = Phase.MAP_SELECT;
        pendingBanAfterMapSelect = runBanAfter;
        int secs = Math.max(3, Wave8Config.MAP_SELECT_SECONDS.get());
        phaseTotalTicks = secs * 20;
        phaseTicksRemaining = phaseTotalTicks;
        ALIVE_THIS_ROUND.clear();
        ROUND_ANCHOR.clear();
        READY_IN_CHOOSING.clear();
        MAP_VOTES.clear();
        MAP_CANDIDATES.clear();

        List<ArenaData.ArenaConfig> shuffled = new ArrayList<>(playable);
        java.util.Collections.shuffle(shuffled, BOT_RNG);
        int maxCand = Math.max(2, Wave8Config.MAP_SELECT_CANDIDATES.get());
        for (int i = 0; i < Math.min(maxCand, shuffled.size()); i++) {
            MAP_CANDIDATES.add(shuffled.get(i).name);
        }

        ArenaData.ArenaConfig lobbyArena = data.getArenas().get(activeArenaName);
        if (lobbyArena == null) lobbyArena = shuffled.get(0);

        for (ServerPlayer sp : new ArrayList<>(level.getServer().getPlayerList().getPlayers())) {
            String side = getPlayerTeam(sp.getUUID());
            if (side.equals("ATK") || side.equals("DEF")) {
                resetPlayerForRound(level, sp);
                enforceSurvivalMode(sp);
                sp.getInventory().clearContent();
                giveMatchTabletIfMissing(sp);
                syncPlayerInventory(sp);
                if (lobbyArena.lobbySpawn != null) {
                    teleportToSpawn(level, sp, lobbyArena.lobbySpawn);
                }
                sendSyncToPlayer(level, sp, true);
            } else if (side.equals("SPEC")) {
                DroneManager.stopPiloting(level, sp, null);
                RappelManager.stopRappel(level, sp, false);
                sp.setGameMode(GameType.SPECTATOR);
                if (lobbyArena.lobbySpawn != null) {
                    teleportToSpawn(level, sp, lobbyArena.lobbySpawn);
                }
                sendSyncToPlayer(level, sp, false);
            }
        }

        String mode = normalizeMapSelectMode();
        broadcastTitle(
                level,
                Component.translatable("BAN".equals(mode) ? "title.breachable.map_ban" : "title.breachable.map_vote"),
                Component.translatable("BAN".equals(mode) ? "subtitle.breachable.map_ban" : "subtitle.breachable.map_vote", secs),
                8, 55, 10
        );
        playSoundToAll(level, SoundEvents.UI_BUTTON_CLICK.value(), 0.85f, 1.15f);
        updateBossBar(level);
        broadcastRoster(level);
    }

    private static void finalizeMapSelectPhase(ServerLevel level) {
        ArenaData data = ArenaData.get(level);
        String mode = normalizeMapSelectMode();
        String chosenMap = activeArenaName;

        if (!MAP_CANDIDATES.isEmpty()) {
            if ("BAN".equals(mode)) {
                String atkBan = pickTopMapVote(level, "ATK");
                String defBan = pickTopMapVote(level, "DEF");
                List<String> banned = new ArrayList<>();
                if (atkBan != null) banned.add(atkBan);
                if (defBan != null && !banned.contains(defBan)) banned.add(defBan);

                List<String> remaining = new ArrayList<>();
                for (String c : MAP_CANDIDATES) {
                    if (!banned.contains(c)) remaining.add(c);
                }
                if (remaining.isEmpty()) remaining.addAll(MAP_CANDIDATES);
                chosenMap = remaining.get(BOT_RNG.nextInt(remaining.size()));

                if (!banned.isEmpty()) {
                    broadcastChat(level, Component.translatable("msg.breachable.map_banned", String.join(", ", banned)));
                }
            } else {
                Map<String, Integer> counts = new HashMap<>();
                for (String c : MAP_CANDIDATES) counts.put(c, 0);
                for (String vote : MAP_VOTES.values()) {
                    if (counts.containsKey(vote)) counts.merge(vote, 1, Integer::sum);
                }
                int best = -1;
                List<String> tied = new ArrayList<>();
                for (Map.Entry<String, Integer> e : counts.entrySet()) {
                    if (e.getValue() > best) {
                        best = e.getValue();
                        tied.clear();
                        tied.add(e.getKey());
                    } else if (e.getValue() == best) {
                        tied.add(e.getKey());
                    }
                }
                chosenMap = tied.isEmpty() ? MAP_CANDIDATES.get(0) : tied.get(BOT_RNG.nextInt(tied.size()));
            }
        }

        MAP_CANDIDATES.clear();
        MAP_VOTES.clear();
        READY_IN_CHOOSING.clear();

        if (data.getArenas().containsKey(chosenMap)) {
            activeArenaName = chosenMap;
            data.selectArena(chosenMap);
        }
        mapSelectedForUpcomingRound = true;

        broadcastChat(level, Component.translatable("msg.breachable.map_selected", activeArenaName));
        broadcastTitle(
                level,
                Component.translatable("title.breachable.map_selected"),
                Component.literal("§e" + activeArenaName),
                6, 40, 8
        );
        playSoundToAll(level, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.9f, 1.25f);

        ArenaData.ArenaConfig arena = data.getArenas().get(activeArenaName);
        if (arena == null) {
            stopMatch(level, Component.translatable("msg.breachable.arena_missing"));
            return;
        }
        if (pendingBanAfterMapSelect
                && Wave8Config.BAN_PHASE_ENABLED.get()
                && Wave8Config.BAN_PHASE_SECONDS.get() > 0
                && data.getKits().size() >= 2) {
            pendingBanAfterMapSelect = false;
            beginBanPhase(level, arena);
        } else {
            pendingBanAfterMapSelect = false;
            startNextRound(level);
        }
    }

    @Nullable
    private static String pickTopMapVote(ServerLevel level, String side) {
        Map<String, Integer> counts = new HashMap<>();
        for (Map.Entry<UUID, String> e : MAP_VOTES.entrySet()) {
            if (!side.equals(getPlayerTeam(e.getKey()))) continue;
            if (MAP_CANDIDATES.contains(e.getValue())) {
                counts.merge(e.getValue(), 1, Integer::sum);
            }
        }
        if (counts.isEmpty()) return null;
        int best = -1;
        List<String> tied = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > best) {
                best = e.getValue();
                tied.clear();
                tied.add(e.getKey());
            } else if (e.getValue() == best) {
                tied.add(e.getKey());
            }
        }
        return tied.isEmpty() ? null : tied.get(BOT_RNG.nextInt(tied.size()));
    }

        private static void beginBanPhase(ServerLevel level, ArenaData.ArenaConfig arena) {
        clearRuntimeState(level);
        if (BreachConfig.MATCH_AUTO_RESET_MAP.get()) {
            ResetData.get(level).restoreAll(level);
        }
        Wave8ResetHelper.resetAll(level);

        phase = Phase.BANNING;
        int banSecs = Wave8Config.BAN_PHASE_SECONDS.get();
        phaseTotalTicks = banSecs * 20;
        phaseTicksRemaining = phaseTotalTicks;
        ALIVE_THIS_ROUND.clear();
        ROUND_ANCHOR.clear();
        READY_IN_CHOOSING.clear();
        BAN_VOTES.clear();

        int atkAutoIdx = 0;
        int defAutoIdx = 0;
        for (ServerPlayer sp : new ArrayList<>(level.getServer().getPlayerList().getPlayers())) {
            String side = getPlayerTeam(sp.getUUID());
            if (side.equals("ATK") || side.equals("DEF")) {
                resetPlayerForRound(level, sp);
                enforceSurvivalMode(sp);
                sp.getInventory().clearContent();
                giveMatchTabletIfMissing(sp);
                syncPlayerInventory(sp);

                if (arena.lobbySpawn != null) {
                    teleportToSpawn(level, sp, arena.lobbySpawn);
                } else {
                    List<ArenaData.SpawnPoint> spawns = side.equals("ATK") ? arena.atkSpawns : getEffectiveDefSpawnsForRound(arena);
                    int chosenIdx = PLAYER_SPAWN_IDX.getOrDefault(sp.getUUID(), side.equals("ATK") ? atkAutoIdx++ : defAutoIdx++);
                    ArenaData.SpawnPoint spPoint = spawns.get(Math.abs(chosenIdx) % spawns.size());
                    ROUND_ANCHOR.put(sp.getUUID(), spPoint);
                    teleportToSpawn(level, sp, spPoint);
                }
                sendSyncToPlayer(level, sp, true);
            } else if (side.equals("SPEC")) {
                DroneManager.stopPiloting(level, sp, null);
                RappelManager.stopRappel(level, sp, false);
                sp.setGameMode(GameType.SPECTATOR);
                if (arena.lobbySpawn != null) {
                    teleportToSpawn(level, sp, arena.lobbySpawn);
                }
                sendSyncToPlayer(level, sp, false);
            }
        }

        broadcastTitle(
                level,
                Component.translatable("title.breachable.banning"),
                Component.translatable("subtitle.breachable.banning", banSecs, Wave8Config.BANS_PER_TEAM.get()),
                8, 55, 10
        );
        playSoundToAll(level, SoundEvents.ANVIL_PLACE, 0.75f, 0.9f);
        updateBossBar(level);
        broadcastRoster(level);
    }

    private static void finalizeBanPhase(ServerLevel level) {
        int perTeam = Wave8Config.BANS_PER_TEAM.get();
        List<String> newlyBanned = new ArrayList<>();
        newlyBanned.addAll(tallySideBans(level, "ATK", perTeam));
        newlyBanned.addAll(tallySideBans(level, "DEF", perTeam));

        for (String kit : newlyBanned) {
            BANNED_KITS.add(kit);
        }
        BAN_VOTES.clear();
        READY_IN_CHOOSING.clear();

        // Clear any pre-selected kits that were just banned
        PLAYER_KIT.values().removeIf(BANNED_KITS::contains);

        if (BANNED_KITS.isEmpty()) {
            broadcastChat(level, Component.translatable("msg.breachable.bans_none"));
        } else {
            String joined = String.join(", ", BANNED_KITS);
            broadcastChat(level, Component.translatable("msg.breachable.bans_locked", joined));
            broadcastTitle(
                    level,
                    Component.translatable("title.breachable.bans_locked"),
                    Component.literal("§c" + joined),
                    6, 42, 8
            );
            playSoundToAll(level, SoundEvents.ANVIL_LAND, 0.85f, 0.85f);
        }

        startNextRound(level);
    }

    private static List<String> tallySideBans(ServerLevel level, String side, int maxBans) {
        Map<String, Integer> counts = new HashMap<>();
        int noBanVotes = 0;
        for (Map.Entry<UUID, String> e : BAN_VOTES.entrySet()) {
            if (!side.equals(getPlayerTeam(e.getKey()))) continue;
            String vote = e.getValue();
            if (vote == null || vote.isEmpty()) {
                noBanVotes++;
            } else if (!BANNED_KITS.contains(vote)) {
                counts.merge(vote, 1, Integer::sum);
            }
        }
        if (counts.isEmpty()) return List.of();

        List<Map.Entry<String, Integer>> entries = new ArrayList<>(counts.entrySet());
        java.util.Collections.shuffle(entries, BOT_RNG);
        entries.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));

        List<String> result = new ArrayList<>();
        for (Map.Entry<String, Integer> e : entries) {
            if (result.size() >= maxBans) break;
            if (noBanVotes > e.getValue()) break;
            result.add(e.getKey());
        }
        return result;
    }

    private static List<String> buildTeamBanVoteSummary(ServerLevel level, String viewerTeam) {
        if (phase != Phase.BANNING || (!viewerTeam.equals("ATK") && !viewerTeam.equals("DEF"))) {
            return List.of();
        }
        Map<String, Integer> counts = new HashMap<>();
        for (Map.Entry<UUID, String> e : BAN_VOTES.entrySet()) {
            if (!viewerTeam.equals(getPlayerTeam(e.getKey()))) continue;
            String key = (e.getValue() == null || e.getValue().isEmpty()) ? "__NO_BAN__" : e.getValue();
            counts.merge(key, 1, Integer::sum);
        }
        List<String> out = new ArrayList<>(counts.size());
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            out.add(e.getKey() + ":" + e.getValue());
        }
        return out;
    }

    private static void startNextRound(ServerLevel level) {
        ArenaData data = ArenaData.get(level);
        if (Wave8Config.MAP_SELECT_ENABLED.get()
                && Wave8Config.MAP_SELECT_EVERY_ROUND.get()
                && !mapSelectedForUpcomingRound
                && roundNumber >= 1
                && Wave8Config.MAP_SELECT_SECONDS.get() > 0) {
            List<ArenaData.ArenaConfig> playable = findPlayableArenas(data);
            if (playable.size() >= Math.max(2, Wave8Config.MAP_SELECT_MIN_ARENAS.get())) {
                beginMapSelectPhase(level, data, playable, false);
                return;
            }
        }
        mapSelectedForUpcomingRound = false;
        ArenaData.ArenaConfig arena = data.getArenas().get(activeArenaName);
        if (arena == null) {
            stopMatch(level, Component.translatable("msg.breachable.arena_missing"));
            return;
        }

        clearRuntimeState(level);
        if (BreachConfig.MATCH_AUTO_RESET_MAP.get()) {
            ResetData.get(level).restoreAll(level);
        } else {
            DroneManager.clearAllDrones(level);
            TwinShellManager.clearAll(level);
            SilentStepManager.clearAll(level);
            FootprintManager.clearAll(level);
            SquadManager.clearAll(level);
        }
        Wave8ResetHelper.resetAll(level);

        roundNumber++;
        ALIVE_THIS_ROUND.clear();
        ROUND_ANCHOR.clear();
        READY_IN_CHOOSING.clear();
        bombsLocatedThisRound = false;
        broadcastBombSiteMarkers(level);
        TacticalInventoryManager.deactivateAll(level.getServer());
        releaseAllSpectateLocks(level);
        KingManager.clearRoundState(level);
        EchoVisorManager.clearRoundState(level);
        RegicideManager.clearRoundState(level);
        ArmorPackManager.clearAll(level);
        SiphonWhipManager.clearAll(level);
        OverclockRelayManager.clearAll(level);
        DeadeyeManager.clearAll(level);
        BadCompositionManager.clearAll(level);
        WendigoManager.clearAll(level);
        DeadeyeHomingManager.clearAll(level);
        BadDoctorManager.clearAll(level);
        ROUND_ACTIVE_KIT.clear();
        REVEALED_TO_ATK.clear();
        REVEALED_TO_DEF.clear();
        DEF_SITE_VOTES.clear();
        activeSitePairName = "";
        // Auto-unlock all site pairs if Defenders have already won every available site pair!
        if (usesSitePairs(arena) && arena.hasPlayableSitePairs()) {
            boolean anyUnlocked = false;
            for (ArenaData.SitePair p : arena.getPlayableSitePairs()) {
                if (!LOCKED_SITE_PAIRS.contains(p.name)) {
                    anyUnlocked = true;
                    break;
                }
            }
            if (!anyUnlocked) {
                LOCKED_SITE_PAIRS.clear();
            }
        }
        clearMatchBots(level);
        MatchStatsTracker.clearHudForAll(level);

        // Swap sides after configured round interval
        int swapAfter = BreachConfig.MATCH_SWAP_AFTER_ROUNDS.get();
        boolean swapped = false;
        if (swapAfter > 0 && roundNumber > 1 && ((roundNumber - 1) % swapAfter) == 0) {
            swapSides(level);
            swapped = true;
            broadcastTitle(level, Component.translatable("title.breachable.side_swap"), Component.translatable("subtitle.breachable.side_swap"), 10, 45, 10);
        }

        // Hide enemy nametags during active matches while keeping teammates visible
        setTeamNameTagVisibility(level.getServer(), Team.Visibility.HIDE_FOR_OTHER_TEAMS);

        int choosingSeconds = BreachConfig.MATCH_CHOOSING_SECONDS.get();
        if (choosingSeconds > 0) {
            phase = Phase.CHOOSING;
            phaseTotalTicks = choosingSeconds * 20;
            phaseTicksRemaining = phaseTotalTicks;

            int atkAutoIdx = 0;
            int defAutoIdx = 0;

            for (ServerPlayer sp : new ArrayList<>(level.getServer().getPlayerList().getPlayers())) {
                String side = getPlayerTeam(sp.getUUID());
                if (side.equals("ATK") || side.equals("DEF")) {
                    resetPlayerForRound(level, sp);
                    enforceSurvivalMode(sp);
                    sp.getInventory().clearContent();
                    giveMatchTabletIfMissing(sp);
                    syncPlayerInventory(sp);

                    if (arena.lobbySpawn != null) {
                        teleportToSpawn(level, sp, arena.lobbySpawn);
                    } else {
                        List<ArenaData.SpawnPoint> spawns = side.equals("ATK") ? arena.atkSpawns : getEffectiveDefSpawnsForRound(arena);
                        int chosenIdx = PLAYER_SPAWN_IDX.getOrDefault(sp.getUUID(), side.equals("ATK") ? atkAutoIdx++ : defAutoIdx++);
                        ArenaData.SpawnPoint spPoint = spawns.get(Math.abs(chosenIdx) % spawns.size());
                        ROUND_ANCHOR.put(sp.getUUID(), spPoint);
                        teleportToSpawn(level, sp, spPoint);
                    }
                    // Auto-open the menu so everyone can pick kits and spawns immediately
                    sendSyncToPlayer(level, sp, true);
                } else if (side.equals("SPEC")) {
                    DroneManager.stopPiloting(level, sp, null);
                    RappelManager.stopRappel(level, sp, false);
                    sp.setGameMode(GameType.SPECTATOR);
                    if (arena.lobbySpawn != null) {
                        teleportToSpawn(level, sp, arena.lobbySpawn);
                    }
                    sendSyncToPlayer(level, sp, false);
                }
                // N/A players are completely untouched (no teleport, no gamemode change, no GUI popup)
            }

            if (!swapped) {
                broadcastTitle(
                        level,
                        Component.translatable("title.breachable.choosing", roundNumber),
                        Component.translatable("subtitle.breachable.choosing", choosingSeconds),
                        8, 50, 10
                );
            }
            playSoundToAll(level, SoundEvents.UI_BUTTON_CLICK.value(), 0.9f, 1.25f);
            updateBossBar(level);
            broadcastRoster(level);
            return;
        }

        deployPlayersAndStartPrepOrAction(level, data, arena);
    }

    private static void deployPlayersAndStartPrepOrAction(ServerLevel level, ArenaData data, ArenaData.ArenaConfig arena) {
        KingManager.clearRoundState(level);
        ALIVE_THIS_ROUND.clear();
        ROUND_ANCHOR.clear();
        READY_IN_CHOOSING.clear();
        ROUND_ACTIVE_KIT.clear();
        REVEALED_TO_ATK.clear();
        REVEALED_TO_DEF.clear();

        // Resolve Defender-voted R6 Site Pair for this round (if arena defines Site Pairs)
        activeSitePairName = "";
        bombsLocatedThisRound = false;
        if (arena.gameMode.equals("BOMB") && usesSitePairs(arena) && arena.hasPlayableSitePairs()) {
            ArenaData.SitePair chosenPair = resolveVotedSitePair(level, arena);
            if (chosenPair != null) {
                activeSitePairName = chosenPair.name;
                if (Wave8Config.SITE_PAIR_ANNOUNCE_TO_DEF.get()) {
                    Component siteMsg = Component.translatable("msg.breachable.site_pair_selected", chosenPair.name);
                    for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                        String t = getPlayerTeam(sp.getUUID());
                        if ("DEF".equals(t) || "SPEC".equals(t)) {
                            sp.sendSystemMessage(siteMsg);
                        }
                    }
                }
            }
        }
        DEF_SITE_VOTES.clear();

        int prepSeconds = BreachConfig.MATCH_PREP_SECONDS.get();
        phase = prepSeconds > 0 ? Phase.PREP : Phase.ACTION;
        phaseTotalTicks = Math.max(20, (prepSeconds > 0 ? prepSeconds : BreachConfig.MATCH_ACTION_SECONDS.get()) * 20);
        phaseTicksRemaining = phaseTotalTicks;

        List<ServerPlayer> atkAliveList = new ArrayList<>();
        int atkAutoIdx = 0;
        int defAutoIdx = 0;

        // Pre-reserve explicitly chosen kits per team so auto-fallback never hands out duplicates
        boolean uniqueKits = BreachConfig.MATCH_UNIQUE_KITS_PER_TEAM.get();
        Set<String> usedAtkKits = new HashSet<>();
        Set<String> usedDefKits = new HashSet<>();
        List<ServerPlayer> onlineNow = new ArrayList<>(level.getServer().getPlayerList().getPlayers());
        if (uniqueKits) {
            for (ServerPlayer sp : onlineNow) {
                String side = getPlayerTeam(sp.getUUID());
                if (!side.equals("ATK") && !side.equals("DEF")) continue;
                String sel = PLAYER_KIT.get(sp.getUUID());
                ArenaData.KitDefinition kd = sel != null ? data.getKits().get(sel) : null;
                if (kd != null && kd.allowedFor(side) && !BANNED_KITS.contains(kd.name)) {
                    Set<String> teamUsed = side.equals("ATK") ? usedAtkKits : usedDefKits;
                    if (!teamUsed.add(kd.name)) {
                        // Resolve edge-case duplicate by clearing the second player's stale choice
                        PLAYER_KIT.remove(sp.getUUID());
                    }
                }
            }
        }

        List<ServerPlayer> roundParticipants = new ArrayList<>();
        for (ServerPlayer sp : onlineNow) {
            String side = getPlayerTeam(sp.getUUID());

            if (side.equals("ATK") || side.equals("DEF")) {
                resetPlayerForRound(level, sp);
                ALIVE_THIS_ROUND.add(sp.getUUID());
                enforceSurvivalMode(sp);

                // Apply selected kit or first available unique team default
                Set<String> teamUsed = side.equals("ATK") ? usedAtkKits : usedDefKits;
                applyPlayerRoundKit(data, sp, side, uniqueKits ? teamUsed : null);
                if (!Wave8Config.TACTICAL_INV_ENABLED.get() || !Wave8Config.TACTICAL_INV_HIDE_MATCH_TABLET.get()) {
                    giveMatchTabletIfMissing(sp);
                }

                List<ArenaData.SpawnPoint> spawns = side.equals("ATK") ? arena.atkSpawns : getEffectiveDefSpawnsForRound(arena);
                int chosenIdx = PLAYER_SPAWN_IDX.getOrDefault(sp.getUUID(), side.equals("ATK") ? atkAutoIdx++ : defAutoIdx++);
                ArenaData.SpawnPoint spPoint = spawns.get(Math.abs(chosenIdx) % spawns.size());
                ROUND_ANCHOR.put(sp.getUUID(), spPoint);
                teleportToSpawn(level, sp, spPoint);

                roundParticipants.add(sp);
                if (side.equals("ATK")) {
                    atkAliveList.add(sp);
                }
            } else if (side.equals("SPEC")) {
                TacticalInventoryManager.deactivateForPlayer(sp);
                DroneManager.stopPiloting(level, sp, null);
                RappelManager.stopRappel(level, sp, false);
                sp.setGameMode(GameType.SPECTATOR);
                if (arena.lobbySpawn != null) {
                    teleportToSpawn(level, sp, arena.lobbySpawn);
                }
            }
            // N/A players stay untouched in the world
        }

        // Determine Defuser carrier (Bomb mode) & activate clean R6 Tactical Inventory for every combatant!
        ServerPlayer defuserCarrier = (arena.gameMode.equals("BOMB") && !atkAliveList.isEmpty())
                ? atkAliveList.get((roundNumber - 1) % atkAliveList.size())
                : null;
        for (ServerPlayer combatant : roundParticipants) {
            String side = getPlayerTeam(combatant.getUUID());
            boolean isCarrier = (combatant == defuserCarrier);
            TacticalInventoryManager.prepareAndActivateForRound(combatant, side, isCarrier);
            if (isCarrier) {
                combatant.displayClientMessage(Component.translatable("msg.breachable.defuser_carrier"), false);
            }
        }

        // Spawn configured Arena Default Cams for Defense (destroyed cams respawn fresh every round!)
        if (Wave8Config.DEFAULT_CAMS_ENABLED.get()) {
            spawnArenaDefaultCams(level, arena);
        }

        // Spawn Match Bots with Random Kits (respecting unique kits per team alongside human players)
        List<SquadMinionEntity> spawnedAtkBots = spawnMatchBotsForSide(
                level, data, arena, "ATK", atkBotCount, usedAtkKits, uniqueKits, atkAutoIdx
        );
        spawnMatchBotsForSide(
                level, data, arena, "DEF", defBotCount, usedDefKits, uniqueKits, defAutoIdx
        );

        // If Bomb mode has no human ATK players (e.g. Solo DEF vs ATK Bots), hand Defuser to an ATK bot!
        if (arena.gameMode.equals("BOMB") && atkAliveList.isEmpty() && !spawnedAtkBots.isEmpty()) {
            SquadMinionEntity carrierBot = spawnedAtkBots.get((roundNumber - 1) % spawnedAtkBots.size());
            carrierBot.setCarriesDefuser(true);
        }

        // Snapshot exact King Crown wearers for this freshly deployed round (zero stale entries from prior rounds!)
        KingManager.scanRoundKings(level);

        MatchStatsTracker.beginRound(roundParticipants, buildCombinedTeamMap());
        for (Map.Entry<UUID, String> be : BOT_TEAM.entrySet()) {
            MatchStatsTracker.registerBotParticipant(be.getKey(), BOT_NAME.getOrDefault(be.getKey(), "Bot"), be.getValue());
        }
        MatchStatsTracker.clearHudForAll(level);

        for (ServerPlayer sp : roundParticipants) {
            syncPlayerInventory(sp);
        }

        if (phase == Phase.PREP) {
            broadcastTitle(
                    level,
                    Component.translatable("title.breachable.prep", roundNumber),
                    Component.translatable("subtitle.breachable.prep"),
                    10, 50, 10
            );
            playSoundToAll(level, SoundEvents.NOTE_BLOCK_PLING.value(), 0.8f, 1.2f);
        } else {
            beginActionPhase(level);
        }

        updateBossBar(level);
        broadcastSync(level);
        broadcastRoster(level);
        broadcastBombSiteMarkers(level);
    }

    private static void checkAllReadyInChoosing(ServerLevel level) {
        if (phase != Phase.CHOOSING && phase != Phase.BANNING && phase != Phase.MAP_SELECT) return;
        int total = 0;
        int ready = 0;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            String side = getPlayerTeam(sp.getUUID());
            if (side.equals("ATK") || side.equals("DEF")) {
                total++;
                if (READY_IN_CHOOSING.contains(sp.getUUID())) ready++;
            }
        }
        if (total == 0) return;
        broadcastChat(level, Component.translatable("msg.breachable.choosing_ready_count", ready, total));
        if (ready >= total) {
            phaseTicksRemaining = Math.min(phaseTicksRemaining, 20);
        }
    }

    private static void beginActionPhase(ServerLevel level) {
        phase = Phase.ACTION;
        phaseTotalTicks = Math.max(20, BreachConfig.MATCH_ACTION_SECONDS.get() * 20);
        phaseTicksRemaining = phaseTotalTicks;

        for (UUID uuid : ALIVE_THIS_ROUND) {
            ServerPlayer sp = level.getServer().getPlayerList().getPlayer(uuid);
            if (sp != null) {
                sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                enforceSurvivalMode(sp);
            }
        }

        broadcastTitle(level, Component.translatable("title.breachable.action"), Component.translatable("subtitle.breachable.action"), 5, 40, 10);
        playSoundToAll(level, SoundEvents.RAID_HORN.value(), 0.9f, 1.15f);
        updateBossBar(level);
        broadcastSync(level);
    }

    private static void endRound(ServerLevel level, String winnerSide, String reasonKey) {
        if (phase == Phase.ROUND_END || phase == Phase.MATCH_END || phase == Phase.LOBBY) return;

        Component reason = Component.translatable(reasonKey);

        if (winnerSide.equals("ATK")) atkScore++;
        else if (winnerSide.equals("DEF")) {
            defScore++;
            if (!activeSitePairName.isEmpty() && Wave8Config.SITE_PAIR_LOCK_ON_WIN.get()) {
                LOCKED_SITE_PAIRS.add(activeSitePairName);
            }
        }

        defusingPlayerUuid = null;
        defuseProgressTicks = 0;
        clearDroppedDefusers(level);
        TacticalInventoryManager.deactivateAll(level.getServer());
        releaseAllSpectateLocks(level);
        KingManager.clearRoundState(level);
        EchoVisorManager.clearRoundState(level);
        RegicideManager.clearRoundState(level);
        ArmorPackManager.clearAll(level);
        SiphonWhipManager.clearAll(level);
        OverclockRelayManager.clearAll(level);
        DeadeyeManager.clearAll(level);
        BadCompositionManager.clearAll(level);
        WendigoManager.clearAll(level);
        DeadeyeHomingManager.clearAll(level);
        BadDoctorManager.clearAll(level);

        int roundsToWin = BreachConfig.MATCH_ROUNDS_TO_WIN.get();
        boolean isDraw = winnerSide.equals("DRAW");
        boolean matchOver = !isDraw && (atkScore >= roundsToWin || defScore >= roundsToWin);

        if (matchOver) {
            phase = Phase.MATCH_END;
            phaseTotalTicks = 180; // 9s post-match summary display
            phaseTicksRemaining = phaseTotalTicks;
            Component winTitle = Component.translatable(winnerSide.equals("ATK") ? "title.breachable.match_win_atk" : "title.breachable.match_win_def");
            broadcastTitle(level, winTitle, Component.translatable("subtitle.breachable.match_score", atkScore, defScore), 10, 100, 20);
            playSoundToAll(level, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
        } else if (isDraw) {
            phase = Phase.ROUND_END;
            phaseTotalTicks = Math.max(40, BreachConfig.MATCH_ROUND_END_SECONDS.get() * 20);
            phaseTicksRemaining = phaseTotalTicks;
            Component drawTitle = Component.translatable("title.breachable.round_draw", roundNumber);
            broadcastTitle(level, drawTitle, Component.translatable("subtitle.breachable.round_reason_score", reason, atkScore, defScore), 8, 60, 12);
            playSoundToAll(level, SoundEvents.BELL_RESONATE, 0.85f, 0.85f);
        } else {
            phase = Phase.ROUND_END;
            phaseTotalTicks = Math.max(40, BreachConfig.MATCH_ROUND_END_SECONDS.get() * 20);
            phaseTicksRemaining = phaseTotalTicks;
            Component winTitle = Component.translatable(winnerSide.equals("ATK") ? "title.breachable.round_win_atk" : "title.breachable.round_win_def", roundNumber);
            broadcastTitle(level, winTitle, Component.translatable("subtitle.breachable.round_reason_score", reason, atkScore, defScore), 8, 60, 12);
            playSoundToAll(level, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.9f, 1.1f);
        }

        broadcastChat(level, Component.translatable("msg.breachable.round_summary", roundNumber, reason, atkScore, defScore));
        MatchStatsTracker.finalizeRoundAndBroadcast(
                level,
                matchOver,
                roundNumber,
                winnerSide,
                reasonKey,
                atkScore,
                defScore,
                (phaseTotalTicks * 50) + 500,
                ALIVE_THIS_ROUND,
                buildCombinedTeamMap()
        );
        updateBossBar(level);
        broadcastSync(level);
        broadcastRoster(level);
    }

    private static void swapSides(ServerLevel level) {
        int tmp = atkScore;
        atkScore = defScore;
        defScore = tmp;
        LOCKED_SITE_PAIRS.clear();
        DEF_SITE_VOTES.clear();
        activeSitePairName = "";
        int tmpBots = atkBotCount;
        atkBotCount = defBotCount;
        defBotCount = tmpBots;

        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            String cur = getPlayerTeam(sp.getUUID());
            if (cur.equals("ATK")) {
                assignPlayerTeam(level, sp, "DEF");
                PLAYER_SPAWN_IDX.put(sp.getUUID(), 0);
                PLAYER_KIT.remove(sp.getUUID());
            } else if (cur.equals("DEF")) {
                assignPlayerTeam(level, sp, "ATK");
                PLAYER_SPAWN_IDX.put(sp.getUUID(), 0);
                PLAYER_KIT.remove(sp.getUUID());
            }
        }
    }

    // =========================================================================
    // TICK LOOP & FREEZE / DEFUSE / WIN CONDITIONS
    // =========================================================================

    public static void onServerTick(ServerTickEvent.Post event) {
        if (phase == Phase.LOBBY || matchLevel == null) return;
        ServerLevel level = matchLevel;
        long gameTime = event.getServer().getTickCount();

        // Keep players anchored at spawn during choosing phase when no lobby spawn is configured
        if ((phase == Phase.CHOOSING || phase == Phase.BANNING) && !ROUND_ANCHOR.isEmpty()) {
            for (Map.Entry<UUID, ArenaData.SpawnPoint> entry : ROUND_ANCHOR.entrySet()) {
                ServerPlayer sp = level.getServer().getPlayerList().getPlayer(entry.getKey());
                if (sp == null || !sp.isAlive()) continue;
                ArenaData.SpawnPoint anchor = entry.getValue();
                double dx = sp.getX() - anchor.x();
                double dy = sp.getY() - anchor.y();
                double dz = sp.getZ() - anchor.z();
                if (dx * dx + dz * dz > 0.09 || Math.abs(dy) > 0.6) {
                    sp.teleportTo(level, anchor.x(), anchor.y(), anchor.z(), sp.getYRot(), sp.getXRot());
                    sp.setDeltaMovement(Vec3.ZERO);
                }
            }
        }

        // Pin attackers at spawn during prep phase while still allowing drone throws and piloting
        if (phase == Phase.PREP) {
            for (UUID uuid : ALIVE_THIS_ROUND) {
                if (!"ATK".equals(PLAYER_TEAM.get(uuid))) continue;
                ServerPlayer atk = level.getServer().getPlayerList().getPlayer(uuid);
                if (atk == null || !atk.isAlive()) continue;

                ArenaData.SpawnPoint anchor = ROUND_ANCHOR.get(uuid);
                if (anchor != null) {
                    double dx = atk.getX() - anchor.x();
                    double dy = atk.getY() - anchor.y();
                    double dz = atk.getZ() - anchor.z();
                    if (dx * dx + dz * dz > 0.09 || Math.abs(dy) > 0.6) {
                        // Preserve look rotation so mouse steering stays smooth while piloting a drone
                        atk.teleportTo(level, anchor.x(), anchor.y(), anchor.z(), atk.getYRot(), atk.getXRot());
                        atk.setDeltaMovement(Vec3.ZERO);
                    }
                }
                if (gameTime % 5 == 0) {
                    atk.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 12, 10, false, false, false));
                }
            }
        }

        // Enforce Teammate Spectate Lock for eliminated ATK/DEF players (anti-ghosting & Ping Wheel protection)
        if ((phase == Phase.PREP || phase == Phase.ACTION || phase == Phase.PLANTED)
                && Wave8Config.SPECTATE_LOCK_ENABLED.get()) {
            enforceSpectateLocks(level, gameTime);
        }

        // Check if an Attacker's drone or direct sightline located one of the active Bomb Sites!
        if ((phase == Phase.PREP || phase == Phase.ACTION) && gameTime % 4 == 0 && !bombsLocatedThisRound) {
            tickBombDiscovery(level);
        }

        // Render plant site floor rings (always visible to DEF/SPEC; visible to ATK only after locating the bombs!)
        if ((phase == Phase.PREP || phase == Phase.ACTION) && gameTime % 12 == 0) {
            ArenaData.ArenaConfig arena = ArenaData.get(level).getArenas().get(activeArenaName);
            if (arena != null && arena.gameMode.equals("BOMB")) {
                for (ArenaData.PlantSite site : getActiveRoundPlantSites(arena)) {
                    spawnSiteRingParticles(level, site);
                }
            }
        }

        // Planted defuser: periodic beep and disarm progress
        if (phase == Phase.PLANTED && plantedDefuserPos != null) {
            if (!(level.getBlockState(plantedDefuserPos).getBlock() instanceof DefuserBlock)) {
                // Defuser block was removed externally (e.g. broken in Creative or /setblock) -> clean up immediately
                BlockPos removedPos = plantedDefuserPos;
                plantedDefuserPos = null;
                defusingPlayerUuid = null;
                defuseProgressTicks = 0;
                level.playSound(null, removedPos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.1f, 1.4f);
                endRound(level, "DEF", "reason.breachable.defused");
                return;
            }
            int beepInterval = phaseTicksRemaining < 100 ? 6 : (phaseTicksRemaining < 200 ? 10 : 20);
            if (gameTime % beepInterval == 0) {
                level.playSound(null, plantedDefuserPos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 1.0f, phaseTicksRemaining < 100 ? 2.0f : 1.55f);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, plantedDefuserPos.getX() + 0.5, plantedDefuserPos.getY() + 0.42, plantedDefuserPos.getZ() + 0.5, 4, 0.12, 0.08, 0.12, 0.04);
            }

            // Advance disarm progress while the defender holds right-click
            if (defusingPlayerUuid != null) {
                ServerPlayer defuser = level.getServer().getPlayerList().getPlayer(defusingPlayerUuid);
                boolean stillValid = defuser != null
                        && defuser.isAlive()
                        && ALIVE_THIS_ROUND.contains(defuser.getUUID())
                        && "DEF".equals(PLAYER_TEAM.get(defuser.getUUID()))
                        && (gameTime - lastDefuseInteractTick) <= 8
                        && defuser.position().distanceTo(Vec3.atCenterOf(plantedDefuserPos)) <= 3.5;

                if (stillValid) {
                    defuseProgressTicks++;
                    defuser.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 8, 4, false, false, false));
                    int needed = Math.max(20, BreachConfig.MATCH_DEFUSE_TICKS.get());
                    if (defuseProgressTicks % 5 == 0) {
                        level.playSound(null, plantedDefuserPos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.6f, 1.4f + (defuseProgressTicks / (float) needed) * 0.5f);
                    }
                    defuser.displayClientMessage(buildProgressBar(Component.translatable("bar.breachable.defusing"), defuseProgressTicks, needed), true);

                    if (defuseProgressTicks >= needed) {
                        BlockState bs = level.getBlockState(plantedDefuserPos);
                        if (bs.getBlock() instanceof DefuserBlock) {
                            level.setBlock(plantedDefuserPos, bs.setValue(DefuserBlock.STAGE, 1), 3);
                        }
                        level.playSound(null, plantedDefuserPos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.3f, 1.4f);
                        MatchStatsTracker.recordDefuse(defuser, PLAYER_TEAM.getOrDefault(defuser.getUUID(), "DEF"));
                        defusingPlayerUuid = null;
                        defuseProgressTicks = 0;
                        endRound(level, "DEF", "reason.breachable.defused");
                        return;
                    }
                } else {
                    if (defuser != null && defuseProgressTicks > 0) {
                        defuser.displayClientMessage(Component.translatable("msg.breachable.defuse_cancelled"), true);
                    }
                    defusingPlayerUuid = null;
                    defuseProgressTicks = 0;
                }
            }
        }

        // Tick down round phase timer
        phaseTicksRemaining--;
        if (gameTime % 10 == 0) {
            updateBossBar(level);
        }
        if (gameTime % 20 == 0) {
            broadcastRoster(level);
        }

        // Countdown ticks for the final 5 seconds
        if ((phase == Phase.MAP_SELECT || phase == Phase.BANNING || phase == Phase.CHOOSING || phase == Phase.PREP || phase == Phase.ACTION || phase == Phase.PLANTED)
                && phaseTicksRemaining > 0 && phaseTicksRemaining <= 100 && phaseTicksRemaining % 20 == 0) {
            playSoundToAll(level, SoundEvents.NOTE_BLOCK_HAT.value(), 0.65f, 1.35f);
        }

        if (phaseTicksRemaining <= 0) {
            switch (phase) {
                case MAP_SELECT -> finalizeMapSelectPhase(level);
                case BANNING -> finalizeBanPhase(level);
                case CHOOSING -> {
                    ArenaData data = ArenaData.get(level);
                    ArenaData.ArenaConfig arena = data.getArenas().get(activeArenaName);
                    if (arena == null) {
                        stopMatch(level, Component.translatable("msg.breachable.arena_missing"));
                    } else {
                        deployPlayersAndStartPrepOrAction(level, data, arena);
                    }
                }
                case PREP -> beginActionPhase(level);
                case ACTION -> endRound(level, "DEF", "reason.breachable.time_expired");
                case PLANTED -> {
                    if (plantedDefuserPos != null) {
                        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, plantedDefuserPos.getX() + 0.5, plantedDefuserPos.getY() + 0.5, plantedDefuserPos.getZ() + 0.5, 1, 0, 0, 0, 0);
                        level.playSound(null, plantedDefuserPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.8f, 0.85f);
                    }
                    endRound(level, "ATK", "reason.breachable.detonated");
                }
                case ROUND_END -> startNextRound(level);
                case MATCH_END -> stopMatch(level, Component.translatable("msg.breachable.match_finished"));
                default -> {}
            }
        }
    }

    // =========================================================================
    // DEFUSER PLANTING & DEFUSING HOOKS
    // =========================================================================

    @Nullable
    public static String canStartPlanting(ServerLevel level, ServerPlayer player) {
        Component c = canStartPlantingComponent(level, player);
        return c == null ? null : c.getString();
    }

    @Nullable
    public static Component canStartPlantingComponent(ServerLevel level, ServerPlayer player) {
        if (phase == Phase.LOBBY) {
            return Component.translatable("msg.breachable.plant_no_match");
        }
        if (phase != Phase.ACTION) {
            return Component.translatable("msg.breachable.plant_action_only");
        }
        if (!"ATK".equals(PLAYER_TEAM.get(player.getUUID())) || !ALIVE_THIS_ROUND.contains(player.getUUID())) {
            return Component.translatable("msg.breachable.plant_atk_only");
        }
        ArenaData.ArenaConfig activeArena = ArenaData.get(level).getArenas().get(activeArenaName);
        if (activeArena == null || !"BOMB".equals(activeArena.gameMode)) {
            return Component.translatable("msg.breachable.plant_bomb_mode_only");
        }
        if (!player.onGround()) {
            return Component.translatable("msg.breachable.plant_on_ground");
        }
        ArenaData.PlantSite site = findSiteAt(level, player.position());
        if (site == null) {
            return Component.translatable("msg.breachable.plant_in_site");
        }
        BlockPos feet = player.blockPosition();
        if (!level.getBlockState(feet).canBeReplaced()) {
            return Component.translatable("msg.breachable.plant_no_space");
        }
        return null;
    }

    public static void onPlantUseTick(ServerLevel level, ServerPlayer player, int elapsed, int total) {
        Component err = canStartPlantingComponent(level, player);
        if (err != null) {
            player.stopUsingItem();
            player.displayClientMessage(err, true);
            return;
        }
        ArenaData.PlantSite site = findSiteAt(level, player.position());
        String siteLabel = site != null ? site.name() : "?";

        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, 4, false, false, false));
        player.displayClientMessage(buildProgressBar(Component.translatable("bar.breachable.planting", siteLabel), elapsed, total), true);

        if (elapsed % 5 == 0) {
            level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.75f, 1.25f + (elapsed / (float) Math.max(1, total)) * 0.55f);
        }
    }

    public static boolean completePlant(ServerLevel level, ServerPlayer player) {
        Component err = canStartPlantingComponent(level, player);
        if (err != null) {
            player.displayClientMessage(err, true);
            return false;
        }

        ArenaData.PlantSite site = findSiteAt(level, player.position());
        BlockPos pos = player.blockPosition().immutable();
        ResetData.recordOriginal(level, pos);

        Direction facing = player.getDirection().getOpposite();
        BlockState state = Breachable.DEFUSER_BLOCK.get().defaultBlockState()
                .setValue(DefuserBlock.FACING, facing)
                .setValue(DefuserBlock.STAGE, 0);
        level.setBlock(pos, state, 3);

        plantedDefuserPos = pos;
        plantedSiteName = site != null ? site.name() : "A";
        bombsLocatedThisRound = true;
        MatchStatsTracker.recordPlant(player, PLAYER_TEAM.getOrDefault(player.getUUID(), "ATK"));
        phase = Phase.PLANTED;
        phaseTotalTicks = Math.max(100, BreachConfig.MATCH_DEFUSE_TIMER_SECONDS.get() * 20);
        phaseTicksRemaining = phaseTotalTicks;

        broadcastTitle(
                level,
                Component.translatable("title.breachable.planted", plantedSiteName),
                Component.translatable("subtitle.breachable.planted"),
                5, 55, 10
        );
        playSoundToAll(level, SoundEvents.BEACON_ACTIVATE, 1.1f, 1.3f);
        updateBossBar(level);
        broadcastSync(level);
        broadcastBombSiteMarkers(level);
        return true;
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        BlockPos pos = event.getPos();
        if (phase != Phase.PLANTED || plantedDefuserPos == null || !pos.equals(plantedDefuserPos)) return;
        if (!"DEF".equals(PLAYER_TEAM.get(player.getUUID())) || !ALIVE_THIS_ROUND.contains(player.getUUID())) {
            return;
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);

        long gameTime = level.getServer().getTickCount();
        if (defusingPlayerUuid == null || !defusingPlayerUuid.equals(player.getUUID())) {
            defusingPlayerUuid = player.getUUID();
            defuseProgressTicks = 0;
        }
        lastDefuseInteractTick = gameTime;
    }

    // =========================================================================
    // COMBAT / DEATH / DISCONNECT HOOKS
    // =========================================================================

    public static void onPlayerDamage(LivingDamageEvent.Pre event) {
        boolean isMatchCombatant = (event.getEntity() instanceof ServerPlayer)
                || (event.getEntity() instanceof SquadMinionEntity bot && bot.isMatchBot());
        if (!isMatchCombatant) return;

        if (phase == Phase.CHOOSING) {
            event.setNewDamage(0.0f);
            return;
        }
        if (phase != Phase.PREP) return;
        if (BreachConfig.MATCH_INVULNERABLE_IN_PREP.get()) {
            event.setNewDamage(0.0f);
        }
    }

    public static void onPlayerDamagePost(LivingDamageEvent.Post event) {
        if (phase != Phase.ACTION && phase != Phase.PLANTED) return;
        float dmg = event.getNewDamage();
        if (dmg <= 0.01f) return;

        UUID vicId;
        String vicTeam;
        ServerLevel level;
        if (event.getEntity() instanceof ServerPlayer victim) {
            if (!ALIVE_THIS_ROUND.contains(victim.getUUID())) return;
            vicId = victim.getUUID();
            vicTeam = getPlayerTeam(vicId);
            level = victim.serverLevel();
        } else if (event.getEntity() instanceof SquadMinionEntity bot && bot.isMatchBot()) {
            if (!ALIVE_THIS_ROUND.contains(bot.getUUID())) return;
            if (!(bot.level() instanceof ServerLevel sl)) return;
            vicId = bot.getUUID();
            vicTeam = BOT_TEAM.getOrDefault(vicId, bot.getMatchSide());
            level = sl;
        } else {
            return;
        }

        net.minecraft.world.entity.Entity attacker = MatchStatsTracker.resolveAttackerEntity(event.getSource());
        if (attacker == null) return;
        UUID atkId = attacker.getUUID();
        String atkTeam = getCombatantTeam(atkId);
        String atkName = getCombatantName(level, atkId);
        long gameTime = level.getServer().getTickCount();
        MatchStatsTracker.recordEntityDamage(atkId, atkName, atkTeam, vicId, vicTeam, dmg, gameTime);
    }

    public static void onPlayerDeath(LivingDeathEvent event) {
        if (phase != Phase.PREP && phase != Phase.ACTION && phase != Phase.PLANTED) return;

        if (event.getEntity() instanceof SquadMinionEntity bot && bot.isMatchBot()) {
            UUID botId = bot.getUUID();
            if (!ALIVE_THIS_ROUND.remove(botId)) return;
            if (!(bot.level() instanceof ServerLevel level)) return;

            String botSide = BOT_TEAM.getOrDefault(botId, bot.getMatchSide());
            String botDisplayName = BOT_NAME.getOrDefault(botId, bot.getBotCallsign());

            if (bot.carriesDefuser()) {
                bot.setCarriesDefuser(false);
                bot.spawnAtLocation(new ItemStack(Breachable.DEFUSER_ITEM.get()));
                broadcastChat(level, Component.translatable("msg.breachable.defuser_dropped"));
            }

            level.sendParticles(ParticleTypes.SMOKE, bot.getX(), bot.getY() + 1.0, bot.getZ(), 18, 0.3, 0.5, 0.3, 0.05);
            long gameTime = level.getServer().getTickCount();
            MatchStatsTracker.KillOutcome ko = MatchStatsTracker.recordEntityElimination(
                    level, botId, botDisplayName, botSide, event.getSource(), buildCombinedTeamMap(), gameTime
            );

            Component killMsg;
            if (ko.killerName() != null) {
                String key = botSide.equals("ATK") ? "msg.breachable.eliminated_by_atk" : "msg.breachable.eliminated_by_def";
                killMsg = Component.translatable(key, botDisplayName, ko.killerName());
                if (!ko.assistNames().isEmpty()) {
                    killMsg = killMsg.copy().append(Component.literal(" §8(+" + String.join(", ", ko.assistNames()) + ")"));
                }
            } else {
                String key = botSide.equals("ATK") ? "msg.breachable.eliminated_atk" : "msg.breachable.eliminated_def";
                killMsg = Component.translatable(key, botDisplayName);
            }
            MatchStatsTracker.KillCause botCause = MatchStatsTracker.resolveKillCause(level, botId, event.getSource(), gameTime);
            KillfeedPayload.broadcastKill(
                    level,
                    ko.killerName() != null ? ko.killerName() : "",
                    ko.killerTeam(),
                    botDisplayName,
                    botSide,
                    botCause.weaponLabel(),
                    botCause.headshot(),
                    botCause.wallbang()
            );
            broadcastChat(level, killMsg);
            broadcastRoster(level);
            RegicideManager.onCombatantEliminated(level, botId);
            BadDoctorManager.onCombatantEliminated(level, botId);
            String botCheckmateWinner = KingManager.onCombatantEliminated(level, bot, botId, botDisplayName, botSide);
            if (botCheckmateWinner != null) {
                endRound(level, botCheckmateWinner, botSide.equals("ATK") ? "reason.breachable.atk_king_checkmate" : "reason.breachable.def_king_checkmate");
                return;
            }
            checkEliminationWin(level);
            return;
        }

        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        if (!ALIVE_THIS_ROUND.contains(victim.getUUID())) return;

        event.setCanceled(true); // Clean one-life transition to Spectator without triggering the death screen
        ServerLevel level = victim.serverLevel();

        DroneManager.stopPiloting(level, victim, null);
        RappelManager.stopRappel(level, victim, false);
        ALIVE_THIS_ROUND.remove(victim.getUUID());

        // Drop the defuser on death so teammates can recover it
        dropDefuserIfCarried(level, victim);
        TacticalInventoryManager.deactivateForPlayer(victim);

        victim.setHealth(victim.getMaxHealth());
        victim.removeAllEffects();
        MedSystemCompat.healPlayerFull(victim);
        victim.setGameMode(GameType.SPECTATOR);

        level.sendParticles(ParticleTypes.SMOKE, victim.getX(), victim.getY() + 1.0, victim.getZ(), 18, 0.3, 0.5, 0.3, 0.05);
        long gameTime = level.getServer().getTickCount();
        MatchStatsTracker.KillOutcome ko = MatchStatsTracker.recordElimination(level, victim, event.getSource(), buildCombinedTeamMap(), gameTime);

        String victimTeam = PLAYER_TEAM.getOrDefault(victim.getUUID(), "SPEC");
        Component killMsg;
        if (ko.killerName() != null) {
            String key = victimTeam.equals("ATK") ? "msg.breachable.eliminated_by_atk" : "msg.breachable.eliminated_by_def";
            killMsg = Component.translatable(key, victim.getGameProfile().getName(), ko.killerName());
            if (!ko.assistNames().isEmpty()) {
                killMsg = killMsg.copy().append(Component.literal(" §8(+" + String.join(", ", ko.assistNames()) + ")"));
            }
        } else {
            String key = victimTeam.equals("ATK") ? "msg.breachable.eliminated_atk" : "msg.breachable.eliminated_def";
            killMsg = Component.translatable(key, victim.getGameProfile().getName());
        }
        MatchStatsTracker.KillCause cause = MatchStatsTracker.resolveKillCause(level, victim.getUUID(), event.getSource(), gameTime);
        KillfeedPayload.broadcastKill(
                level,
                ko.killerName() != null ? ko.killerName() : "",
                ko.killerTeam(),
                victim.getGameProfile().getName(),
                victimTeam,
                cause.weaponLabel(),
                cause.headshot(),
                cause.wallbang()
        );
        broadcastChat(level, killMsg);
        broadcastRoster(level);

        // Concise killer remaining-HP readout for the eliminated player
        Entity killerEnt = MatchStatsTracker.resolveAttackerEntity(event.getSource());
        if (killerEnt instanceof net.minecraft.world.entity.LivingEntity livingKiller && livingKiller.isAlive() && killerEnt != victim) {
            String kName = ko.killerName() != null ? ko.killerName() : livingKiller.getDisplayName().getString();
            String hpStr = String.format("%.1f", livingKiller.getHealth());
            victim.sendSystemMessage(Component.translatable("msg.breachable.killer_hp_left", kName, hpStr));
        }

        RegicideManager.onCombatantEliminated(level, victim.getUUID());
        ArmorPackManager.onPlayerEliminated(level, victim.getUUID());
        SiphonWhipManager.onCombatantEliminated(level, victim.getUUID());
        DeadeyeManager.onCombatantEliminated(victim.getUUID());
        BadCompositionManager.onCombatantEliminated(victim.getUUID());
        WendigoManager.onCombatantEliminated(victim.getUUID());
        DeadeyeHomingManager.onCombatantEliminated(victim.getUUID());
        BadDoctorManager.onCombatantEliminated(level, victim.getUUID());
        String kingCheckmateWinner = KingManager.onCombatantEliminated(level, victim, victim.getUUID(), victim.getGameProfile().getName(), victimTeam);
        if (kingCheckmateWinner != null) {
            endRound(level, kingCheckmateWinner, victimTeam.equals("ATK") ? "reason.breachable.atk_king_checkmate" : "reason.breachable.def_king_checkmate");
        } else {
            checkEliminationWin(level);
        }

        // If the round is still active, lock the dead player onto a living teammate's camera immediately
        if ((phase == Phase.PREP || phase == Phase.ACTION || phase == Phase.PLANTED)
                && Wave8Config.SPECTATE_LOCK_ENABLED.get()
                && (victimTeam.equals("ATK") || victimTeam.equals("DEF"))) {
            lockDeadPlayerToTeammate(level, victim, 0, true);
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (bossBar != null) bossBar.removePlayer(player);
        READY_IN_CHOOSING.remove(player.getUUID());
        if (PLAYER_KIT.remove(player.getUUID()) != null && matchLevel != null) {
            broadcastSync(matchLevel);
        }
        if (phase == Phase.CHOOSING && matchLevel != null) {
            checkAllReadyInChoosing(matchLevel);
        }
        if (ALIVE_THIS_ROUND.remove(player.getUUID()) && matchLevel != null) {
            dropDefuserIfCarried(matchLevel, player);
            checkEliminationWin(matchLevel);
        }
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (phase != Phase.LOBBY && isParticipating(player.getUUID())) {
            if (bossBar != null) bossBar.addPlayer(player);
            if (matchLevel != null) {
                sendRosterToPlayer(matchLevel, player);
                sendBombSiteMarkersToPlayer(matchLevel, player);
            }
        }
        TacticalInventoryManager.syncOnLogin(player);
    }

    /** Clears static match references on world exit so switching singleplayer worlds never reads stale ArenaData. */
    public static void onServerStopped(ServerStoppedEvent event) {
        matchLevel = null;
        phase = Phase.LOBBY;
        activeArenaName = "";
        roundNumber = 0;
        atkScore = 0;
        defScore = 0;
        phaseTicksRemaining = 0;
        if (bossBar != null) {
            bossBar.removeAllPlayers();
            bossBar.setVisible(false);
            bossBar = null;
        }
        PLAYER_TEAM.clear();
        PLAYER_KIT.clear();
        PLAYER_SPAWN_IDX.clear();
        ALIVE_THIS_ROUND.clear();
        ROUND_ANCHOR.clear();
        READY_IN_CHOOSING.clear();
        ROUND_ACTIVE_KIT.clear();
        REVEALED_TO_ATK.clear();
        REVEALED_TO_DEF.clear();
        BANNED_KITS.clear();
        BAN_VOTES.clear();
        SPECTATE_TARGET.clear();
        TacticalInventoryManager.clearAll();
        DEF_SITE_VOTES.clear();
        LOCKED_SITE_PAIRS.clear();
        activeSitePairName = "";
        bombsLocatedThisRound = false;
        BOT_TEAM.clear();
        BOT_NAME.clear();
        KingManager.clearAll();
        RegicideManager.clearAll();
        ArmorPackManager.clearRuntimeOnly();
        SiphonWhipManager.clearAll(null);
        OverclockRelayManager.clearAll(null);
        DeadeyeManager.clearAll(null);
        BadCompositionManager.clearAll(null);
        WendigoManager.clearAll(null);
        DeadeyeHomingManager.clearAll(null);
        BadDoctorManager.clearAll(null);
    }

    private static void releaseSpectateLock(ServerPlayer player) {
        SPECTATE_TARGET.remove(player.getUUID());
        if (player.getCamera() != player) {
            player.setCamera(player);
        }
    }

    private static void releaseAllSpectateLocks(@Nullable ServerLevel level) {
        SPECTATE_TARGET.clear();
        if (level == null) return;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.getCamera() != sp) {
                sp.setCamera(sp);
            }
        }
    }

    private static List<Entity> findLivingAllies(ServerLevel level, String side, UUID excludeUuid) {
        List<Entity> allies = new ArrayList<>();
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            UUID id = sp.getUUID();
            if (id.equals(excludeUuid)) continue;
            if (!ALIVE_THIS_ROUND.contains(id) || !sp.isAlive() || sp.isSpectator()) continue;
            if (!side.equals(getPlayerTeam(id))) continue;
            if (sp.serverLevel() != level) continue;
            allies.add(sp);
        }
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof SquadMinionEntity bot) || !bot.isAlive() || !bot.isMatchBot()) continue;
            UUID bid = bot.getUUID();
            if (bid.equals(excludeUuid) || !ALIVE_THIS_ROUND.contains(bid)) continue;
            if (!side.equals(BOT_TEAM.getOrDefault(bid, bot.getMatchSide()))) continue;
            allies.add(bot);
        }
        allies.sort(java.util.Comparator.comparing(e -> e.getUUID().toString()));
        return allies;
    }

    private static void lockDeadPlayerToTeammate(ServerLevel level, ServerPlayer deadPlayer, int stepDelta, boolean notify) {
        String side = getPlayerTeam(deadPlayer.getUUID());
        if (!side.equals("ATK") && !side.equals("DEF")) return;

        List<Entity> allies = findLivingAllies(level, side, deadPlayer.getUUID());
        if (allies.isEmpty()) {
            SPECTATE_TARGET.remove(deadPlayer.getUUID());
            return;
        }

        UUID curId = SPECTATE_TARGET.get(deadPlayer.getUUID());
        int idx = 0;
        if (curId != null) {
            for (int i = 0; i < allies.size(); i++) {
                if (allies.get(i).getUUID().equals(curId)) {
                    idx = i;
                    break;
                }
            }
        }
        if (stepDelta != 0) {
            idx = Math.floorMod(idx + stepDelta, allies.size());
        }

        Entity chosen = allies.get(idx);
        SPECTATE_TARGET.put(deadPlayer.getUUID(), chosen.getUUID());
        if (deadPlayer.getCamera() != chosen) {
            deadPlayer.setCamera(chosen);
        }

        if (notify) {
            String targetName = getCombatantName(level, chosen.getUUID());
            String kitName = ROUND_ACTIVE_KIT.getOrDefault(chosen.getUUID(), "");
            String label = kitName.isEmpty() ? targetName : (targetName + " (" + kitName + ")");
            deadPlayer.displayClientMessage(
                    Component.translatable("hud.breachable.spectating", label, (idx + 1), allies.size()),
                    true
            );
            if (stepDelta != 0) {
                deadPlayer.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5f, 1.35f);
            }
        }
    }

    private static void enforceSpectateLocks(ServerLevel level, long gameTime) {
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            UUID id = sp.getUUID();
            String side = getPlayerTeam(id);
            if (!side.equals("ATK") && !side.equals("DEF")) continue;
            if (ALIVE_THIS_ROUND.contains(id)) continue;
            if (!sp.isSpectator()) continue;

            List<Entity> allies = findLivingAllies(level, side, id);
            if (allies.isEmpty()) continue;

            UUID wantedId = SPECTATE_TARGET.get(id);
            Entity target = null;
            int targetIdx = 0;
            if (wantedId != null) {
                for (int i = 0; i < allies.size(); i++) {
                    if (allies.get(i).getUUID().equals(wantedId)) {
                        target = allies.get(i);
                        targetIdx = i;
                        break;
                    }
                }
            }
            boolean switched = false;
            if (target == null) {
                target = allies.get(0);
                targetIdx = 0;
                SPECTATE_TARGET.put(id, target.getUUID());
                switched = true;
            }

            if (sp.getCamera() != target) {
                sp.setCamera(target);
            }

            if (!Wave8Config.SPECTATOR_HUD_ENABLED.get() && (switched || gameTime % 20 == 0)) {
                String targetName = getCombatantName(level, target.getUUID());
                String kitName = ROUND_ACTIVE_KIT.getOrDefault(target.getUUID(), "");
                String label = kitName.isEmpty() ? targetName : (targetName + " (" + kitName + ")");
                sp.displayClientMessage(
                        Component.translatable("hud.breachable.spectating", label, (targetIdx + 1), allies.size()),
                        true
                );
            }
        }
    }

    /**
     * Resolves a completed Regicide Gambit Sacrifice (Wave 28a) with deterministic King & 1v1 rules:
     * - Target is King -> DEF Checkmate immediately (overrides 1v1 & active plant!).
     * - 1v1 & bomb NOT planted -> DRAW (round ends, scoreboard unchanged).
     * - 1v1 & bomb planted -> ATK wins.
     */
    public static void handleRegicideSacrifice(ServerLevel level, ServerPlayer regicide, net.minecraft.world.entity.LivingEntity target) {
        if (phase != Phase.PREP && phase != Phase.ACTION && phase != Phase.PLANTED) return;

        UUID regId = regicide.getUUID();
        UUID targetId = target.getUUID();
        String regTeam = getCombatantTeam(regId);
        String targetTeam = getCombatantTeam(targetId);
        String regName = regicide.getGameProfile().getName();
        String targetName = (target instanceof ServerPlayer tp)
                ? tp.getGameProfile().getName()
                : BOT_NAME.getOrDefault(targetId, target.getDisplayName().getString());

        boolean targetWasKing = KingManager.isActiveRoundKing(targetId, target);
        boolean regWasKing = KingManager.isActiveRoundKing(regId, regicide);
        long gameTime = level.getServer().getTickCount();
        Map<UUID, String> combinedTeams = buildCombinedTeamMap();

        // 1. Eliminate the locked target cleanly (player or match bot)
        if (target instanceof ServerPlayer tp) {
            if (ALIVE_THIS_ROUND.remove(targetId)) {
                DroneManager.stopPiloting(level, tp, null);
                RappelManager.stopRappel(level, tp, false);
                dropDefuserIfCarried(level, tp);
                TacticalInventoryManager.deactivateForPlayer(tp);
                tp.setHealth(tp.getMaxHealth());
                tp.removeAllEffects();
                MedSystemCompat.healPlayerFull(tp);
                tp.setGameMode(GameType.SPECTATOR);
                level.sendParticles(ParticleTypes.SMOKE, tp.getX(), tp.getY() + 1.0, tp.getZ(), 18, 0.3, 0.5, 0.3, 0.05);

                MatchStatsTracker.tagHitContext(targetId, "Regicide Gambit", false, false, gameTime);
                MatchStatsTracker.recordElimination(level, tp, level.damageSources().indirectMagic(regicide, regicide), combinedTeams, gameTime);
                KillfeedPayload.broadcastKill(level, regName, regTeam, targetName, targetTeam, "Regicide Gambit", false, false);
                broadcastChat(level, Component.translatable("msg.breachable.regicide.sacrifice_executed", regName, targetName));
            }
        } else if (target instanceof SquadMinionEntity bot) {
            ALIVE_THIS_ROUND.remove(targetId);
            if (bot.carriesDefuser()) {
                bot.setCarriesDefuser(false);
                bot.spawnAtLocation(new ItemStack(Breachable.DEFUSER_ITEM.get()));
                broadcastChat(level, Component.translatable("msg.breachable.defuser_dropped"));
            }
            level.sendParticles(ParticleTypes.SMOKE, bot.getX(), bot.getY() + 1.0, bot.getZ(), 18, 0.3, 0.5, 0.3, 0.05);
            MatchStatsTracker.tagHitContext(targetId, "Regicide Gambit", false, false, gameTime);
            MatchStatsTracker.recordEntityElimination(level, targetId, targetName, targetTeam, level.damageSources().indirectMagic(regicide, regicide), combinedTeams, gameTime);
            KillfeedPayload.broadcastKill(level, regName, regTeam, targetName, targetTeam, "Regicide Gambit", false, false);
            broadcastChat(level, Component.translatable("msg.breachable.regicide.sacrifice_executed", regName, targetName));
            bot.discard();
        }

        // 2. Eliminate Regicide cleanly (the Rook sacrifice)
        if (ALIVE_THIS_ROUND.remove(regId)) {
            DroneManager.stopPiloting(level, regicide, null);
            RappelManager.stopRappel(level, regicide, false);
            dropDefuserIfCarried(level, regicide);
            TacticalInventoryManager.deactivateForPlayer(regicide);
            regicide.setHealth(regicide.getMaxHealth());
            regicide.removeAllEffects();
            MedSystemCompat.healPlayerFull(regicide);
            regicide.setGameMode(GameType.SPECTATOR);
            level.sendParticles(ParticleTypes.SMOKE, regicide.getX(), regicide.getY() + 1.0, regicide.getZ(), 18, 0.3, 0.5, 0.3, 0.05);

            MatchStatsTracker.tagHitContext(regId, "Gambit Sacrifice", false, false, gameTime);
            MatchStatsTracker.recordElimination(level, regicide, level.damageSources().magic(), combinedTeams, gameTime);
            KillfeedPayload.broadcastKill(level, "", "", regName, regTeam, "Gambit Sacrifice", false, false);
        }

        RegicideManager.onCombatantEliminated(level, targetId);
        RegicideManager.onCombatantEliminated(level, regId);
        broadcastRoster(level);

        // 3. Deterministic Win / Checkmate / 1v1 Draw Rules
        if (targetWasKing && Wave8Config.KING_KIT_ENABLED.get() && Wave8Config.KING_CHECKMATE_ON_DEATH.get()) {
            // Checkmate ALWAYS takes priority over 1v1 draw and over a planted bomb!
            String checkmateWinner = KingManager.onCombatantEliminated(level, target, targetId, targetName, targetTeam);
            if (checkmateWinner == null) {
                checkmateWinner = "ATK".equals(targetTeam) ? "DEF" : "ATK";
            }
            String reasonKey = "ATK".equals(targetTeam)
                    ? "reason.breachable.regicide_checkmate"
                    : "reason.breachable.def_king_checkmate";
            endRound(level, checkmateWinner, reasonKey);
            return;
        }

        if (regWasKing && Wave8Config.KING_KIT_ENABLED.get() && Wave8Config.KING_CHECKMATE_ON_DEATH.get()) {
            String checkmateWinner = KingManager.onCombatantEliminated(level, regicide, regId, regName, regTeam);
            if (checkmateWinner == null) {
                checkmateWinner = "ATK".equals(regTeam) ? "DEF" : "ATK";
            }
            endRound(level, checkmateWinner, "ATK".equals(regTeam)
                    ? "reason.breachable.atk_king_checkmate"
                    : "reason.breachable.def_king_checkmate");
            return;
        }

        int totalAtk = countTeam(level, "ATK");
        int totalDef = countTeam(level, "DEF");
        if (totalAtk > 0 && totalDef > 0) {
            int atkAlive = 0;
            int defAlive = 0;
            for (UUID id : ALIVE_THIS_ROUND) {
                String t = getCombatantTeam(id);
                if ("ATK".equals(t)) atkAlive++;
                else if ("DEF".equals(t)) defAlive++;
            }

            if (atkAlive == 0 && defAlive == 0) {
                // Exact 1v1 mutual sacrifice!
                if (phase == Phase.PLANTED) {
                    endRound(level, "ATK", "reason.breachable.regicide_1v1_planted");
                } else {
                    endRound(level, "DRAW", "reason.breachable.regicide_1v1_draw");
                }
                return;
            } else if (defAlive == 0) {
                endRound(level, "ATK", "reason.breachable.def_eliminated");
                return;
            } else if (atkAlive == 0 && phase != Phase.PLANTED) {
                endRound(level, "DEF", "reason.breachable.atk_eliminated");
                return;
            }
        }

        // Round continues — lock eliminated player(s) onto living teammates if spectate lock is enabled
        if ((phase == Phase.PREP || phase == Phase.ACTION || phase == Phase.PLANTED)
                && Wave8Config.SPECTATE_LOCK_ENABLED.get()) {
            if ("ATK".equals(regTeam) || "DEF".equals(regTeam)) {
                lockDeadPlayerToTeammate(level, regicide, 0, true);
            }
            if (target instanceof ServerPlayer tp && ("ATK".equals(targetTeam) || "DEF".equals(targetTeam))) {
                lockDeadPlayerToTeammate(level, tp, 0, true);
            }
        }
    }

    private static void checkEliminationWin(ServerLevel level) {
        if (phase != Phase.ACTION && phase != Phase.PLANTED && phase != Phase.PREP) return;

        int atkAlive = 0;
        int defAlive = 0;
        for (UUID id : ALIVE_THIS_ROUND) {
            String t = getCombatantTeam(id);
            if ("ATK".equals(t)) atkAlive++;
            else if ("DEF".equals(t)) defAlive++;
        }

        // Solo test mode: do not end immediately if only one team has players
        int totalAtk = countTeam(level, "ATK");
        int totalDef = countTeam(level, "DEF");
        if (totalAtk == 0 || totalDef == 0) return;

        if (defAlive == 0) {
            endRound(level, "ATK", "reason.breachable.def_eliminated");
        } else if (atkAlive == 0 && phase != Phase.PLANTED) {
            // Defenders still have to disarm a planted defuser even if all attackers are dead
            endRound(level, "DEF", "reason.breachable.atk_eliminated");
        }
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private static ArenaData.ArenaConfig getOrEnsureArena(ArenaData data) {
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) {
            arena = data.getOrCreateArena("arena_1");
            data.selectArena(arena.name);
        }
        return arena;
    }

    public static String addNamedSpawn(ServerLevel level, ServerPlayer player, boolean atk, String rawName) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = getOrEnsureArena(data);
        List<ArenaData.SpawnPoint> list = atk ? arena.atkSpawns : arena.defSpawns;
        String label = rawName.trim().isEmpty()
                ? ((atk ? "ATK-" : "DEF-") + (list.size() + 1))
                : ArenaData.sanitizeId(rawName);
        list.add(captureSpawn(label, player));
        data.markDirty();
        broadcastSync(level);
        return label;
    }

    @Nullable
    public static String renameNamedSpawn(ServerLevel level, boolean atk, int zeroBasedIdx, String rawNewName) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return null;
        String res = data.renameSpawn(arena, atk, zeroBasedIdx, rawNewName);
        if (res != null) broadcastSync(level);
        return res;
    }

    public static ArenaData.PlantSite addNamedSite(ServerLevel level, ServerPlayer player, String rawName, @Nullable Double customRadius) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = getOrEnsureArena(data);
        String defaultName = arena.plantSites.isEmpty() ? "A" : (arena.plantSites.size() == 1 ? "B" : ("Site-" + (arena.plantSites.size() + 1)));
        String siteName = (rawName == null || rawName.trim().isEmpty()) ? defaultName : ArenaData.sanitizeId(rawName);
        double radius = customRadius != null
                ? Mth.clamp(customRadius, 0.5, 512.0)
                : BreachConfig.MATCH_DEFAULT_SITE_RADIUS.get();
        arena.plantSites.removeIf(s -> s.name().equalsIgnoreCase(siteName));
        ArenaData.PlantSite created = new ArenaData.PlantSite(siteName, player.blockPosition(), radius);
        arena.plantSites.add(created);
        if (arena.sitePairs.isEmpty()) {
            arena.siteSystemMode = "LEGACY";
        }
        data.markDirty();
        broadcastSync(level);
        sendArenaMapToPlayer(level, player, "AUTO", null, getPlayerTeam(player.getUUID()));
        return created;
    }

    @Nullable
    public static String deleteSiteByNameOrNumber(ServerLevel level, String rawTarget) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return null;
        String target = rawTarget == null ? "" : rawTarget.trim();
        String removed = data.deleteSiteByName(arena, target);
        if (removed == null) {
            try {
                int oneBased = Integer.parseInt(target);
                removed = data.deleteSite(arena, oneBased - 1);
            } catch (NumberFormatException ignored) {}
        }
        if (removed != null) {
            broadcastSync(level);
        }
        return removed;
    }

    public static int clearAllSites(ServerLevel level) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null || arena.plantSites.isEmpty()) return 0;
        int count = arena.plantSites.size();
        arena.plantSites.clear();
        data.markDirty();
        broadcastSync(level);
        return count;
    }

    @Nullable
    public static String renameKitGlobal(ServerLevel level, String oldName, String rawNewName) {
        ArenaData data = ArenaData.get(level);
        String renamed = data.renameKit(oldName, rawNewName);
        if (renamed != null) {
            for (Map.Entry<UUID, String> e : PLAYER_KIT.entrySet()) {
                if (e.getValue().equals(oldName)) e.setValue(renamed);
            }
            broadcastSync(level);
        }
        return renamed;
    }

    private static ArenaData.SpawnPoint captureSpawn(String name, ServerPlayer player) {
        return new ArenaData.SpawnPoint(name, player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
    }

    private static void applyPlayerRoundKit(
            ArenaData data,
            ServerPlayer player,
            String side,
            @Nullable Set<String> usedTeamKits
    ) {
        String selected = PLAYER_KIT.get(player.getUUID());
        ArenaData.KitDefinition kit = selected != null ? data.getKits().get(selected) : null;
        if (kit != null && (!kit.allowedFor(side) || BANNED_KITS.contains(kit.name))) {
            kit = null;
        }
        if (kit == null) {
            // First try an unclaimed kit matching this team so unique-character rules stay intact
            for (ArenaData.KitDefinition candidate : data.getKits().values()) {
                if (!candidate.allowedFor(side) || BANNED_KITS.contains(candidate.name)) continue;
                if (usedTeamKits != null && usedTeamKits.contains(candidate.name)) continue;
                kit = candidate;
                if (usedTeamKits != null) usedTeamKits.add(candidate.name);
                break;
            }
        }
        if (kit == null) {
            // Last-resort fallback when there are more players than defined kits
            for (ArenaData.KitDefinition candidate : data.getKits().values()) {
                if (candidate.allowedFor(side) && !BANNED_KITS.contains(candidate.name)) {
                    kit = candidate;
                    break;
                }
            }
        }
        if (kit != null) {
            WeaponModManager.applyCustomizedKit(player, kit);
            ROUND_ACTIVE_KIT.put(player.getUUID(), kit.name);
        } else {
            ROUND_ACTIVE_KIT.remove(player.getUUID());
        }
    }

    // =========================================================================
    // TOP ROSTER INTEL & VISUAL KIT EDITOR
    // =========================================================================

    /**
     * Reveals a scanned enemy player's kit name on the scanner team's top roster HUD for the rest of the round.
     * Triggered by Recon Drones, Sticky Cams, Skopos Twin-Shell cameras, and the Tactical Target Scanner.
     */
    public static void onEnemyScanned(ServerLevel level, ServerPlayer scanner, UUID targetUuid) {
        if (scanner.getUUID().equals(targetUuid)) return;
        // Record 5-second Siphon Breacher wall-latch window on every team intel mark (Drone, Lion, Jackal, Scanner — both Match & Freeplay!)
        SiphonWhipManager.recordIntelMark(level, scanner.getUUID(), getPlayerTeam(scanner.getUUID()), targetUuid);
        if (phase != Phase.PREP && phase != Phase.ACTION && phase != Phase.PLANTED) return;

        String scannerTeam = getPlayerTeam(scanner.getUUID());
        String targetTeam = getCombatantTeam(targetUuid);
        if (!scannerTeam.equals("ATK") && !scannerTeam.equals("DEF")) return;
        if (!targetTeam.equals("ATK") && !targetTeam.equals("DEF")) return;
        if (scannerTeam.equals(targetTeam)) return;

        Set<UUID> revealedSet = scannerTeam.equals("ATK") ? REVEALED_TO_ATK : REVEALED_TO_DEF;
        if (!revealedSet.add(targetUuid)) return;

        String targetName = getCombatantName(level, targetUuid);
        String kitName = ROUND_ACTIVE_KIT.getOrDefault(targetUuid, PLAYER_KIT.getOrDefault(targetUuid, "?"));

        Component intelMsg = Component.translatable("msg.breachable.roster_identified", targetName, kitName);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (scannerTeam.equals(PLAYER_TEAM.get(sp.getUUID()))) {
                sp.sendSystemMessage(intelMsg);
                sp.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1.65f);
            }
        }
        broadcastRoster(level);
    }

    public static void broadcastRoster(ServerLevel level) {
        if (phase == Phase.LOBBY) {
            MatchRosterPayload hide = MatchRosterPayload.hide();
            for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
                PacketDistributor.sendToPlayer(sp, hide);
            }
            return;
        }
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            sendRosterToPlayer(level, sp);
        }
    }

    public static void sendRosterToPlayer(ServerLevel level, ServerPlayer viewer) {
        if (phase == Phase.LOBBY || !isParticipating(viewer.getUUID())) {
            PacketDistributor.sendToPlayer(viewer, MatchRosterPayload.hide());
            return;
        }

        String viewerTeam = getPlayerTeam(viewer.getUUID());
        boolean revealAll = (phase == Phase.ROUND_END || phase == Phase.MATCH_END || viewerTeam.equals("SPEC"));
        boolean choosing = (phase == Phase.CHOOSING || phase == Phase.BANNING || phase == Phase.MAP_SELECT);

        List<MatchRosterPayload.Slot> atkSlots = new ArrayList<>();
        List<MatchRosterPayload.Slot> defSlots = new ArrayList<>();

        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            UUID uid = sp.getUUID();
            String side = getPlayerTeam(uid);
            if (!side.equals("ATK") && !side.equals("DEF")) continue;

            boolean alive = choosing || ALIVE_THIS_ROUND.contains(uid);
            boolean sameTeam = side.equals(viewerTeam);
            boolean scannedByViewerTeam = viewerTeam.equals("ATK")
                    ? REVEALED_TO_ATK.contains(uid)
                    : (viewerTeam.equals("DEF") && REVEALED_TO_DEF.contains(uid));

            boolean revealed = revealAll || sameTeam || !alive || scannedByViewerTeam;
            String rawKit = ROUND_ACTIVE_KIT.getOrDefault(uid, PLAYER_KIT.getOrDefault(uid, ""));
            // Never leak unrevealed enemy kit names over the network
            String safeKit = revealed ? rawKit : "";

            MatchRosterPayload.Slot slot = new MatchRosterPayload.Slot(
                    sp.getGameProfile().getName(),
                    safeKit,
                    revealed,
                    alive,
                    uid.equals(viewer.getUUID())
            );
            if (side.equals("ATK")) atkSlots.add(slot);
            else defSlots.add(slot);
        }

        // Append Match Bots to the top tactical roster HUD (unrevealed '?' until scanned or eliminated!)
        for (Map.Entry<UUID, String> be : BOT_TEAM.entrySet()) {
            UUID bid = be.getKey();
            String side = be.getValue();
            if (!side.equals("ATK") && !side.equals("DEF")) continue;

            boolean alive = choosing || ALIVE_THIS_ROUND.contains(bid);
            boolean sameTeam = side.equals(viewerTeam);
            boolean scannedByViewerTeam = viewerTeam.equals("ATK")
                    ? REVEALED_TO_ATK.contains(bid)
                    : (viewerTeam.equals("DEF") && REVEALED_TO_DEF.contains(bid));

            boolean revealed = revealAll || sameTeam || !alive || scannedByViewerTeam;
            String rawKit = ROUND_ACTIVE_KIT.getOrDefault(bid, "");
            String safeKit = revealed ? rawKit : "";

            MatchRosterPayload.Slot slot = new MatchRosterPayload.Slot(
                    BOT_NAME.getOrDefault(bid, "Bot"),
                    safeKit,
                    revealed,
                    alive,
                    false
            );
            if (side.equals("ATK")) atkSlots.add(slot);
            else defSlots.add(slot);
        }

        PacketDistributor.sendToPlayer(viewer, new MatchRosterPayload(
                true,
                phase.name(),
                atkScore,
                defScore,
                viewerTeam,
                atkSlots,
                defSlots
        ));
    }

    /** Opens the interactive 41-slot visual Kit Editor container screen for an admin. */
    public static void openKitEditor(ServerLevel level, ServerPlayer player, String rawKitName) {
        if (!player.hasPermissions(2)) {
            player.displayClientMessage(Component.translatable("msg.breachable.admin_only"), true);
            return;
        }
        ArenaData data = ArenaData.get(level);
        String name = rawKitName.trim().isEmpty()
                ? ("kit_" + (data.getKits().size() + 1))
                : rawKitName.trim();

        ArenaData.KitDefinition existing = data.getKits().get(name);
        String finalName = existing != null ? existing.name : ArenaData.sanitizeId(name);
        String team = existing != null ? existing.team : "ANY";
        String desc = existing != null ? existing.description : "";

        SimpleContainer container = new SimpleContainer(KitEditorMenu.KIT_SLOT_COUNT);
        if (existing != null) {
            existing.populateContainer(container, player.registryAccess());
        }

        player.openMenu(
                new SimpleMenuProvider(
                        (windowId, inv, p) -> new KitEditorMenu(windowId, inv, container, finalName, team, desc),
                        Component.literal(finalName)
                ),
                buf -> {
                    buf.writeUtf(finalName, 48);
                    buf.writeUtf(team, 16);
                    buf.writeUtf(desc, 180);
                }
        );
    }

    /** Handles Save / Import / Clear / Load / Back actions sent from KitEditorScreen. */
    public static void handleKitEditorAction(ServerPlayer player, KitEditorActionPayload payload) {
        if (!player.hasPermissions(2)) return;
        if (!(player.containerMenu instanceof KitEditorMenu menu)) return;

        ServerLevel level = player.serverLevel();
        String act = payload.action();

        switch (act) {
            case "SAVE" -> {
                ArenaData data = ArenaData.get(level);
                String oldName = menu.getOriginalKitName();
                String newName = ArenaData.sanitizeId(payload.kitName().isEmpty() ? oldName : payload.kitName());
                String team = ArenaData.KitDefinition.normalizeTeam(payload.team());
                String desc = ArenaData.KitDefinition.sanitizeDescription(payload.description());

                ArenaData.KitDefinition updated = ArenaData.KitDefinition.captureFromContainer(
                        newName,
                        team,
                        desc,
                        menu.getKitContainer(),
                        player.registryAccess()
                );

                if (!data.replaceKitPreservingOrder(oldName, updated)) {
                    player.displayClientMessage(Component.translatable("msg.breachable.kit_rename_failed"), true);
                    player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.7f, 0.6f);
                    return;
                }

                if (!oldName.equals(newName)) {
                    for (Map.Entry<UUID, String> e : PLAYER_KIT.entrySet()) {
                        if (e.getValue().equals(oldName)) e.setValue(newName);
                    }
                    menu.setOriginalKitName(newName);
                }

                player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8f, 1.4f);
                player.displayClientMessage(Component.translatable("msg.breachable.kit_saved", newName, team), true);
                broadcastSync(level);
            }
            case "IMPORT_INV" -> {
                menu.importFromPlayer(player);
                player.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.7f, 1.25f);
            }
            case "CLEAR" -> {
                menu.clearKitSlots();
                player.playNotifySound(SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6f, 0.85f);
            }
            case "LOAD_INV" -> {
                menu.exportToPlayer(player);
                giveMatchTabletIfMissing(player);
                syncPlayerInventory(player);
                player.playNotifySound(SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.PLAYERS, 0.7f, 1.25f);
            }
            case "BACK" -> {
                player.closeContainer();
                openMenuForPlayer(level, player);
            }
            default -> {}
        }
    }

    private static String getKitOwnerOnTeam(ServerLevel level, String side, String kitName, @Nullable UUID excludePlayer) {
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (excludePlayer != null && excludePlayer.equals(sp.getUUID())) continue;
            if (!side.equals(PLAYER_TEAM.get(sp.getUUID()))) continue;
            if (kitName.equals(PLAYER_KIT.get(sp.getUUID()))) {
                return sp.getGameProfile().getName();
            }
        }
        return "";
    }

    public static void sendArenaMapToPlayer(
            ServerLevel level,
            ServerPlayer player,
            String requestedMode,
            @Nullable Integer requestedSliceY,
            String viewerTeam
    ) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = (!activeArenaName.isEmpty() && phase != Phase.LOBBY)
                ? data.getArenas().get(activeArenaName)
                : data.getSelectedArena();
        ArenaMapPayload mapPayload = ArenaMapGenerator.generate(
                level,
                arena,
                player,
                requestedMode,
                requestedSliceY,
                viewerTeam
        );
        PacketDistributor.sendToPlayer(player, mapPayload);
    }

    public static void assignPlayerTeam(ServerLevel level, ServerPlayer player, String side) {
        PLAYER_TEAM.put(player.getUUID(), side);
        MatchStatsTracker.syncPlayerTeam(player, side);
        ensureScoreboardTeams(level.getServer());
        ServerScoreboard sb = level.getServer().getScoreboard();
        String name = player.getScoreboardName();

        PlayerTeam cur = sb.getPlayersTeam(name);
        if (cur != null && (cur.getName().equals(TEAM_ATK) || cur.getName().equals(TEAM_DEF))) {
            sb.removePlayerFromTeam(name, cur);
        }
        if (side.equals("ATK")) {
            PlayerTeam t = sb.getPlayerTeam(TEAM_ATK);
            if (t != null) sb.addPlayerToTeam(name, t);
        } else if (side.equals("DEF")) {
            PlayerTeam t = sb.getPlayerTeam(TEAM_DEF);
            if (t != null) sb.addPlayerToTeam(name, t);
        }
    }

    private static void ensureScoreboardTeams(MinecraftServer server) {
        ServerScoreboard sb = server.getScoreboard();
        boolean friendlyFire = BreachConfig.MATCH_FRIENDLY_FIRE.get();
        Team.Visibility tagVis = (phase != Phase.LOBBY)
                ? Team.Visibility.HIDE_FOR_OTHER_TEAMS
                : Team.Visibility.ALWAYS;

        PlayerTeam atk = sb.getPlayerTeam(TEAM_ATK);
        if (atk == null) {
            atk = sb.addPlayerTeam(TEAM_ATK);
            atk.setDisplayName(Component.literal("ATK"));
            atk.setColor(ChatFormatting.GOLD);
            atk.setSeeFriendlyInvisibles(true);
        }
        atk.setAllowFriendlyFire(friendlyFire);
        atk.setNameTagVisibility(tagVis);

        PlayerTeam def = sb.getPlayerTeam(TEAM_DEF);
        if (def == null) {
            def = sb.addPlayerTeam(TEAM_DEF);
            def.setDisplayName(Component.literal("DEF"));
            def.setColor(ChatFormatting.AQUA);
            def.setSeeFriendlyInvisibles(true);
        }
        def.setAllowFriendlyFire(friendlyFire);
        def.setNameTagVisibility(tagVis);
    }

    private static void setTeamNameTagVisibility(MinecraftServer server, Team.Visibility visibility) {
        ServerScoreboard sb = server.getScoreboard();
        PlayerTeam atk = sb.getPlayerTeam(TEAM_ATK);
        if (atk != null) atk.setNameTagVisibility(visibility);
        PlayerTeam def = sb.getPlayerTeam(TEAM_DEF);
        if (def != null) def.setNameTagVisibility(visibility);
    }

    private static void ensureBossBar(ServerLevel level) {
        if (bossBar == null) {
            bossBar = new ServerBossEvent(
                    Component.literal("Breachable"),
                    BossEvent.BossBarColor.BLUE,
                    BossEvent.BossBarOverlay.PROGRESS
            );
        }
        bossBar.setVisible(true);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (isParticipating(sp.getUUID())) bossBar.addPlayer(sp);
            else bossBar.removePlayer(sp);
        }
    }

    private static void updateBossBar(ServerLevel level) {
        if (bossBar == null) return;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (isParticipating(sp.getUUID())) bossBar.addPlayer(sp);
            else bossBar.removePlayer(sp);
        }

        int secs = Math.max(0, phaseTicksRemaining / 20);
        String timeStr = String.format("%02d:%02d", secs / 60, secs % 60);
        Component label = switch (phase) {
            case MAP_SELECT -> Component.translatable("bossbar.breachable.map_select", timeStr, atkScore, defScore);
            case BANNING -> Component.translatable("bossbar.breachable.banning", timeStr, atkScore, defScore);
            case CHOOSING -> Component.translatable("bossbar.breachable.choosing", timeStr, atkScore, defScore, roundNumber);
            case PREP -> Component.translatable("bossbar.breachable.prep", timeStr, atkScore, defScore, roundNumber);
            case ACTION -> Component.translatable("bossbar.breachable.action", timeStr, atkScore, defScore, roundNumber);
            case PLANTED -> Component.translatable("bossbar.breachable.planted", plantedSiteName, timeStr, atkScore, defScore);
            case ROUND_END -> Component.translatable("bossbar.breachable.round_end", timeStr, atkScore, defScore);
            case MATCH_END -> Component.translatable("bossbar.breachable.match_end", atkScore, defScore);
            default -> Component.literal("Breachable");
        };

        BossEvent.BossBarColor col = switch (phase) {
            case MAP_SELECT -> BossEvent.BossBarColor.YELLOW;
            case BANNING -> BossEvent.BossBarColor.PURPLE;
            case CHOOSING -> BossEvent.BossBarColor.WHITE;
            case PREP -> BossEvent.BossBarColor.YELLOW;
            case PLANTED -> BossEvent.BossBarColor.RED;
            case ROUND_END, MATCH_END -> BossEvent.BossBarColor.GREEN;
            default -> BossEvent.BossBarColor.BLUE;
        };

        bossBar.setName(label);
        bossBar.setColor(col);
        bossBar.setProgress(Mth.clamp(phaseTicksRemaining / (float) Math.max(1, phaseTotalTicks), 0.0f, 1.0f));
    }

    /**
     * Resets the player cleanly for the next round without PlayerList.respawn(),
     * avoiding ghost items and invisible-player entity-tracker desyncs.
     */
    private static void resetPlayerForRound(ServerLevel level, ServerPlayer player) {
        DroneManager.stopPiloting(level, player, null);
        RappelManager.stopRappel(level, player, false);
        releaseSpectateLock(player);
        player.stopRiding();
        player.stopUsingItem();
        if (player.containerMenu != player.inventoryMenu) {
            player.closeContainer();
        }
        player.setNoGravity(false);
        player.setInvisible(false);
        player.removeAllEffects();
        player.setRemainingFireTicks(0);
        player.fallDistance = 0.0f;
        player.setAbsorptionAmount(0.0f);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0f);
        MedSystemCompat.healPlayerFull(player);
        SanityManager.resetPlayer(player);
    }

    /**
     * Forces Survival mode and explicitly syncs game mode + abilities to the client
     * to prevent hybrid states (e.g. creative instant-break without flight).
     */
    private static void enforceSurvivalMode(ServerPlayer player) {
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().mayfly = false;
        player.getAbilities().flying = false;
        player.getAbilities().instabuild = false;
        player.getAbilities().invulnerable = false;
        player.getAbilities().mayBuild = true;
        player.onUpdateAbilities();
        player.connection.send(new ClientboundGameEventPacket(
                ClientboundGameEventPacket.CHANGE_GAME_MODE,
                (float) GameType.SURVIVAL.getId()
        ));
    }

    private static void syncPlayerInventory(ServerPlayer player) {
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastFullState();
        if (player.containerMenu != player.inventoryMenu) {
            player.containerMenu.broadcastFullState();
        }
    }

    private static void teleportToSpawn(ServerLevel level, ServerPlayer player, ArenaData.SpawnPoint sp) {
        player.teleportTo(level, sp.x(), sp.y(), sp.z(), sp.yaw(), sp.pitch());
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;
    }

    private static void giveMatchTabletIfMissing(ServerPlayer player) {
        if (!hasItem(player, MatchTabletItem.class)) {
            player.getInventory().add(new ItemStack(Breachable.MATCH_TABLET_ITEM.get()));
        }
    }

    private static boolean hasItem(ServerPlayer player, Class<?> itemClass) {
        for (ItemStack st : player.getInventory().items) {
            if (!st.isEmpty() && itemClass.isInstance(st.getItem())) return true;
        }
        ItemStack off = player.getOffhandItem();
        return !off.isEmpty() && itemClass.isInstance(off.getItem());
    }

    private static void dropDefuserIfCarried(ServerLevel level, ServerPlayer player) {
        boolean announced = false;
        for (int i = 0; i < player.getInventory().items.size(); i++) {
            ItemStack st = player.getInventory().items.get(i);
            if (!st.isEmpty() && st.getItem() instanceof DefuserItem) {
                player.getInventory().items.set(i, ItemStack.EMPTY);
                ItemEntity dropped = new ItemEntity(level, player.getX(), player.getY() + 0.3, player.getZ(), st.copy());
                dropped.setGlowingTag(true);
                level.addFreshEntity(dropped);
                if (!announced) {
                    broadcastChat(level, Component.translatable("msg.breachable.defuser_dropped"));
                    announced = true;
                }
            }
        }
        for (int i = 0; i < player.getInventory().offhand.size(); i++) {
            ItemStack st = player.getInventory().offhand.get(i);
            if (!st.isEmpty() && st.getItem() instanceof DefuserItem) {
                player.getInventory().offhand.set(i, ItemStack.EMPTY);
                ItemEntity dropped = new ItemEntity(level, player.getX(), player.getY() + 0.3, player.getZ(), st.copy());
                dropped.setGlowingTag(true);
                level.addFreshEntity(dropped);
                if (!announced) {
                    broadcastChat(level, Component.translatable("msg.breachable.defuser_dropped"));
                    announced = true;
                }
            }
        }
    }

    private static List<String> buildDefSiteVoteSummary(ServerLevel level, @Nullable ArenaData.ArenaConfig arena) {
        if (arena == null || arena.sitePairs.isEmpty()) return List.of();
        Map<String, Integer> counts = new HashMap<>();
        for (Map.Entry<UUID, String> e : DEF_SITE_VOTES.entrySet()) {
            if (!"DEF".equals(PLAYER_TEAM.get(e.getKey()))) continue;
            if (level.getServer().getPlayerList().getPlayer(e.getKey()) == null) continue;
            counts.merge(e.getValue(), 1, Integer::sum);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            out.add(e.getKey() + ":" + e.getValue());
        }
        return out;
    }

    @Nullable
    private static ArenaData.SitePair resolveVotedSitePair(ServerLevel level, ArenaData.ArenaConfig arena) {
        List<ArenaData.SitePair> playable = arena.getPlayableSitePairs();
        if (playable.isEmpty()) return null;

        List<ArenaData.SitePair> unlocked = new ArrayList<>();
        for (ArenaData.SitePair p : playable) {
            if (!LOCKED_SITE_PAIRS.contains(p.name)) unlocked.add(p);
        }
        if (unlocked.isEmpty()) {
            LOCKED_SITE_PAIRS.clear();
            unlocked.addAll(playable);
        }

        Map<String, Integer> votes = new HashMap<>();
        for (Map.Entry<UUID, String> e : DEF_SITE_VOTES.entrySet()) {
            if (!"DEF".equals(PLAYER_TEAM.get(e.getKey()))) continue;
            if (level.getServer().getPlayerList().getPlayer(e.getKey()) == null) continue;
            String pname = e.getValue();
            if (!LOCKED_SITE_PAIRS.contains(pname)) {
                votes.merge(pname, 1, Integer::sum);
            }
        }

        int bestCount = -1;
        List<ArenaData.SitePair> tied = new ArrayList<>();
        for (ArenaData.SitePair p : unlocked) {
            int c = votes.getOrDefault(p.name, 0);
            if (c > bestCount) {
                bestCount = c;
                tied.clear();
                tied.add(p);
            } else if (c == bestCount) {
                tied.add(p);
            }
        }
        if (tied.isEmpty()) return unlocked.get(0);
        return tied.get(BOT_RNG.nextInt(tied.size()));
    }

    @Nullable
    public static String setArenaSiteSystemMode(ServerLevel level, String rawMode) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return null;
        String normalized = ArenaData.ArenaConfig.normalizeSiteSystemMode(rawMode);
        arena.siteSystemMode = normalized;
        data.markDirty();
        if (phase == Phase.LOBBY) {
            DEF_SITE_VOTES.clear();
            LOCKED_SITE_PAIRS.clear();
            activeSitePairName = "";
        }
        broadcastSync(level);
        return normalized;
    }

    @Nullable
    public static ArenaData.SitePair createOrGetSitePair(ServerLevel level, String rawName) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return null;
        String clean = ArenaData.sanitizeId(rawName == null || rawName.isBlank()
                ? ("SitePair_" + (arena.sitePairs.size() + 1)) : rawName);
        ArenaData.SitePair existing = arena.findSitePair(clean);
        if (existing != null) return existing;
        ArenaData.SitePair created = new ArenaData.SitePair(clean);
        arena.sitePairs.add(created);
        if (arena.plantSites.isEmpty()) {
            arena.siteSystemMode = "PAIRS";
        }
        data.markDirty();
        return created;
    }

    @Nullable
    public static ArenaData.SitePair setSitePairBomb(
            ServerLevel level, ServerPlayer player, String pairName, boolean isA, @Nullable Double customRadius
    ) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return null;
        ArenaData.SitePair pair = createOrGetSitePair(level, pairName);
        if (pair == null) return null;
        double r = customRadius != null ? Math.max(1.5, customRadius) : BreachConfig.MATCH_DEFAULT_SITE_RADIUS.get();
        ArenaData.PlantSite ps = new ArenaData.PlantSite(pair.name + (isA ? " [A]" : " [B]"), player.blockPosition(), r);
        if (isA) pair.siteA = ps;
        else pair.siteB = ps;
        data.markDirty();
        return pair;
    }

    @Nullable
    public static ArenaData.SitePair addSitePairDefSpawn(ServerLevel level, ServerPlayer player, String pairName) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return null;
        ArenaData.SitePair pair = createOrGetSitePair(level, pairName);
        if (pair == null) return null;
        String lbl = pair.name + "_DEF" + (pair.defSpawns.size() + 1);
        pair.defSpawns.add(captureSpawn(lbl, player));
        data.markDirty();
        return pair;
    }

    public static int clearSitePairDefSpawns(ServerLevel level, String pairName) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return 0;
        ArenaData.SitePair pair = arena.findSitePair(pairName);
        if (pair == null) return 0;
        int n = pair.defSpawns.size();
        pair.defSpawns.clear();
        data.markDirty();
        return n;
    }

    /**
     * Adds an Arena Default Cam by raycasting up to 16 blocks along the admin's crosshair
     * onto any wall/ceiling block (falling back to the player's eye position if aiming at open air).
     */
    @Nullable
    public static ArenaData.DefaultCam addDefaultCamFromLook(ServerLevel level, ServerPlayer player, @Nullable String rawName) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return null;

        String camName = (rawName == null || rawName.isBlank())
                ? ("CAM-" + (arena.defaultCams.size() + 1))
                : ArenaData.sanitizeId(rawName);

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();
        BlockHitResult clip = level.clip(new ClipContext(
                eye, eye.add(look.scale(16.0)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
        ));

        BlockPos attachBlock;
        Direction face;
        double cx, cy, cz;
        float yaw, pitch;

        if (clip.getType() == HitResult.Type.BLOCK) {
            attachBlock = clip.getBlockPos();
            face = clip.getDirection();
            Vec3 hitLoc = clip.getLocation();
            Vec3 offset = Vec3.atLowerCornerOf(face.getNormal()).scale(0.16);
            cx = hitLoc.x + offset.x;
            cy = hitLoc.y + offset.y - 0.12;
            cz = hitLoc.z + offset.z;
            yaw = face.getAxis().isHorizontal() ? face.toYRot() : ((player.getYRot() + 180.0f) % 360.0f);
            pitch = face == Direction.DOWN ? 32.0f : (face == Direction.UP ? -20.0f : 12.0f);
        } else {
            attachBlock = player.blockPosition().above();
            face = Direction.DOWN;
            cx = eye.x;
            cy = eye.y;
            cz = eye.z;
            yaw = player.getYRot();
            pitch = 18.0f;
        }

        arena.defaultCams.removeIf(c -> c.name().equalsIgnoreCase(camName));
        removePreviewDefaultCamByName(level, camName);
        ArenaData.DefaultCam created = new ArenaData.DefaultCam(camName, attachBlock, face, cx, cy, cz, yaw, pitch);
        arena.defaultCams.add(created);
        data.markDirty();

        if (Wave8Config.DEFAULT_CAM_PREVIEW_ON_ADD.get()) {
            spawnSingleDefaultCam(level, created);
        }
        return created;
    }

    @Nullable
    public static String deleteDefaultCamByNameOrNumber(ServerLevel level, String target) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null || arena.defaultCams.isEmpty()) return null;

        String trimmed = target == null ? "" : target.trim();
        for (int i = 0; i < arena.defaultCams.size(); i++) {
            if (arena.defaultCams.get(i).name().equalsIgnoreCase(trimmed)) {
                String removed = arena.defaultCams.remove(i).name();
                data.markDirty();
                removePreviewDefaultCamByName(level, removed);
                return removed;
            }
        }
        try {
            int idx = Integer.parseInt(trimmed);
            int resolved = (idx >= 0 && idx < arena.defaultCams.size()) ? idx : (idx - 1);
            if (resolved >= 0 && resolved < arena.defaultCams.size()) {
                String removed = arena.defaultCams.remove(resolved).name();
                data.markDirty();
                removePreviewDefaultCamByName(level, removed);
                return removed;
            }
        } catch (NumberFormatException ignored) {}
        return null;
    }

    public static int clearDefaultCams(ServerLevel level) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null || arena.defaultCams.isEmpty()) return 0;
        int n = arena.defaultCams.size();
        arena.defaultCams.clear();
        data.markDirty();
        removeAllDefaultCamEntities(level);
        return n;
    }

    public static void spawnArenaDefaultCams(ServerLevel level, ArenaData.ArenaConfig arena) {
        removeAllDefaultCamEntities(level);
        if (arena == null || arena.defaultCams.isEmpty()) return;
        for (ArenaData.DefaultCam cam : arena.defaultCams) {
            spawnSingleDefaultCam(level, cam);
        }
    }

    private static void removeAllDefaultCamEntities(ServerLevel level) {
        for (Entity e : getAllEntitiesCopy(level)) {
            if (e instanceof StickyCamEntity sc && sc.isDefaultCam()) {
                DroneManager.onDroneRemoved(level, sc, false);
                sc.discard();
            }
        }
    }

    private static void spawnSingleDefaultCam(ServerLevel level, ArenaData.DefaultCam def) {
        StickyCamEntity cam = Breachable.STICKY_CAM_ENTITY.get().create(level);
        if (cam == null) return;
        cam.moveTo(def.x(), def.y(), def.z(), def.yaw(), def.pitch());
        cam.setYHeadRot(def.yaw());
        cam.setAnchor(def.attachBlock(), def.face(), def.x(), def.y(), def.z());
        cam.configureAsDefaultCam(def.name());
        level.addFreshEntity(cam);
    }

    private static void removePreviewDefaultCamByName(ServerLevel level, String camName) {
        for (Entity e : getAllEntitiesCopy(level)) {
            if (e instanceof StickyCamEntity sc && sc.isDefaultCam() && sc.getCamLabel().equalsIgnoreCase(camName)) {
                DroneManager.onDroneRemoved(level, sc, false);
                sc.discard();
            }
        }
    }

    private static List<Entity> getAllEntitiesCopy(ServerLevel level) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : level.getAllEntities()) out.add(e);
        return out;
    }

    public static boolean deleteSitePair(ServerLevel level, String pairName) {
        ArenaData data = ArenaData.get(level);
        ArenaData.ArenaConfig arena = data.getSelectedArena();
        if (arena == null) return false;
        boolean rem = arena.sitePairs.removeIf(p -> p.name.equalsIgnoreCase(pairName));
        if (rem) {
            LOCKED_SITE_PAIRS.remove(pairName);
            data.markDirty();
        }
        return rem;
    }

    @Nullable
    private static ArenaData.PlantSite findSiteAt(ServerLevel level, Vec3 pos) {
        ArenaData.ArenaConfig arena = ArenaData.get(level).getArenas().get(activeArenaName);
        if (arena == null) return null;
        for (ArenaData.PlantSite site : getActiveRoundPlantSites(arena)) {
            if (site.contains(pos.x, pos.y, pos.z)) return site;
        }
        return null;
    }

    /** Sends site floor-ring particles ONLY to players allowed to see them (DEF/SPEC always; ATK only after locating bombs). */
    private static void spawnSiteRingParticles(ServerLevel level, ArenaData.PlantSite site) {
        int steps = 16;
        double cx = site.center().getX() + 0.5;
        double cy = site.center().getY() + 0.15;
        double cz = site.center().getZ() + 0.5;
        double r = site.radius();

        for (ServerPlayer sp : level.players()) {
            String side = getPlayerTeam(sp.getUUID());
            if ("ATK".equals(side) && !bombsLocatedThisRound) continue;
            if (!"ATK".equals(side) && !"DEF".equals(side) && !"SPEC".equals(side)) continue;
            if (sp.distanceToSqr(cx, cy, cz) > 48.0 * 48.0) continue;

            for (int i = 0; i < steps; i++) {
                double ang = (i * Math.PI * 2.0) / steps;
                level.sendParticles(sp, SITE_PARTICLE, false, cx + Math.cos(ang) * r, cy, cz + Math.sin(ang) * r, 1, 0, 0, 0, 0);
            }
        }
    }

    /**
     * Checks whether any living Attacker (via piloted Drone or direct on-foot line-of-sight)
     * has spotted at least one active Bomb Site of the round's chosen Site Pair.
     */
    private static void tickBombDiscovery(ServerLevel level) {
        if (!Wave8Config.BOMB_DISCOVERY_ENABLED.get()) return;
        ArenaData.ArenaConfig arena = ArenaData.get(level).getArenas().get(activeArenaName);
        if (arena == null || !"BOMB".equals(arena.gameMode)) return;

        List<ArenaData.PlantSite> activeSites = getActiveRoundPlantSites(arena);
        if (activeSites.isEmpty()) return;

        double droneRange = Wave8Config.BOMB_DISCOVERY_DRONE_RANGE.get();
        double playerRange = Wave8Config.BOMB_DISCOVERY_PLAYER_RANGE.get();

        for (UUID uuid : ALIVE_THIS_ROUND) {
            if (!"ATK".equals(PLAYER_TEAM.get(uuid))) continue;
            ServerPlayer atk = level.getServer().getPlayerList().getPlayer(uuid);
            if (atk == null || !atk.isAlive() || atk.isSpectator()) continue;

            // 1. Check active piloted Drone (Recon Drone, Override Drone, Demolition Drone, or hacked Cam!)
            ReconDroneEntity drone = DroneManager.getPilotedDrone(level, atk);
            if (drone != null && !drone.isJammed()) {
                for (ArenaData.PlantSite site : activeSites) {
                    if (canViewerSpotSite(level, drone, drone.getEyePosition(), drone.getLookAngle(), site, droneRange, 0.42)) {
                        onBombsLocated(level, arena);
                        return;
                    }
                }
            }

            // 2. Check Attacker on foot (direct sightline or walking into a site)
            for (ArenaData.PlantSite site : activeSites) {
                if (canViewerSpotSite(level, atk, atk.getEyePosition(), atk.getLookAngle(), site, playerRange, 0.50)) {
                    onBombsLocated(level, arena);
                    return;
                }
            }
        }
    }

    private static boolean canViewerSpotSite(
            ServerLevel level,
            Entity viewer,
            Vec3 eye,
            Vec3 lookRaw,
            ArenaData.PlantSite site,
            double maxRange,
            double minDot
    ) {
        if (site.contains(viewer.getX(), viewer.getY(), viewer.getZ())) {
            return true;
        }
        double cx = site.center().getX() + 0.5;
        double cy = site.center().getY();
        double cz = site.center().getZ() + 0.5;

        double dx = cx - eye.x;
        double dy = (cy + 1.0) - eye.y;
        double dz = cz - eye.z;
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq > maxRange * maxRange || distSq < 0.04) {
            return false;
        }

        Vec3 look = lookRaw.normalize();
        double[] probeOffsetsY = { 0.55, 1.15, 1.75 };
        for (double py : probeOffsetsY) {
            Vec3 target = new Vec3(cx, cy + py, cz);
            Vec3 toSite = target.subtract(eye);
            double dist = toSite.length();
            if (dist < 0.1) return true;
            if (toSite.scale(1.0 / dist).dot(look) < minDot) continue;

            BlockHitResult clip = level.clip(new ClipContext(
                    eye, target, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer
            ));
            if (clip.getType() == HitResult.Type.MISS
                    || clip.getLocation().distanceTo(eye) + 0.9 >= dist) {
                return true;
            }
        }
        return false;
    }

    /** Fires once per round when Attackers discover one of the active Bomb Sites. */
    private static void onBombsLocated(ServerLevel level, ArenaData.ArenaConfig arena) {
        if (bombsLocatedThisRound) return;
        bombsLocatedThisRound = true;

        Component atkTitle = Component.translatable("title.breachable.bombs_located_atk");
        Component atkSub = Component.translatable("subtitle.breachable.bombs_located_atk");
        Component atkChat = Component.translatable("msg.breachable.bombs_located_atk");

        Component defTitle = Component.translatable("title.breachable.bombs_located_def");
        Component defSub = Component.translatable("subtitle.breachable.bombs_located_def");
        Component defChat = Component.translatable("msg.breachable.bombs_located_def");

        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            String side = getPlayerTeam(sp.getUUID());
            if ("ATK".equals(side)) {
                sp.connection.send(new ClientboundSetTitlesAnimationPacket(5, 45, 10));
                sp.connection.send(new ClientboundSetTitleTextPacket(atkTitle));
                sp.connection.send(new ClientboundSetSubtitleTextPacket(atkSub));
                sp.sendSystemMessage(atkChat);
                sp.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.95f, 1.35f);
                sp.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.75f, 1.55f);
            } else if ("DEF".equals(side)) {
                sp.connection.send(new ClientboundSetTitlesAnimationPacket(5, 45, 10));
                sp.connection.send(new ClientboundSetTitleTextPacket(defTitle));
                sp.connection.send(new ClientboundSetSubtitleTextPacket(defSub));
                sp.sendSystemMessage(defChat);
                sp.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.9f, 0.65f);
                sp.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.85f, 0.55f);
            } else if ("SPEC".equals(side)) {
                sp.sendSystemMessage(atkChat);
            }
        }

        broadcastBombSiteMarkers(level);
    }

    /** Sends the appropriate 3D Bomb Site markers to all online players. */
    private static void broadcastBombSiteMarkers(ServerLevel level) {
        if (level == null || level.getServer() == null) return;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            sendBombSiteMarkersToPlayer(level, sp);
        }
    }

    private static void sendBombSiteMarkersToPlayer(ServerLevel level, ServerPlayer player) {
        if (!Wave8Config.BOMB_DISCOVERY_SHOW_MARKERS.get()
                || (phase != Phase.PREP && phase != Phase.ACTION && phase != Phase.PLANTED)) {
            PacketDistributor.sendToPlayer(player, BombSiteSyncPayload.inactive());
            return;
        }
        String side = getPlayerTeam(player.getUUID());
        if (!"ATK".equals(side) && !"DEF".equals(side) && !"SPEC".equals(side)) {
            PacketDistributor.sendToPlayer(player, BombSiteSyncPayload.inactive());
            return;
        }
        boolean isAtk = "ATK".equals(side);
        if (isAtk && !bombsLocatedThisRound && phase != Phase.PLANTED) {
            PacketDistributor.sendToPlayer(player, BombSiteSyncPayload.inactive());
            return;
        }

        ArenaData.ArenaConfig arena = ArenaData.get(level).getArenas().get(activeArenaName);
        if (arena == null || !"BOMB".equals(arena.gameMode)) {
            PacketDistributor.sendToPlayer(player, BombSiteSyncPayload.inactive());
            return;
        }

        List<ArenaData.PlantSite> activeSites = getActiveRoundPlantSites(arena);
        List<BombSiteSyncPayload.SiteMarker> markers = new ArrayList<>(activeSites.size());
        for (int i = 0; i < activeSites.size(); i++) {
            ArenaData.PlantSite s = activeSites.get(i);
            String shortLbl = shortSiteLetter(s.name(), i);
            markers.add(new BombSiteSyncPayload.SiteMarker(
                    shortLbl,
                    s.center().getX() + 0.5,
                    s.center().getY(),
                    s.center().getZ() + 0.5,
                    s.radius()
            ));
        }

        boolean hasPlanted = (phase == Phase.PLANTED && plantedDefuserPos != null);
        double px = hasPlanted ? (plantedDefuserPos.getX() + 0.5) : 0.0;
        double py = hasPlanted ? plantedDefuserPos.getY() : 0.0;
        double pz = hasPlanted ? (plantedDefuserPos.getZ() + 0.5) : 0.0;

        PacketDistributor.sendToPlayer(player, new BombSiteSyncPayload(
                true, isAtk, hasPlanted, px, py, pz, activeSitePairName, markers
        ));
    }

    private static String shortSiteLetter(String rawName, int idx) {
        if (rawName != null) {
            String trimmed = rawName.trim();
            if (trimmed.endsWith("[A]") || trimmed.equalsIgnoreCase("A")) return "A";
            if (trimmed.endsWith("[B]") || trimmed.equalsIgnoreCase("B")) return "B";
            if (trimmed.length() <= 3 && !trimmed.isEmpty()) return trimmed.toUpperCase();
        }
        return idx == 0 ? "A" : (idx == 1 ? "B" : ("S" + (idx + 1)));
    }

    private static int countTeam(ServerLevel level, String side) {
        int c = 0;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (side.equals(PLAYER_TEAM.get(sp.getUUID()))) c++;
        }
        for (String bt : BOT_TEAM.values()) {
            if (side.equals(bt)) c++;
        }
        return c;
    }

    // =========================================================================
    // MATCH BOT SPAWNING, RANDOM KITS & OBJECTIVE HELPERS
    // =========================================================================

    private static Map<UUID, String> buildCombinedTeamMap() {
        Map<UUID, String> combined = new HashMap<>(PLAYER_TEAM);
        combined.putAll(BOT_TEAM);
        return combined;
    }

    public static String getCombatantTeam(UUID id) {
        String bt = BOT_TEAM.get(id);
        return bt != null ? bt : getPlayerTeam(id);
    }

    public static String getCombatantName(ServerLevel level, UUID id) {
        String bn = BOT_NAME.get(id);
        if (bn != null && !bn.isEmpty()) return bn;
        ServerPlayer sp = level.getServer().getPlayerList().getPlayer(id);
        return sp != null ? sp.getGameProfile().getName() : "Enemy";
    }

    private static void clearMatchBots(@Nullable ServerLevel level) {
        if (level != null) {
            List<SquadMinionEntity> toDiscard = new ArrayList<>();
            for (net.minecraft.world.entity.Entity e : level.getAllEntities()) {
                if (e instanceof SquadMinionEntity bot && bot.isMatchBot()) {
                    toDiscard.add(bot);
                }
            }
            for (SquadMinionEntity bot : toDiscard) {
                bot.discard();
            }
        }
        BOT_TEAM.clear();
        BOT_NAME.clear();
    }

    private static List<SquadMinionEntity> spawnMatchBotsForSide(
            ServerLevel level,
            ArenaData data,
            ArenaData.ArenaConfig arena,
            String side,
            int count,
            Set<String> usedTeamKits,
            boolean uniqueKits,
            int spawnOffsetStart
    ) {
        List<SquadMinionEntity> spawned = new ArrayList<>();
        if (count <= 0) return spawned;

        List<ArenaData.SpawnPoint> spawns = side.equals("ATK") ? arena.atkSpawns : getEffectiveDefSpawnsForRound(arena);
        if (spawns.isEmpty()) return spawned;

        List<ArenaData.KitDefinition> pool = new ArrayList<>();
        for (ArenaData.KitDefinition k : data.getKits().values()) {
            if (k.allowedFor(side) && !BANNED_KITS.contains(k.name)) pool.add(k);
        }
        java.util.Collections.shuffle(pool, BOT_RNG);

        String sbTeamName = side.equals("ATK") ? TEAM_ATK : TEAM_DEF;
        ServerScoreboard sb = level.getServer().getScoreboard();
        PlayerTeam sbTeam = sb.getPlayerTeam(sbTeamName);

        for (int i = 0; i < count; i++) {
            SquadMinionEntity bot = Breachable.SQUAD_MINION_ENTITY.get().create(level);
            if (bot == null) continue;

            ArenaData.KitDefinition chosenKit = null;
            if (uniqueKits) {
                for (ArenaData.KitDefinition cand : pool) {
                    if (!usedTeamKits.contains(cand.name)) {
                        chosenKit = cand;
                        usedTeamKits.add(cand.name);
                        break;
                    }
                }
            }
            if (chosenKit == null && !pool.isEmpty()) {
                chosenKit = pool.get(BOT_RNG.nextInt(pool.size()));
            }

            String callsign = chosenKit != null
                    ? ("[BOT] " + chosenKit.name)
                    : ("[BOT] " + side + "-" + (i + 1));

            ArenaData.SpawnPoint sp = spawns.get((spawnOffsetStart + i) % spawns.size());
            double jitterX = (BOT_RNG.nextDouble() - 0.5) * 1.2;
            double jitterZ = (BOT_RNG.nextDouble() - 0.5) * 1.2;
            bot.moveTo(sp.x() + jitterX, sp.y(), sp.z() + jitterZ, sp.yaw(), 0.0f);

            UUID skinSeed = new UUID(0x425245414348L ^ (roundNumber * 31L + i), (side.hashCode() * 997L) ^ (i * 131L + 7L));
            Vec3 initialObj = pickBotObjectiveFor(level, side, i);
            bot.configureForMatch(side, sbTeamName, i, callsign, skinSeed, initialObj != null ? initialObj : new Vec3(sp.x(), sp.y(), sp.z()));
            bot.setCustomName(Component.literal(callsign));
            bot.setCustomNameVisible(false);

            if (chosenKit != null) {
                bot.applyKitDefinition(chosenKit, level);
                ROUND_ACTIVE_KIT.put(bot.getUUID(), chosenKit.name);
            } else {
                bot.applyFallbackLoadout();
                ROUND_ACTIVE_KIT.put(bot.getUUID(), "Recruit");
            }

            if (sbTeam != null) {
                sb.addPlayerToTeam(bot.getScoreboardName(), sbTeam);
            }

            level.addFreshEntity(bot);
            BOT_TEAM.put(bot.getUUID(), side);
            BOT_NAME.put(bot.getUUID(), callsign);
            ALIVE_THIS_ROUND.add(bot.getUUID());
            spawned.add(bot);
        }
        return spawned;
    }

    @Nullable
    public static Vec3 pickBotObjectiveFor(ServerLevel level, String side, int slotIdx) {
        ArenaData.ArenaConfig arena = ArenaData.get(level).getArenas().get(activeArenaName);
        if (arena == null) arena = ArenaData.get(level).getSelectedArena();
        if (arena == null) return null;

        List<ArenaData.PlantSite> activeSites = getActiveRoundPlantSites(arena);
        if (!activeSites.isEmpty()) {
            ArenaData.PlantSite site = activeSites.get(Math.abs(slotIdx + roundNumber) % activeSites.size());
            double angle = (slotIdx * 1.7) % (Math.PI * 2.0);
            double r = side.equals("DEF") ? Math.min(2.6, site.radius() * 0.65) : 1.0;
            return new Vec3(
                    site.center().getX() + 0.5 + Math.cos(angle) * r,
                    site.center().getY(),
                    site.center().getZ() + 0.5 + Math.sin(angle) * r
            );
        }

        List<ArenaData.SpawnPoint> targetSpawns = side.equals("ATK") ? getEffectiveDefSpawnsForRound(arena) : arena.atkSpawns;
        if (!targetSpawns.isEmpty()) {
            ArenaData.SpawnPoint sp = targetSpawns.get(Math.abs(slotIdx) % targetSpawns.size());
            return new Vec3(sp.x(), sp.y(), sp.z());
        }
        return null;
    }

    @Nullable
    public static Vec3 findNearestEnemyPosition(ServerLevel level, SquadMinionEntity self, String mySide) {
        String enemySide = mySide.equals("ATK") ? "DEF" : "ATK";
        Vec3 best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (!ALIVE_THIS_ROUND.contains(sp.getUUID()) || !sp.isAlive() || sp.isSpectator()) continue;
            if (!enemySide.equals(getPlayerTeam(sp.getUUID()))) continue;
            double d = sp.distanceToSqr(self);
            if (d < bestDistSq) {
                bestDistSq = d;
                best = sp.position();
            }
        }
        for (net.minecraft.world.entity.Entity e : level.getAllEntities()) {
            if (!(e instanceof SquadMinionEntity other) || !other.isAlive() || !other.isMatchBot()) continue;
            if (!ALIVE_THIS_ROUND.contains(other.getUUID())) continue;
            if (!enemySide.equals(other.getMatchSide())) continue;
            double d = other.distanceToSqr(self);
            if (d < bestDistSq) {
                bestDistSq = d;
                best = other.position();
            }
        }
        return best;
    }

    public static boolean isInsideAnyPlantSite(ServerLevel level, Vec3 pos) {
        return findSiteAt(level, pos) != null;
    }

    public static boolean completeBotPlant(ServerLevel level, SquadMinionEntity bot) {
        if (phase != Phase.ACTION) return false;
        ArenaData.PlantSite site = findSiteAt(level, bot.position());
        if (site == null) return false;

        BlockPos pos = bot.blockPosition().immutable();
        if (!level.getBlockState(pos).canBeReplaced()) return false;
        ResetData.recordOriginal(level, pos);

        Direction facing = bot.getDirection().getOpposite();
        BlockState state = Breachable.DEFUSER_BLOCK.get().defaultBlockState()
                .setValue(DefuserBlock.FACING, facing)
                .setValue(DefuserBlock.STAGE, 0);
        level.setBlock(pos, state, 3);

        plantedDefuserPos = pos;
        plantedSiteName = site.name();
        bombsLocatedThisRound = true;
        MatchStatsTracker.recordBotPlant(bot.getUUID(), BOT_NAME.getOrDefault(bot.getUUID(), bot.getBotCallsign()), "ATK");
        phase = Phase.PLANTED;
        phaseTotalTicks = Math.max(100, BreachConfig.MATCH_DEFUSE_TIMER_SECONDS.get() * 20);
        phaseTicksRemaining = phaseTotalTicks;

        broadcastTitle(
                level,
                Component.translatable("title.breachable.planted", plantedSiteName),
                Component.translatable("subtitle.breachable.planted"),
                5, 55, 10
        );
        playSoundToAll(level, SoundEvents.BEACON_ACTIVATE, 1.1f, 1.3f);
        updateBossBar(level);
        broadcastSync(level);
        broadcastBombSiteMarkers(level);
        return true;
    }

    public static boolean advanceBotDefuse(ServerLevel level, SquadMinionEntity bot, int progressTicks) {
        if (phase != Phase.PLANTED || plantedDefuserPos == null) return false;
        int needed = Math.max(20, BreachConfig.MATCH_DEFUSE_TICKS.get());
        if (progressTicks % 6 == 0) {
            level.playSound(null, plantedDefuserPos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.7f, 1.4f + (progressTicks / (float) needed) * 0.5f);
        }
        if (progressTicks >= needed) {
            BlockState bs = level.getBlockState(plantedDefuserPos);
            if (bs.getBlock() instanceof DefuserBlock) {
                level.setBlock(plantedDefuserPos, bs.setValue(DefuserBlock.STAGE, 1), 3);
            }
            level.playSound(null, plantedDefuserPos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.3f, 1.4f);
            MatchStatsTracker.recordBotDefuse(bot.getUUID(), BOT_NAME.getOrDefault(bot.getUUID(), bot.getBotCallsign()), "DEF");
            defusingPlayerUuid = null;
            defuseProgressTicks = 0;
            endRound(level, "DEF", "reason.breachable.defused");
            return true;
        }
        return false;
    }

    private static Component buildProgressBar(Component title, int current, int total) {
        int bars = 12;
        int filled = Mth.clamp((int) Math.round((current / (double) Math.max(1, total)) * bars), 0, bars);
        int pct = Mth.clamp((int) Math.round((current / (double) Math.max(1, total)) * 100.0), 0, 100);
        StringBuilder sb = new StringBuilder(" §a");
        for (int i = 0; i < bars; i++) {
            if (i == filled) sb.append("§8");
            sb.append("█");
        }
        sb.append(" §f").append(pct).append("%");
        return title.copy().append(Component.literal(sb.toString()));
    }

    private static void broadcastTitle(ServerLevel level, Component title, Component subtitle, int fadeIn, int stay, int fadeOut) {
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (!isParticipating(sp.getUUID())) continue;
            sp.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
            sp.connection.send(new ClientboundSetTitleTextPacket(title));
            sp.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        }
    }

    private static void broadcastChat(ServerLevel level, Component msg) {
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (!isParticipating(sp.getUUID())) continue;
            sp.sendSystemMessage(msg);
        }
    }

    private static void playSoundToAll(ServerLevel level, SoundEvent sound, float vol, float pitch) {
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (!isParticipating(sp.getUUID())) continue;
            sp.playNotifySound(sound, SoundSource.PLAYERS, vol, pitch);
        }
    }
}
