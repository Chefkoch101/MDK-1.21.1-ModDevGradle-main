package com.example.breachable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import java.util.ArrayList;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/** Tactical match management GUI for teams, unique kits, interactive bird's-eye spawn map, plant sites, and admin setup. */
public class MatchMenuScreen extends Screen {
    private static final int PANEL_W = 384;
    private static final int PANEL_H = 256;

    // Interactive bird's-eye map box inside the Spawns tab (left column)
    private static final int MAP_REL_X = 10;
    private static final int MAP_REL_Y = 74;
    private static final int MAP_SIZE = 142;

    private int activeTab = 0; // 0 = LOBBY/TEAMS, 1 = KITS/BANS, 2 = SPAWNS, 3 = STATS, 4 = ADMIN SETUP
    private long lastBuiltRevision = -1L;
    private long lastBuiltMapRevision = -1L;
    private long lastBuiltStatsRevision = -1L;
    private String statsSortMode = "POINTS";
    private int statsSubView = 0; // 0 = PLAYERS, 1 = OP_SELF, 2 = OP_GLOBAL
    private String opStatsSortMode = "PLAYED";
    private int statsScrollRow = 0;
    private String kitTeamChoice = "ANY";
    private String adminSpawnViewTeam = "AUTO"; // "AUTO", "ATK", "DEF"
    private String draftName = "";
    private boolean openedInChoosing = false;
    private boolean localReady = false;
    private String lastSyncedPhase = "";

    private String mapViewMode = "AUTO"; // "AUTO", "TOP", "SLICE"
    private Integer customSliceY = null;

    private int kitScrollRow = 0;
    private int spawnScrollRow = 0;
    private int sitePage = 0;
    private int adminSubMode = 0; // 0 = Site Pairs, 1 = Legacy Sites, 2 = Default Cams
    private String selectedAdminSitePair = "";

    private EditBox nameBox;
    private int left;
    private int top;

    public MatchMenuScreen() {
        super(Component.literal("Breachable Tactical Match"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        this.left = (this.width - PANEL_W) / 2;
        this.top = (this.height - PANEL_H) / 2;
        MatchSyncPayload st = MatchClientState.getLatest();
        if (st != null) this.lastSyncedPhase = st.phase();
        if (st != null && (st.phase().equals("CHOOSING") || st.phase().equals("BANNING") || st.phase().equals("MAP_SELECT"))) {
            this.openedInChoosing = true;
            if (st.myTeam().equals("ATK") || st.myTeam().equals("DEF")) {
                this.activeTab = 1; // Open directly on the Kits / Ban tab
            }
        }
        rebuildTabWidgets();
    }

    public void checkForSyncRefresh() {
        boolean matchChanged = MatchClientState.getRevision() != lastBuiltRevision;
        boolean mapChanged = activeTab == 2 && ArenaMapClientState.getRevision() != lastBuiltMapRevision;
        boolean statsChanged = activeTab == 3 && CareerStatsClientState.getRevision() != lastBuiltStatsRevision;

        if (matchChanged || mapChanged || statsChanged) {
            MatchSyncPayload st = MatchClientState.getLatest();
            if (openedInChoosing && st != null && !st.phase().equals("CHOOSING") && !st.phase().equals("BANNING") && !st.phase().equals("MAP_SELECT")) {
                this.onClose();
                return;
            }
            if (st != null && !st.phase().equals(lastSyncedPhase)) {
                lastSyncedPhase = st.phase();
                localReady = false;
            }
            boolean hadFocus = this.nameBox != null && this.nameBox.isFocused();
            rebuildTabWidgets();
            if (hadFocus && this.nameBox != null) {
                this.setFocused(this.nameBox);
                this.nameBox.setFocused(true);
            }
        }
    }

    private void send(String action, String arg1, String arg2) {
        PacketDistributor.sendToServer(new MatchActionPayload(action, arg1, arg2));
    }

    private void requestMapSnapshot(MatchSyncPayload st) {
        String viewTeam = resolvedSpawnViewTeam(st);
        String arg1 = st.isAdmin() ? (mapViewMode + "|" + viewTeam) : mapViewMode;
        String arg2 = customSliceY != null ? String.valueOf(customSliceY) : "AUTO";
        send("REQUEST_MAP", arg1, arg2);
    }

    private String consumeDraftName() {
        String val = nameBox != null ? nameBox.getValue().trim() : draftName.trim();
        draftName = "";
        if (nameBox != null) nameBox.setValue("");
        return val;
    }

    private EditBox createNameBox(int x, int y, int w, String hint) {
        EditBox box = new EditBox(this.font, x, y, w, 18, Component.literal(hint));
        box.setMaxLength(24);
        box.setHint(Component.literal(hint));
        box.setValue(draftName);
        box.setResponder(s -> draftName = s);
        this.nameBox = box;
        this.addRenderableWidget(box);
        return box;
    }

    private int getKitVisibleRows(MatchSyncPayload st) {
        return st.isAdmin() ? 5 : 6;
    }

    private int getKitMaxScroll(MatchSyncPayload st) {
        int totalRows = (st.kitNames().size() + 1) / 2;
        return Math.max(0, totalRows - getKitVisibleRows(st));
    }

    private int getSpawnVisibleRows(MatchSyncPayload st) {
        return st.isAdmin() ? 5 : 6;
    }

    private boolean isDefSiteVotingView(MatchSyncPayload st, String viewTeam) {
        return "DEF".equals(viewTeam) && "BOMB".equals(st.gameMode()) && st.effectiveUseSitePairs() && !st.sitePairSummaries().isEmpty();
    }

    private static int getSiteVoteCount(MatchSyncPayload st, String pairName) {
        String prefix = pairName + ":";
        for (String s : st.siteVoteCounts()) {
            if (s.startsWith(prefix)) {
                try { return Integer.parseInt(s.substring(prefix.length())); } catch (NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    private int getSpawnMaxScroll(MatchSyncPayload st) {
        String viewTeam = resolvedSpawnViewTeam(st);
        if (isDefSiteVotingView(st, viewTeam)) {
            return Math.max(0, st.sitePairSummaries().size() - getSpawnVisibleRows(st));
        }
        List<String> spawns = viewTeam.equals("DEF") ? st.defSpawnNames() : st.atkSpawnNames();
        return Math.max(0, spawns.size() - getSpawnVisibleRows(st));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        MatchSyncPayload st = MatchClientState.getLatest();
        if (st != null && scrollY != 0.0) {
            int delta = scrollY > 0.0 ? -1 : 1;
            if (activeTab == 1) {
                int max = getKitMaxScroll(st);
                if (max > 0) {
                    int next = Math.max(0, Math.min(max, kitScrollRow + delta));
                    if (next != kitScrollRow) {
                        kitScrollRow = next;
                        rebuildTabWidgets();
                    }
                    return true;
                }
            } else if (activeTab == 2) {
                // Scrolling over the arena map steps floor slice Y up/down by 3 blocks
                int mapX = left + MAP_REL_X;
                int mapY = top + MAP_REL_Y;
                if (mouseX >= mapX && mouseX <= mapX + MAP_SIZE && mouseY >= mapY && mouseY <= mapY + MAP_SIZE) {
                    ArenaMapPayload mp = ArenaMapClientState.getLatest();
                    int baseY = customSliceY != null ? customSliceY : (mp != null ? mp.sliceY() : 64);
                    mapViewMode = "SLICE";
                    customSliceY = baseY + (scrollY > 0.0 ? 3 : -3);
                    requestMapSnapshot(st);
                    return true;
                }
                int max = getSpawnMaxScroll(st);
                if (max > 0) {
                    int next = Math.max(0, Math.min(max, spawnScrollRow + delta));
                    if (next != spawnScrollRow) {
                        spawnScrollRow = next;
                        rebuildTabWidgets();
                    }
                    return true;
                }
            } else if (activeTab == 3) {
                CareerStatsPayload cp = CareerStatsClientState.getLatest();
                int total = 0;
                if (cp != null) {
                    total = (statsSubView == 0) ? cp.leaderboard().size()
                            : ((statsSubView == 1) ? cp.selfOperators().size() : cp.globalOperators().size());
                }
                int max = Math.max(0, total - 8);
                if (max > 0) {
                    statsScrollRow = Math.max(0, Math.min(max, statsScrollRow + delta));
                    return true;
                }
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            MatchSyncPayload st = MatchClientState.getLatest();
            if (st != null && activeTab == 2) {
                // Direct click on a spawn pin on the bird's-eye arena map
                if (tryClickMapSpawnPin(st, mouseX, mouseY)) {
                    return true;
                }
            }

            if (st != null && activeTab == 1) {
                int y = top + 56;
                int visibleRows = getKitVisibleRows(st);
                int maxScroll = getKitMaxScroll(st);
                int listTop = y + 18;
                int listH = visibleRows * 23 - 3;
                int trackTop = listTop + 18;
                int trackBottom = listTop + listH - 18;
                int trackLeft = left + PANEL_W - 22;
                int trackRight = left + PANEL_W - 6;

                if (maxScroll > 0 && mouseX >= trackLeft && mouseX <= trackRight
                        && mouseY >= trackTop && mouseY <= trackBottom) {
                    double frac = (mouseY - trackTop) / Math.max(1.0, (trackBottom - trackTop));
                    int targetRow = Math.max(0, Math.min(maxScroll, (int) Math.round(frac * maxScroll)));
                    if (targetRow != kitScrollRow) {
                        kitScrollRow = targetRow;
                        rebuildTabWidgets();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean tryClickMapSpawnPin(MatchSyncPayload st, double mouseX, double mouseY) {
        int mapX = left + MAP_REL_X;
        int mapY = top + MAP_REL_Y;
        if (mouseX < mapX || mouseX > mapX + MAP_SIZE || mouseY < mapY || mouseY > mapY + MAP_SIZE) {
            return false;
        }
        ArenaMapPayload mp = ArenaMapClientState.getLatest();
        if (mp == null) return false;

        String viewTeam = resolvedSpawnViewTeam(st);
        List<ArenaMapPayload.MapPin> pins = viewTeam.equals("DEF") ? mp.defPins() : mp.atkPins();
        if (pins.isEmpty()) return false;

        ArenaMapPayload.MapPin best = null;
        double bestDistSq = 11.0 * 11.0; // 11px generous click radius on pins
        for (ArenaMapPayload.MapPin pin : pins) {
            int px = mapX + worldToMapPixel(pin.x(), mp.minX(), mp.worldSpan());
            int py = mapY + worldToMapPixel(pin.z(), mp.minZ(), mp.worldSpan());
            double dx = mouseX - px;
            double dy = mouseY - py;
            double dSq = dx * dx + dy * dy;
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                best = pin;
            }
        }

        if (best != null) {
            send("SELECT_SPAWN", String.valueOf(best.index()), "");
            if (this.minecraft != null && this.minecraft.player != null) {
                this.minecraft.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.6f, 1.35f);
            }
            return true;
        }
        return false;
    }

    private void rebuildTabWidgets() {
        this.clearWidgets();
        this.nameBox = null;
        this.lastBuiltRevision = MatchClientState.getRevision();
        this.lastBuiltMapRevision = ArenaMapClientState.getRevision();
        this.lastBuiltStatsRevision = CareerStatsClientState.getRevision();

        MatchSyncPayload st = MatchClientState.getLatest();
        boolean isAdmin = st != null && st.isAdmin();

        // Top Navigation Tabs: LOBBY | KITS/BANS | SPAWNS | STATS | (ADMIN)
        int tabCount = isAdmin ? 5 : 4;
        int tabW = (PANEL_W - 16 - (tabCount - 1) * 3) / tabCount;
        boolean isBanning = st != null && st.phase().equals("BANNING");
        boolean isMapSelect = st != null && st.phase().equals("MAP_SELECT");
        boolean defSiteVotePrompt = st != null
                && "DEF".equals(st.myTeam())
                && "BOMB".equals(st.gameMode())
                && st.effectiveUseSitePairs()
                && !st.sitePairSummaries().isEmpty()
                && (st.phase().equals("CHOOSING") || st.phase().equals("LOBBY"));
        String spawnsTabLbl = defSiteVotePrompt
                ? (st.mySiteVote().isEmpty() ? "§e★ " : "§b✔ ") + I18n.get("gui.breachable.tab.sites")
                : I18n.get("gui.breachable.tab.spawns");
        String[] labels = {
                I18n.get("gui.breachable.tab.lobby"),
                isMapSelect ? "§e" + I18n.get("gui.breachable.tab.map_select") : (isBanning ? "§c" + I18n.get("gui.breachable.tab.bans") : I18n.get("gui.breachable.tab.kits")),
                spawnsTabLbl,
                I18n.get("gui.breachable.tab.stats"),
                I18n.get("gui.breachable.tab.admin")
        };

        for (int i = 0; i < tabCount; i++) {
            final int idx = i;
            String lbl = (activeTab == i ? "§b▶ " : "§7") + labels[i];
            this.addRenderableWidget(Button.builder(Component.literal(lbl), b -> {
                this.activeTab = idx;
                if (idx == 2 && st != null) {
                    requestMapSnapshot(st);
                } else if (idx == 3) {
                    send("REQUEST_STATS", statsSortMode, "");
                }
                rebuildTabWidgets();
            }).bounds(left + 8 + i * (tabW + 3), top + 28, tabW, 20).build());
        }

        // Top-right Ready button during BANNING & CHOOSING phases
        if (st != null && (st.phase().equals("CHOOSING") || st.phase().equals("BANNING") || st.phase().equals("MAP_SELECT"))
                && (st.myTeam().equals("ATK") || st.myTeam().equals("DEF"))) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable(localReady ? "gui.breachable.btn.ready_active" : "gui.breachable.btn.ready"),
                    b -> {
                        localReady = !localReady;
                        send("PLAYER_READY", "", "");
                        rebuildTabWidgets();
                    }
            ).bounds(left + PANEL_W - 96, top + 6, 68, 18).build());
        }

        // Top-right close button
        this.addRenderableWidget(Button.builder(Component.literal("§c✕"), b -> this.onClose())
                .bounds(left + PANEL_W - 24, top + 6, 18, 18).build());

        if (st == null) {
            send("REFRESH", "", "");
            return;
        }

        int bodyY = top + 56;
        if (activeTab == 0) {
            buildLobbyTab(st, bodyY);
        } else if (activeTab == 1) {
            if (st.phase().equals("MAP_SELECT")) {
                buildMapSelectTab(st, bodyY);
            } else {
                buildKitsTab(st, bodyY);
            }
        } else if (activeTab == 2) {
            buildSpawnsTab(st, bodyY);
        } else if (activeTab == 3) {
            buildStatsTab(bodyY);
        } else if (activeTab == 4 && isAdmin) {
            buildAdminTab(st, bodyY);
        }
    }

    private void buildLobbyTab(MatchSyncPayload st, int y) {
        int colW = 86;
        int gap = 5;
        this.addRenderableWidget(Button.builder(
                Component.literal((st.myTeam().equals("ATK") ? "§6★ " : "§6") + I18n.get("gui.breachable.team.atk")),
                b -> send("JOIN_TEAM", "ATK", "")
        ).bounds(left + 12, y + 22, colW, 22).build());

        this.addRenderableWidget(Button.builder(
                Component.literal((st.myTeam().equals("DEF") ? "§b★ " : "§b") + I18n.get("gui.breachable.team.def")),
                b -> send("JOIN_TEAM", "DEF", "")
        ).bounds(left + 12 + (colW + gap), y + 22, colW, 22).build());

        this.addRenderableWidget(Button.builder(
                Component.literal((st.myTeam().equals("SPEC") ? "§f★ " : "§7") + I18n.get("gui.breachable.team.spec")),
                b -> send("JOIN_TEAM", "SPEC", "")
        ).bounds(left + 12 + (colW + gap) * 2, y + 22, colW, 22).build());

        this.addRenderableWidget(Button.builder(
                Component.literal((st.myTeam().equals("N/A") ? "§d★ " : "§8") + I18n.get("gui.breachable.team.na")),
                b -> send("JOIN_TEAM", "N/A", "")
        ).bounds(left + 12 + (colW + gap) * 3, y + 22, colW, 22).build());

        if (st.isAdmin()) {
            int botRowY = y + 148;
            this.addRenderableWidget(Button.builder(Component.literal("§c-"), b -> send("SET_ATK_BOTS", "-", ""))
                    .bounds(left + 12, botRowY, 18, 17).build());
            this.addRenderableWidget(Button.builder(Component.literal("§a+"), b -> send("SET_ATK_BOTS", "+", ""))
                    .bounds(left + 168, botRowY, 18, 17).build());

            this.addRenderableWidget(Button.builder(Component.literal("§c-"), b -> send("SET_DEF_BOTS", "-", ""))
                    .bounds(left + 198, botRowY, 18, 17).build());
            this.addRenderableWidget(Button.builder(Component.literal("§a+"), b -> send("SET_DEF_BOTS", "+", ""))
                    .bounds(left + 354, botRowY, 18, 17).build());

            int btnY = top + PANEL_H - 30;
            boolean running = !st.phase().equals("LOBBY");
            this.addRenderableWidget(Button.builder(
                    Component.translatable(running ? "gui.breachable.btn.stop_match" : "gui.breachable.btn.start_match"),
                    b -> send(running ? "STOP_MATCH" : "START_MATCH", "", "")
            ).bounds(left + 12, btnY, 116, 22).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.breachable.btn.mode", st.gameMode()),
                    b -> send("TOGGLE_MODE", "", "")
            ).bounds(left + 134, btnY, 116, 22).build());

            this.addRenderableWidget(Button.builder(
                    Component.translatable(running ? "gui.breachable.btn.skip_phase" : "gui.breachable.btn.map_reset"),
                    b -> send(running ? "SKIP_PHASE" : "RESET_MAP", "", "")
            ).bounds(left + 256, btnY, 116, 22).build());
        }
    }

    private int getMapVoteCount(MatchSyncPayload st, String arenaName) {
        String prefix = arenaName + ":";
        for (String entry : st.mapVoteCounts()) {
            if (entry.startsWith(prefix)) {
                try { return Integer.parseInt(entry.substring(prefix.length())); } catch (NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    private void buildMapSelectTab(MatchSyncPayload st, int y) {
        List<String> cands = st.mapCandidates();
        boolean canVote = st.myTeam().equals("ATK") || st.myTeam().equals("DEF");
        boolean isBan = "BAN".equalsIgnoreCase(st.mapSelectMode());

        int count = cands.size();
        int cardW = count <= 3 ? 114 : 86;
        int gap = 8;
        int totalW = count * cardW + Math.max(0, count - 1) * gap;
        int startX = left + (PANEL_W - totalW) / 2;
        int cardY = y + 48;

        for (int i = 0; i < count; i++) {
            final String arenaName = cands.get(i);
            boolean voted = arenaName.equals(st.myMapVote());
            int votes = getMapVoteCount(st, arenaName);
            String shortName = this.font.plainSubstrByWidth(arenaName, cardW - 14);
            String prefix = voted ? (isBan ? "§c✕ " : "§a✔ ") : "§f";
            String badge = votes > 0 ? (" §e[" + votes + "]") : "";

            Button btn = Button.builder(
                    Component.literal(prefix + shortName + badge),
                    b -> send("VOTE_MAP", arenaName, "")
            ).bounds(startX + i * (cardW + gap), cardY, cardW, 44).build();
            btn.active = canVote;
            this.addRenderableWidget(btn);
        }
    }

    private void buildKitsTab(MatchSyncPayload st, int y) {
        List<String> names = st.kitNames();
        List<String> teams = st.kitTeams();
        List<String> takenByList = st.kitTakenBy();

        int visibleRows = getKitVisibleRows(st);
        int maxScroll = getKitMaxScroll(st);
        kitScrollRow = Math.max(0, Math.min(kitScrollRow, maxScroll));
        boolean scrollable = maxScroll > 0;

        int listTop = y + 18;
        int listH = visibleRows * 23 - 3;
        int bw = scrollable ? 171 : 176;
        int gap = scrollable ? 6 : 8;
        int startX = scrollable ? (left + 10) : (left + 12);

        int startIdx = kitScrollRow * 2;
        int endIdx = Math.min(names.size(), startIdx + visibleRows * 2);

        boolean isBanning = st.phase().equals("BANNING");
        boolean canVoteBan = isBanning && (st.myTeam().equals("ATK") || st.myTeam().equals("DEF"));

        for (int i = startIdx; i < endIdx; i++) {
            int rel = i - startIdx;
            String kName = names.get(i);
            String kTeam = i < teams.size() ? teams.get(i) : "ANY";
            String takenBy = i < takenByList.size() ? takenByList.get(i) : "";
            boolean isBanned = st.bannedKits().contains(kName);
            boolean lockedByTeammate = !isBanning && st.uniqueKitsPerTeam() && !takenBy.isEmpty();
            boolean selected = !isBanning && kName.equals(st.myKit());
            boolean votedByMe = isBanning && kName.equals(st.myBanVote());
            int voteCount = isBanning ? getBanVoteCount(st, kName) : 0;

            String text;
            if (isBanned) {
                text = "§4✖ [BANNED] §8" + kName;
            } else if (isBanning) {
                String voteBadge = voteCount > 0 ? (" §c[" + voteCount + "]") : "";
                text = (votedByMe ? "§c★ BAN: " : "§7") + kName + " §8[" + kTeam + "]" + voteBadge;
            } else if (lockedByTeammate) {
                String shortOwner = takenBy.length() > 9 ? takenBy.substring(0, 9) : takenBy;
                text = "§8✕ " + kName + " §7(" + shortOwner + ")";
            } else {
                String color = kTeam.equals("ATK") ? "§6" : (kTeam.equals("DEF") ? "§b" : "§a");
                text = (selected ? "§f✔ " : "") + color + kName + " §7[" + kTeam + "]";
            }

            int col = rel % 2;
            int row = rel / 2;
            int bx = startX + col * (bw + gap);
            int by = listTop + row * 23;

            int mainW = (!isBanning && st.isAdmin()) ? (bw - 56) : bw;
            Button pickBtn = Button.builder(Component.literal(text), b -> {
                if (isBanning) {
                    send("VOTE_BAN", kName, "");
                } else {
                    send("SELECT_KIT", kName, "");
                }
            }).bounds(bx, by, mainW, 20).build();
            pickBtn.active = isBanning ? (canVoteBan && !isBanned) : (!isBanned && !lockedByTeammate);
            this.addRenderableWidget(pickBtn);

            if (!isBanning && st.isAdmin()) {
                // Opens the visual interactive 41-slot Kit Editor UI (inventory, armor, hotbar, name, team & description)
                this.addRenderableWidget(Button.builder(Component.literal("§e✎"), b -> {
                    send("OPEN_KIT_EDITOR", kName, "");
                }).bounds(bx + mainW + 2, by, 17, 20).build());

                this.addRenderableWidget(Button.builder(Component.literal("§b↓"), b -> send("PREVIEW_KIT", kName, ""))
                        .bounds(bx + mainW + 20, by, 17, 20).build());

                this.addRenderableWidget(Button.builder(Component.literal("§c✕"), b -> send("DELETE_KIT", kName, ""))
                        .bounds(bx + mainW + 38, by, 17, 20).build());
            }
        }

        if (scrollable) {
            Button upBtn = Button.builder(Component.literal("▲"), b -> {
                if (kitScrollRow > 0) {
                    kitScrollRow--;
                    rebuildTabWidgets();
                }
            }).bounds(left + PANEL_W - 22, listTop, 16, 16).build();
            upBtn.active = kitScrollRow > 0;
            this.addRenderableWidget(upBtn);

            Button downBtn = Button.builder(Component.literal("▼"), b -> {
                if (kitScrollRow < maxScroll) {
                    kitScrollRow++;
                    rebuildTabWidgets();
                }
            }).bounds(left + PANEL_W - 22, listTop + listH - 16, 16, 16).build();
            downBtn.active = kitScrollRow < maxScroll;
            this.addRenderableWidget(downBtn);
        }

        if (isBanning && canVoteBan) {
            int noBanY = top + PANEL_H - 30;
            boolean votedNoBan = "".equals(st.myBanVote());
            int noBanCnt = getBanVoteCount(st, "__NO_BAN__");
            String noBanLbl = (votedNoBan ? "§a✔ " : "§7") + I18n.get("gui.breachable.btn.no_ban")
                    + (noBanCnt > 0 ? " §e[" + noBanCnt + "]" : "");
            this.addRenderableWidget(Button.builder(Component.literal(noBanLbl), b -> send("VOTE_BAN", "", ""))
                    .bounds(left + 12, noBanY, 150, 20).build());
        } else if (st.isAdmin()) {
            // Random Kit button (rolls only valid, unbanned, unclaimed team kits!)
            boolean showWMod = Wave8Config.WEAPON_MOD_ENABLED.get() && !st.myKit().isEmpty();
            int rndX = showWMod ? (left + PANEL_W - 192) : (left + PANEL_W - 96);
            this.addRenderableWidget(Button.builder(
                    Component.literal("§d? " + I18n.get("gui.breachable.btn.random_kit")),
                    b -> send("RANDOM_KIT", "", "")
            ).bounds(rndX, y - 1, 74, 16).build());
            if (showWMod) {
                this.addRenderableWidget(Button.builder(
                        Component.literal("§6⚙ " + I18n.get("gui.breachable.btn.weapon_mod")),
                        b -> send("OPEN_WEAPON_MOD", st.myKit(), "")
                ).bounds(left + PANEL_W - 114, y - 1, 102, 16).build());
            }
            int saveY = top + PANEL_H - 32;
            createNameBox(left + 12, saveY + 1, 118, I18n.get("gui.breachable.hint.kit_name"));

            this.addRenderableWidget(Button.builder(Component.literal("§e" + kitTeamChoice), b -> {
                kitTeamChoice = kitTeamChoice.equals("ANY") ? "ATK" : (kitTeamChoice.equals("ATK") ? "DEF" : "ANY");
                rebuildTabWidgets();
            }).bounds(left + 134, saveY, 38, 20).build());

            this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.btn.save_inventory_short"), b -> {
                String val = consumeDraftName();
                send("SAVE_KIT", val, kitTeamChoice);
            }).bounds(left + 176, saveY, 102, 20).build());

            this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.btn.open_kit_editor"), b -> {
                String val = consumeDraftName();
                send("OPEN_KIT_EDITOR", val, "");
            }).bounds(left + 282, saveY, 90, 20).build());
        } else {
            this.addRenderableWidget(Button.builder(
                    Component.literal("§d? " + I18n.get("gui.breachable.btn.random_kit")),
                    b -> send("RANDOM_KIT", "", "")
            ).bounds(left + 12, top + PANEL_H - 29, 104, 20).build());
            if (Wave8Config.WEAPON_MOD_ENABLED.get() && !st.myKit().isEmpty()) {
                this.addRenderableWidget(Button.builder(
                        Component.literal("§6⚙ " + I18n.get("gui.breachable.btn.weapon_mod")),
                        b -> send("OPEN_WEAPON_MOD", st.myKit(), "")
                ).bounds(left + PANEL_W - 116, top + PANEL_H - 29, 104, 20).build());
            }
        }
    }

    private String resolvedSpawnViewTeam(MatchSyncPayload st) {
        if (st.isAdmin() && !adminSpawnViewTeam.equals("AUTO")) {
            return adminSpawnViewTeam;
        }
        return st.myTeam().equals("DEF") ? "DEF" : "ATK";
    }

    private void buildSpawnsTab(MatchSyncPayload st, int y) {
        String viewTeam = resolvedSpawnViewTeam(st);
        boolean viewingDef = viewTeam.equals("DEF");
        List<String> spawns = viewingDef ? st.defSpawnNames() : st.atkSpawnNames();

        ArenaMapPayload mp = ArenaMapClientState.getLatest();
        if (mp == null || !mp.arenaName().equals(st.selectedArena())) {
            requestMapSnapshot(st);
        }

        // Top controls above the left-side bird's-eye arena map
        int mapX = left + MAP_REL_X;
        boolean currentlySlice = mp != null ? mp.sliceMode() : mapViewMode.equals("SLICE");
        String modeLabel = currentlySlice
                ? I18n.get("gui.breachable.map.floor_btn", mp != null ? mp.sliceY() : (customSliceY != null ? customSliceY : 64))
                : I18n.get("gui.breachable.map.aerial_btn");

        this.addRenderableWidget(Button.builder(Component.literal(modeLabel), b -> {
            mapViewMode = currentlySlice ? "TOP" : "SLICE";
            if (!currentlySlice && mp != null && customSliceY == null) {
                customSliceY = mp.sliceY();
            }
            requestMapSnapshot(st);
        }).bounds(mapX, y, 80, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("§7Y-"), b -> {
            int baseY = customSliceY != null ? customSliceY : (mp != null ? mp.sliceY() : 64);
            mapViewMode = "SLICE";
            customSliceY = baseY - 3;
            requestMapSnapshot(st);
        }).bounds(mapX + 82, y, 19, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("§7Y+"), b -> {
            int baseY = customSliceY != null ? customSliceY : (mp != null ? mp.sliceY() : 64);
            mapViewMode = "SLICE";
            customSliceY = baseY + 3;
            requestMapSnapshot(st);
        }).bounds(mapX + 102, y, 19, 16).build());

        this.addRenderableWidget(Button.builder(Component.literal("§b↻"), b -> {
            mapViewMode = "AUTO";
            customSliceY = null;
            requestMapSnapshot(st);
        }).bounds(mapX + 123, y, 19, 16).build());

        // Right-side spawn list header & admin team toggle
        int listX = left + MAP_REL_X + MAP_SIZE + 8; // left + 160
        int listW = PANEL_W - (MAP_REL_X + MAP_SIZE + 18); // 214

        if (st.isAdmin()) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable(viewingDef ? "gui.breachable.btn.show_def_spawns" : "gui.breachable.btn.show_atk_spawns"),
                    b -> {
                        adminSpawnViewTeam = viewingDef ? "ATK" : "DEF";
                        spawnScrollRow = 0;
                        mapViewMode = "AUTO";
                        customSliceY = null;
                        requestMapSnapshot(st);
                        rebuildTabWidgets();
                    }
            ).bounds(left + PANEL_W - 118, y, 108, 16).build());
        }

        int visibleRows = getSpawnVisibleRows(st);
        int maxScroll = getSpawnMaxScroll(st);
        spawnScrollRow = Math.max(0, Math.min(spawnScrollRow, maxScroll));
        boolean scrollable = maxScroll > 0;

        int listTop = y + 20;
        int rowPitch = 22;
        int btnAreaW = scrollable ? (listW - 20) : listW;

        if (isDefSiteVotingView(st, viewTeam)) {
            // R6 Defender Bomb Site Pair Voting!
            List<String> pairs = st.sitePairSummaries();
            int endIdx = Math.min(pairs.size(), spawnScrollRow + visibleRows);
            for (int i = spawnScrollRow; i < endIdx; i++) {
                int row = i - spawnScrollRow;
                String[] parts = pairs.get(i).split("\\|");
                String pName = parts.length > 0 ? parts[0] : "";
                boolean hasA = parts.length > 1 && "1".equals(parts[1]);
                boolean hasB = parts.length > 2 && "1".equals(parts[2]);
                boolean playable = hasA || hasB;
                boolean locked = st.lockedSitePairs().contains(pName);
                boolean voted = pName.equalsIgnoreCase(st.mySiteVote());
                boolean isActive = pName.equalsIgnoreCase(st.activeSitePair());
                int votes = getSiteVoteCount(st, pName);

                int by = listTop + row * rowPitch;
                String badge;
                if (locked) badge = " §c[WON]";
                else if (isActive) badge = " §a[ACTIVE]";
                else if (!playable) badge = " §8[SETUP]";
                else badge = votes > 0 ? (" §b(" + votes + ")") : "";

                String prefix = locked ? "§8🔒 " : (voted ? "§a✔ " : "§b◆ ");
                String shortN = this.font.plainSubstrByWidth(pName, btnAreaW - 58);
                Button pb = Button.builder(
                        Component.literal(prefix + (locked ? "§8" : "§f") + shortN + badge),
                        b -> send("VOTE_SITE_PAIR", pName, "")
                ).bounds(listX, by, btnAreaW, 20).build();
                pb.active = playable && !locked;
                this.addRenderableWidget(pb);
            }
        } else {
            int endIdx = Math.min(spawns.size(), spawnScrollRow + visibleRows);
            for (int i = spawnScrollRow; i < endIdx; i++) {
                final int idx = i;
                int row = i - spawnScrollRow;
                String spName = spawns.get(i);
                boolean sameAsMyTeam = (viewingDef && st.myTeam().equals("DEF")) || (!viewingDef && !st.myTeam().equals("DEF"));
                boolean selected = sameAsMyTeam && (st.mySpawnIndex() == i);
                int by = listTop + row * rowPitch;

                int mainW = st.isAdmin() ? (btnAreaW - 38) : btnAreaW;
                String pinNum = (viewingDef ? "§b#" : "§6#") + (i + 1) + " ";
                this.addRenderableWidget(Button.builder(
                        Component.literal((selected ? "§a✔ " : "") + pinNum + "§f" + spName),
                        b -> send("SELECT_SPAWN", String.valueOf(idx), "")
                ).bounds(listX, by, mainW, 20).build());

                if (st.isAdmin()) {
                    String teamPrefix = viewingDef ? "DEF:" : "ATK:";
                    this.addRenderableWidget(Button.builder(Component.literal("§e✎"), b -> {
                        String newName = consumeDraftName();
                        send("RENAME_SPAWN", teamPrefix + idx, newName);
                    }).bounds(listX + mainW + 2, by, 17, 20).build());

                    this.addRenderableWidget(Button.builder(Component.literal("§c✕"), b -> {
                        send("DELETE_SPAWN", teamPrefix + idx, "");
                    }).bounds(listX + mainW + 20, by, 17, 20).build());
                }
            }
        }

        if (scrollable) {
            int listH = visibleRows * rowPitch - 2;
            Button upBtn = Button.builder(Component.literal("▲"), b -> {
                if (spawnScrollRow > 0) {
                    spawnScrollRow--;
                    rebuildTabWidgets();
                }
            }).bounds(left + PANEL_W - 24, listTop, 16, 16).build();
            upBtn.active = spawnScrollRow > 0;
            this.addRenderableWidget(upBtn);

            Button downBtn = Button.builder(Component.literal("▼"), b -> {
                if (spawnScrollRow < maxScroll) {
                    spawnScrollRow++;
                    rebuildTabWidgets();
                }
            }).bounds(left + PANEL_W - 24, listTop + listH - 16, 16, 16).build();
            downBtn.active = spawnScrollRow < maxScroll;
            this.addRenderableWidget(downBtn);
        }

        // Inline admin bar in Spawns tab to name and set a spawn at current position
        if (st.isAdmin()) {
            int barY = top + PANEL_H - 32;
            createNameBox(left + 12, barY + 1, 166, I18n.get("gui.breachable.hint.spawn_name"));

            this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.btn.add_atk_here"), b -> {
                send("ADD_ATK_SPAWN", consumeDraftName(), "");
            }).bounds(left + 182, barY, 93, 20).build());

            this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.btn.add_def_here"), b -> {
                send("ADD_DEF_SPAWN", consumeDraftName(), "");
            }).bounds(left + 279, barY, 93, 20).build());
        }
    }

    private static int getBanVoteCount(MatchSyncPayload st, String key) {
        String prefix = key + ":";
        for (String entry : st.teamBanVotes()) {
            if (entry.startsWith(prefix)) {
                try { return Integer.parseInt(entry.substring(prefix.length())); } catch (NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    private void buildStatsTab(int y) {
        if (CareerStatsClientState.getLatest() == null) {
            send("REQUEST_STATS", statsSortMode, "");
        }

        // Top Sub-View Toggle: PLAYERS | OP: SELF | OP: GLOBAL + Refresh
        String[] subKeys = {
                "gui.breachable.stats.view_players",
                "gui.breachable.stats.view_op_self",
                "gui.breachable.stats.view_op_global"
        };
        int vx = left + 12;
        int vy = y + 1;
        for (int i = 0; i < subKeys.length; i++) {
            final int viewIdx = i;
            boolean active = (statsSubView == i);
            String lbl = (active ? "§b▶ " : "§7") + I18n.get(subKeys[i]);
            this.addRenderableWidget(Button.builder(Component.literal(lbl), b -> {
                if (statsSubView != viewIdx) {
                    statsSubView = viewIdx;
                    statsScrollRow = 0;
                    rebuildTabWidgets();
                }
            }).bounds(vx, vy, 110, 15).build());
            vx += 113;
        }
        this.addRenderableWidget(Button.builder(Component.literal("§b↻"), b -> send("REQUEST_STATS", statsSortMode, ""))
                .bounds(left + PANEL_W - 30, vy, 18, 15).build());

        int btnY = y + 65;
        int bx = left + 12;
        if (statsSubView == 0) {
            String[][] sorts = {
                    {"POINTS", "gui.breachable.stats.sort_points"},
                    {"KILLS", "gui.breachable.stats.sort_kills"},
                    {"KD", "gui.breachable.stats.sort_kd"},
                    {"WINS", "gui.breachable.stats.sort_wins"}
            };
            for (String[] s : sorts) {
                final String mode = s[0];
                boolean active = mode.equals(statsSortMode);
                String lbl = (active ? "§b★ " : "§7") + I18n.get(s[1]);
                this.addRenderableWidget(Button.builder(Component.literal(lbl), b -> {
                    statsSortMode = mode;
                    statsScrollRow = 0;
                    send("REQUEST_STATS", mode, "");
                    rebuildTabWidgets();
                }).bounds(bx, btnY, 86, 15).build());
                bx += 90;
            }
        } else {
            String[][] opSorts = {
                    {"PLAYED", "gui.breachable.stats.op_sort_played"},
                    {"MOST_WON", "gui.breachable.stats.op_sort_most_won"},
                    {"LEAST_WON", "gui.breachable.stats.op_sort_least_won"},
                    {"KD", "gui.breachable.stats.sort_kd"}
            };
            for (String[] s : opSorts) {
                final String mode = s[0];
                boolean active = mode.equals(opStatsSortMode);
                String lbl = (active ? "§6★ " : "§7") + I18n.get(s[1]);
                this.addRenderableWidget(Button.builder(Component.literal(lbl), b -> {
                    opStatsSortMode = mode;
                    statsScrollRow = 0;
                    rebuildTabWidgets();
                }).bounds(bx, btnY, 86, 15).build());
                bx += 90;
            }
        }
    }

    private void buildAdminTab(MatchSyncPayload st, int y) {
        createNameBox(left + 12, y + 14, 184, I18n.get("gui.breachable.hint.admin_name"));

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.btn.add_arena"), b -> {
            send("CREATE_ARENA", consumeDraftName(), "");
        }).bounds(left + 200, y + 13, 82, 20).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.breachable.btn.switch_arena"), b -> {
            List<String> list = st.arenaNames();
            if (list.size() > 1) {
                int idx = list.indexOf(st.selectedArena());
                String next = list.get((idx + 1) % list.size());
                send("SELECT_ARENA", next, "");
            }
        }).bounds(left + 286, y + 13, 86, 20).build());

        int row2 = y + 37;
        this.addRenderableWidget(Button.builder(
                Component.translatable(st.hasLobby() ? "gui.breachable.btn.lobby_set_short" : "gui.breachable.btn.lobby_add_short"),
                b -> send("SET_LOBBY", "", "")
        ).bounds(left + 12, row2, 78, 19).build());

        String shortGameMode = "ELIMINATION".equals(st.gameMode()) ? "ELIM" : st.gameMode();
        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.breachable.btn.mode", shortGameMode),
                b -> send("TOGGLE_MODE", "", "")
        ).bounds(left + 94, row2, 86, 19).build());

        boolean globalOverridden = !"ARENA".equalsIgnoreCase(st.globalSiteOverride());
        boolean usingPairs = st.effectiveUseSitePairs();
        String siteModeBtnText;
        if (globalOverridden) {
            siteModeBtnText = (usingPairs ? "§bPAIRS" : "§eLEGACY") + " §6[CFG]";
        } else {
            siteModeBtnText = usingPairs
                    ? I18n.get("gui.breachable.btn.site_mode_pairs")
                    : I18n.get("gui.breachable.btn.site_mode_legacy");
        }
        this.addRenderableWidget(Button.builder(
                Component.literal(siteModeBtnText),
                b -> {
                    if (!globalOverridden) {
                        adminSubMode = usingPairs ? 1 : 0;
                        sitePage = 0;
                    }
                    send("TOGGLE_SITE_MODE", "", "");
                }
        ).bounds(left + 184, row2, 116, 19).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.breachable.btn.delete_arena_short"),
                b -> send("DELETE_ARENA", st.selectedArena(), "")
        ).bounds(left + 304, row2, 68, 19).build());

        int row3 = y + 60;
        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.breachable.btn.add_atk_count", st.atkSpawnNames().size()),
                b -> send("ADD_ATK_SPAWN", consumeDraftName(), "")
        ).bounds(left + 12, row3, 148, 19).build());

        this.addRenderableWidget(Button.builder(Component.literal("§cCLR"), b -> send("CLEAR_ATK_SPAWNS", "", ""))
                .bounds(left + 162, row3, 28, 19).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.breachable.btn.add_def_count", st.defSpawnNames().size()),
                b -> send("ADD_DEF_SPAWN", consumeDraftName(), "")
        ).bounds(left + 196, row3, 146, 19).build());

        this.addRenderableWidget(Button.builder(Component.literal("§cCLR"), b -> send("CLEAR_DEF_SPAWNS", "", ""))
                .bounds(left + 344, row3, 28, 19).build());

        int row4 = y + 83;
        // 3-way Editor switcher: Site Pairs | Legacy Sites | Default Cams (★ marks active arena site mode)
        String pairsStar = st.effectiveUseSitePairs() ? "§a★" : "";
        String legacyStar = !st.effectiveUseSitePairs() ? "§a★" : "";
        this.addRenderableWidget(Button.builder(
                Component.literal((adminSubMode == 0 ? "§b▶" : "§7") + pairsStar + "Pairs(" + st.sitePairSummaries().size() + ")"),
                b -> { adminSubMode = 0; sitePage = 0; rebuildTabWidgets(); }
        ).bounds(left + 12, row4, 82, 19).build());

        this.addRenderableWidget(Button.builder(
                Component.literal((adminSubMode == 1 ? "§e▶" : "§7") + legacyStar + "Sites(" + st.siteSummary().size() + ")"),
                b -> { adminSubMode = 1; sitePage = 0; rebuildTabWidgets(); }
        ).bounds(left + 97, row4, 78, 19).build());

        this.addRenderableWidget(Button.builder(
                Component.literal(adminSubMode == 2 ? "§3▶ Cams (" + st.defaultCamNames().size() + ")" : "§7Cams (" + st.defaultCamNames().size() + ")"),
                b -> { adminSubMode = 2; sitePage = 0; rebuildTabWidgets(); }
        ).bounds(left + 178, row4, 78, 19).build());

        if (adminSubMode == 0) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.breachable.btn.add_site_pair"),
                    b -> {
                        String pName = consumeDraftName();
                        if (!pName.isEmpty()) selectedAdminSitePair = ArenaData.sanitizeId(pName);
                        send("CREATE_SITE_PAIR", pName, "");
                    }
            ).bounds(left + 260, row4, 112, 19).build());

            List<String> pairs = st.sitePairSummaries();
            // Auto-select first pair if selection is empty/missing
            boolean selValid = false;
            for (String raw : pairs) {
                String pn = raw.split("\\|")[0];
                if (pn.equalsIgnoreCase(selectedAdminSitePair)) {
                    selectedAdminSitePair = pn;
                    selValid = true;
                    break;
                }
            }
            if (!selValid) {
                selectedAdminSitePair = pairs.isEmpty() ? "" : pairs.get(0).split("\\|")[0];
            }

            // Pair selector chips (top row of 3, paged)
            int maxPage = Math.max(0, (pairs.size() - 1) / 3);
            sitePage = Math.max(0, Math.min(sitePage, maxPage));
            int startIdx = sitePage * 3;
            int endIdx = Math.min(pairs.size(), startIdx + 3);
            int chipTop = y + 119;
            int chipW = 117;
            int chipGap = 5;
            for (int i = startIdx; i < endIdx; i++) {
                String[] parts = pairs.get(i).split("\\|");
                String pn = parts[0];
                boolean hasA = parts.length > 1 && "1".equals(parts[1]);
                boolean hasB = parts.length > 2 && "1".equals(parts[2]);
                String spCnt = parts.length > 3 ? parts[3] : "0";
                boolean sel = pn.equalsIgnoreCase(selectedAdminSitePair);
                int col = i - startIdx;
                int cx = left + 12 + col * (chipW + chipGap);
                String status = (hasA ? "§aA" : "§8A") + (hasB ? "§aB" : "§8B") + " §7S" + spCnt;
                String trimmed = this.font.plainSubstrByWidth(pn, chipW - 44);
                this.addRenderableWidget(Button.builder(
                        Component.literal((sel ? "§b▶" : "§f") + trimmed + " " + status),
                        b -> { selectedAdminSitePair = pn; rebuildTabWidgets(); }
                ).bounds(cx, chipTop, chipW, 18).build());
            }

            // Action bar for the selected Site Pair: Set A | Set B | +DEF Spawn | Delete Pair
            if (!selectedAdminSitePair.isEmpty()) {
                int actY = chipTop + 22;
                final String targetPair = selectedAdminSitePair;
                this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.breachable.btn.pair_set_a"),
                        b -> send("SET_PAIR_SITE_A", targetPair, "")
                ).bounds(left + 12, actY, 82, 18).build());

                this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.breachable.btn.pair_set_b"),
                        b -> send("SET_PAIR_SITE_B", targetPair, "")
                ).bounds(left + 98, actY, 82, 18).build());

                this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.breachable.btn.pair_add_spawn"),
                        b -> send("ADD_PAIR_SPAWN", targetPair, "")
                ).bounds(left + 184, actY, 108, 18).build());

                this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.breachable.btn.pair_delete"),
                        b -> {
                            send("DELETE_SITE_PAIR", targetPair, "");
                            selectedAdminSitePair = "";
                        }
                ).bounds(left + 296, actY, 76, 18).build());
            }
        } else if (adminSubMode == 2) {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.breachable.btn.add_default_cam"),
                    b -> send("ADD_DEFAULT_CAM", consumeDraftName(), "")
            ).bounds(left + 260, row4, 82, 19).build());

            this.addRenderableWidget(Button.builder(Component.literal("§cCLR"), b -> send("CLEAR_DEFAULT_CAMS", "", ""))
                    .bounds(left + 344, row4, 28, 19).build());

            List<String> cams = st.defaultCamNames();
            int maxPage = Math.max(0, (cams.size() - 1) / 6);
            sitePage = Math.max(0, Math.min(sitePage, maxPage));
            int startIdx = sitePage * 6;
            int endIdx = Math.min(cams.size(), startIdx + 6);
            int chipTop = y + 119;
            int chipW = 117;
            int chipGap = 5;
            for (int i = startIdx; i < endIdx; i++) {
                final int camIdx = i;
                int rel = i - startIdx;
                int col = rel % 3;
                int row = rel / 3;
                int cx = left + 12 + col * (chipW + chipGap);
                int cy = chipTop + row * 21;
                String shortName = extractSiteName(cams.get(i));
                String trimmed = this.font.plainSubstrByWidth(shortName, chipW - 26);
                this.addRenderableWidget(Button.builder(
                        Component.literal("§3📷 " + trimmed + " §c✕"),
                        b -> send("DELETE_DEFAULT_CAM", String.valueOf(camIdx), "")
                ).bounds(cx, cy, chipW, 18).build());
            }
        } else {
            this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.breachable.btn.add_site_name"),
                    b -> send("ADD_SITE", consumeDraftName(), "")
            ).bounds(left + 260, row4, 82, 19).build());

            this.addRenderableWidget(Button.builder(Component.literal("§cCLR"), b -> send("CLEAR_SITES", "", ""))
                    .bounds(left + 344, row4, 28, 19).build());

            List<String> sites = st.siteSummary();
            int maxPage = Math.max(0, (sites.size() - 1) / 6);
            sitePage = Math.max(0, Math.min(sitePage, maxPage));
            int startIdx = sitePage * 6;
            int endIdx = Math.min(sites.size(), startIdx + 6);

            int chipTop = y + 119;
            int chipW = 117;
            int chipGap = 5;
            for (int i = startIdx; i < endIdx; i++) {
                final int siteIdx = i;
                int rel = i - startIdx;
                int col = rel % 3;
                int row = rel / 3;
                int cx = left + 12 + col * (chipW + chipGap);
                int cy = chipTop + row * 21;

                String shortName = extractSiteName(sites.get(i));
                String trimmed = this.font.plainSubstrByWidth(shortName, chipW - 26);
                this.addRenderableWidget(Button.builder(
                        Component.literal("§e" + trimmed + " §c✕"),
                        b -> send("DELETE_SITE", String.valueOf(siteIdx), "")
                ).bounds(cx, cy, chipW, 18).build());
            }
        }
        int maxPage = switch (adminSubMode) {
            case 0 -> Math.max(0, (st.sitePairSummaries().size() - 1) / 3);
            case 2 -> Math.max(0, (st.defaultCamNames().size() - 1) / 6);
            default -> Math.max(0, (st.siteSummary().size() - 1) / 6);
        };

        if (maxPage > 0) {
            int navY = y + 104;
            Button prev = Button.builder(Component.literal("◀"), b -> {
                if (sitePage > 0) {
                    sitePage--;
                    rebuildTabWidgets();
                }
            }).bounds(left + PANEL_W - 48, navY, 16, 13).build();
            prev.active = sitePage > 0;
            this.addRenderableWidget(prev);

            Button next = Button.builder(Component.literal("▶"), b -> {
                if (sitePage < maxPage) {
                    sitePage++;
                    rebuildTabWidgets();
                }
            }).bounds(left + PANEL_W - 28, navY, 16, 13).build();
            next.active = sitePage < maxPage;
            this.addRenderableWidget(next);
        }

        int row5 = top + PANEL_H - 30;
        boolean running = !st.phase().equals("LOBBY");
        this.addRenderableWidget(Button.builder(
                Component.translatable(running ? "gui.breachable.btn.stop_match" : "gui.breachable.btn.start_match"),
                b -> send(running ? "STOP_MATCH" : "START_MATCH", "", "")
        ).bounds(left + 12, row5, 174, 22).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("gui.breachable.btn.run_reset"),
                b -> send("RESET_MAP", "", "")
        ).bounds(left + 198, row5, 174, 22).build());
    }

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, 0xA8070B10);
        gg.fill(left - 1, top - 1, left + PANEL_W + 1, top + PANEL_H + 1, 0xCC33CCEE);
        gg.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE111720);
        gg.fill(left, top, left + PANEL_W, top + 24, 0xFF182230);
        gg.fill(left, top + 24, left + PANEL_W, top + 25, 0x8833CCEE);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        checkForSyncRefresh();
        super.render(gg, mouseX, mouseY, partialTick);

        MatchSyncPayload st = MatchClientState.getLatest();
        String arenaLbl = (st == null || st.selectedArena().isEmpty()) ? I18n.get("gui.breachable.no_arena") : st.selectedArena();
        String phaseLbl = st == null ? "LOADING" : st.phase();
        if (st != null && (st.phase().equals("CHOOSING") || st.phase().equals("BANNING") || st.phase().equals("MAP_SELECT"))) {
            int elapsed = (int) Math.max(0L, (System.currentTimeMillis() - MatchClientState.getLastUpdateMs()) / 1000L);
            int liveSecs = Math.max(0, st.timeLeftSeconds() - elapsed);
            if (st.phase().equals("MAP_SELECT")) {
                phaseLbl = "§e" + I18n.get("gui.breachable.phase.map_select", liveSecs);
            } else if (st.phase().equals("BANNING")) {
                phaseLbl = "§c" + I18n.get("gui.breachable.phase.banning", liveSecs);
            } else {
                phaseLbl = "§e" + I18n.get("gui.breachable.phase.choosing", liveSecs);
            }
        }
        gg.drawString(this.font, "§bBREACHABLE §7| §f" + arenaLbl + " §7[" + phaseLbl + "§7]", left + 10, top + 8, 0xFFFFFF);

        if (st == null) {
            gg.drawCenteredString(this.font, Component.translatable("gui.breachable.loading"), left + PANEL_W / 2, top + 120, 0xAAAAAA);
            return;
        }

        int y = top + 56;

        if (activeTab == 0) {
            String scoreLine = I18n.get("gui.breachable.score_line", st.atkScore(), st.defScore(), st.gameMode(), (st.myKit().isEmpty() ? "Auto" : st.myKit()));
            gg.drawString(this.font, scoreLine, left + 12, y + 6, 0xFFFFFF);

            int colW = 86;
            int gap = 5;
            int colH = st.isAdmin() ? 94 : 114;
            drawTeamColumn(gg, left + 12, y + 50, colW, colH, I18n.get("gui.breachable.col.atk", st.atkPlayers().size()), st.atkPlayers(), 0x55FFAA00);
            drawTeamColumn(gg, left + 12 + (colW + gap), y + 50, colW, colH, I18n.get("gui.breachable.col.def", st.defPlayers().size()), st.defPlayers(), 0x5533CCFF);
            drawTeamColumn(gg, left + 12 + (colW + gap) * 2, y + 50, colW, colH, I18n.get("gui.breachable.col.spec", st.specPlayers().size()), st.specPlayers(), 0x44888888);
            drawTeamColumn(gg, left + 12 + (colW + gap) * 3, y + 50, colW, colH, I18n.get("gui.breachable.col.na", st.naPlayers().size()), st.naPlayers(), 0x55AA66CC);

            if (st.isAdmin()) {
                int botRowY = y + 148;
                gg.fill(left + 32, botRowY, left + 166, botRowY + 17, 0xCC0D141D);
                gg.drawCenteredString(this.font, I18n.get("gui.breachable.bots.atk_count", st.atkBotCount()), left + 99, botRowY + 4, 0xFFCC55);
                gg.fill(left + 218, botRowY, left + 352, botRowY + 17, 0xCC0D141D);
                gg.drawCenteredString(this.font, I18n.get("gui.breachable.bots.def_count", st.defBotCount()), left + 285, botRowY + 4, 0x55DDFF);
            }
        } else if (activeTab == 1 && st.phase().equals("MAP_SELECT")) {
            boolean isBan = "BAN".equalsIgnoreCase(st.mapSelectMode());
            gg.drawCenteredString(this.font,
                    Component.translatable(isBan ? "gui.breachable.map_select.header_ban" : "gui.breachable.map_select.header_vote"),
                    left + PANEL_W / 2, y + 12, isBan ? 0xFF7766 : 0x66EEFF);
            gg.drawCenteredString(this.font,
                    Component.translatable(isBan ? "gui.breachable.map_select.sub_ban" : "gui.breachable.map_select.sub_vote"),
                    left + PANEL_W / 2, y + 26, 0xAAAAAA);
            String myVoteLbl = st.myMapVote().isEmpty() ? "§7—" : ((isBan ? "§c" : "§a") + st.myMapVote());
            gg.drawCenteredString(this.font, I18n.get("gui.breachable.map_select.your_vote", myVoteLbl),
                    left + PANEL_W / 2, y + 114, 0xFFFFFF);
        } else if (activeTab == 1) {
            boolean isBanning = st.phase().equals("BANNING");
            String headerText;
            if (isBanning) {
                headerText = I18n.get("gui.breachable.bans.header");
            } else {
                String headerKey = st.uniqueKitsPerTeam() ? "gui.breachable.kits.header_unique" : "gui.breachable.kits.header";
                headerText = I18n.get(headerKey);
            }
            gg.drawString(this.font, headerText, left + 12, y + 4, isBanning ? 0xFF7777 : 0xCCCCCC);
            if (st.kitNames().isEmpty()) {
                gg.drawCenteredString(this.font, Component.translatable("gui.breachable.kits.empty"), left + PANEL_W / 2, y + 72, 0x999999);
            } else {
                int visibleRows = getKitVisibleRows(st);
                int maxScroll = getKitMaxScroll(st);
                if (maxScroll > 0) {
                    int listTop = y + 18;
                    int listH = visibleRows * 23 - 3;
                    int totalRows = (st.kitNames().size() + 1) / 2;
                    drawScrollbar(gg, listTop + 18, listTop + listH - 18, kitScrollRow, maxScroll, visibleRows, totalRows);

                    int firstShown = kitScrollRow * 2 + 1;
                    int lastShown = Math.min(st.kitNames().size(), firstShown + visibleRows * 2 - 1);
                    String rangeTxt = "§7" + firstShown + "–" + lastShown + " / " + st.kitNames().size();
                    gg.drawString(this.font, rangeTxt, left + PANEL_W - 10 - this.font.width(rangeTxt), listTop + listH + 4, 0x99AABB);
                }
            }
            if (isBanning) {
                String myVoteLabel = "__NONE__".equals(st.myBanVote())
                        ? "§7—"
                        : ("".equals(st.myBanVote()) ? "§a" + I18n.get("gui.breachable.btn.no_ban") : "§c" + st.myBanVote());
                gg.drawString(this.font, I18n.get("gui.breachable.bans.your_vote", myVoteLabel), left + 170, top + PANEL_H - 24, 0xFFFFFF);
            } else if (st.isAdmin()) {
                gg.drawString(this.font, I18n.get("gui.breachable.kits.name_label"), left + 12, top + PANEL_H - 44, 0x99BBCC);
            } else {
                renderSelectedKitDescriptionBar(gg, st);
            }
            renderHoveredKitTooltip(gg, st, y, mouseX, mouseY);
        } else if (activeTab == 2) {
            String viewTeam = resolvedSpawnViewTeam(st);
            boolean defSiteVoting = isDefSiteVotingView(st, viewTeam);
            String teamText = defSiteVoting
                    ? I18n.get("gui.breachable.spawns.def_site_vote")
                    : I18n.get(viewTeam.equals("DEF") ? "gui.breachable.spawns.def_label" : "gui.breachable.spawns.atk_label");
            int listX = left + MAP_REL_X + MAP_SIZE + 8;
            gg.drawString(this.font, teamText, listX, y + 4, 0xFFFFFF);

            if (!defSiteVoting) {
                List<String> spawns = viewTeam.equals("DEF") ? st.defSpawnNames() : st.atkSpawnNames();
                if (spawns.isEmpty()) {
                    gg.drawString(this.font, I18n.get("gui.breachable.spawns.empty_short"), listX, y + 26, 0x999999);
                }
            }

            // Interactive top-down tactical arena map on the left
            renderArenaMap(gg, st, viewTeam, mouseX, mouseY);

            // Compact sites summary under the right-hand spawn list
            int siteY = top + PANEL_H - (st.isAdmin() ? 66 : 36);
            String sitesLine = st.siteSummary().isEmpty()
                    ? I18n.get("gui.breachable.sites.empty")
                    : I18n.get("gui.breachable.sites.header", st.siteSummary().size());
            gg.drawString(this.font, sitesLine, listX, siteY, 0xFFDD66);
            if (!st.siteSummary().isEmpty()) {
                String compact = st.siteSummary().get(0);
                if (st.siteSummary().size() > 1) compact += " | " + st.siteSummary().get(1);
                if (compact.length() > 32) compact = compact.substring(0, 32) + "...";
                gg.drawString(this.font, "§7" + compact, listX, siteY + 10, 0xCCCCCC);
            }
            if (st.isAdmin()) {
                gg.drawString(this.font, I18n.get("gui.breachable.spawns.name_label"), left + 12, top + PANEL_H - 44, 0x99BBCC);
            }
        } else if (activeTab == 3) {
            renderStatsTab(gg, y);
        } else if (activeTab == 4) {
            gg.drawString(this.font, I18n.get("gui.breachable.admin.active_arena", arenaLbl, st.arenaNames().size()), left + 12, y + 2, 0xFFFFFF);
            if (adminSubMode == 0) {
                int pCount = st.sitePairSummaries().size();
                String hdr = selectedAdminSitePair.isEmpty()
                        ? I18n.get("gui.breachable.admin.pairs_header", pCount)
                        : I18n.get("gui.breachable.admin.pairs_selected", selectedAdminSitePair, pCount);
                gg.drawString(this.font, hdr, left + 12, y + 107, 0x88DDFF);
                if (pCount == 0) {
                    gg.drawString(this.font, I18n.get("gui.breachable.admin.pairs_empty"), left + 12, y + 124, 0x8899AA);
                }
            } else if (adminSubMode == 2) {
                List<String> cams = st.defaultCamNames();
                gg.drawString(this.font, I18n.get("gui.breachable.admin.cams_header", cams.size()), left + 12, y + 107, 0x66EEFF);
                if (cams.isEmpty()) {
                    gg.drawString(this.font, I18n.get("gui.breachable.admin.cams_empty"), left + 12, y + 124, 0x8899AA);
                }
            } else {
                List<String> sites = st.siteSummary();
                gg.drawString(this.font, I18n.get("gui.breachable.admin.sites_header", sites.size()), left + 12, y + 107, 0xCCCCCC);
                if (sites.isEmpty()) {
                    gg.drawString(this.font, I18n.get("gui.breachable.none"), left + 12, y + 122, 0x888888);
                    gg.drawString(this.font, I18n.get("gui.breachable.admin.tip"), left + 12, y + 138, 0x88CCDD);
                } else {
                    renderHoveredSiteTooltip(gg, sites, y, mouseX, mouseY);
                }
            }
        }
    }

    private List<CareerStatsPayload.OperatorRow> getSortedOperatorRows(CareerStatsPayload cp) {
        List<CareerStatsPayload.OperatorRow> src = (statsSubView == 1) ? cp.selfOperators() : cp.globalOperators();
        List<CareerStatsPayload.OperatorRow> sorted = new ArrayList<>(src);
        switch (opStatsSortMode) {
            case "MOST_WON" -> sorted.sort(java.util.Comparator
                    .comparingDouble(CareerStatsPayload.OperatorRow::winRate).reversed()
                    .thenComparing(java.util.Comparator.comparingInt(CareerStatsPayload.OperatorRow::roundsWon).reversed())
                    .thenComparing(java.util.Comparator.comparingInt(CareerStatsPayload.OperatorRow::roundsPlayed).reversed()));
            case "LEAST_WON" -> sorted.sort(java.util.Comparator
                    .comparingDouble(CareerStatsPayload.OperatorRow::winRate)
                    .thenComparing(java.util.Comparator.comparingInt(CareerStatsPayload.OperatorRow::roundsWon))
                    .thenComparing(java.util.Comparator.comparingInt(CareerStatsPayload.OperatorRow::roundsPlayed).reversed()));
            case "KD" -> sorted.sort(java.util.Comparator
                    .comparingDouble(CareerStatsPayload.OperatorRow::kdRatio).reversed()
                    .thenComparing(java.util.Comparator.comparingInt(CareerStatsPayload.OperatorRow::kills).reversed()));
            default -> sorted.sort(java.util.Comparator
                    .comparingInt(CareerStatsPayload.OperatorRow::roundsPlayed).reversed()
                    .thenComparing(java.util.Comparator.comparingDouble(CareerStatsPayload.OperatorRow::winRate).reversed()));
        }
        return sorted;
    }

    private void renderStatsTab(GuiGraphics gg, int y) {
        CareerStatsPayload cp = CareerStatsClientState.getLatest();
        if (cp == null) {
            gg.drawCenteredString(this.font, I18n.get("gui.breachable.stats.loading"), left + PANEL_W / 2, y + 86, 0x88AABB);
            return;
        }

        int cardX0 = left + 12;
        int cardX1 = left + PANEL_W - 12;
        int cardY0 = y + 19;
        int cardY1 = y + 61;

        if (statsSubView == 0) {
            // Personal Lifetime Round Stats card
            CareerStatsPayload.PlayerRow me = cp.selfRow();
            gg.fill(cardX0 - 1, cardY0 - 1, cardX1 + 1, cardY1 + 1, 0x8833CCEE);
            gg.fill(cardX0, cardY0, cardX1, cardY1, 0xDD0B121B);

            gg.drawString(this.font, I18n.get("gui.breachable.stats.your_profile", me.name()), cardX0 + 6, cardY0 + 3, 0xFFFFFF);
            double winPct = me.roundsPlayed() > 0 ? (me.roundsWon() * 100.0 / me.roundsPlayed()) : 0.0;
            String line1 = "§ePTS: §f" + me.points()
                    + "   §aK/D/A: §f" + me.kills() + "§7/§c" + me.deaths() + "§7/§e" + me.assists()
                    + "   §bK/D: §f" + String.format("%.2f", me.kdRatio())
                    + "   §eMVP: §f" + me.mvps();
            String line2 = "§6" + I18n.get("gui.breachable.stats.rounds_short") + ": §f" + me.roundsWon() + "/" + me.roundsPlayed()
                    + " §7(" + String.format("%.0f%%", winPct) + ")"
                    + "   §d" + I18n.get("gui.breachable.stats.matches_short") + ": §f" + me.matchesWon() + "/" + me.matchesPlayed()
                    + "   §7P/D: §f" + me.plants() + "/" + me.defuses();
            gg.drawString(this.font, line1, cardX0 + 6, cardY0 + 16, 0xEEEEEE);
            gg.drawString(this.font, line2, cardX0 + 6, cardY0 + 29, 0xCCCCCC);

            int tableTop = y + 84;
            gg.fill(cardX0, tableTop, cardX1, tableTop + 13, 0xFF182536);
            gg.drawString(this.font, "§7#", cardX0 + 4, tableTop + 3, 0xAAAAAA);
            gg.drawString(this.font, "§7" + I18n.get("hud.breachable.summary.col_player"), cardX0 + 24, tableTop + 3, 0xAAAAAA);
            gg.drawString(this.font, "§ePTS", cardX0 + 148, tableTop + 3, 0xFFDD66);
            gg.drawString(this.font, "§aK/D/A", cardX0 + 194, tableTop + 3, 0x66EE88);
            gg.drawString(this.font, "§bK/D", cardX0 + 252, tableTop + 3, 0x55DDFF);
            gg.drawString(this.font, "§6WINS", cardX0 + 292, tableTop + 3, 0xFFBB44);
            gg.drawString(this.font, "§eMVP", cardX0 + 332, tableTop + 3, 0xFFEE66);

            List<CareerStatsPayload.PlayerRow> rows = cp.leaderboard();
            if (rows.isEmpty()) {
                gg.drawCenteredString(this.font, I18n.get("gui.breachable.stats.empty"), left + PANEL_W / 2, tableTop + 36, 0x888888);
                return;
            }

            int visible = 8;
            int maxScroll = Math.max(0, rows.size() - visible);
            statsScrollRow = Math.max(0, Math.min(statsScrollRow, maxScroll));
            int endIdx = Math.min(rows.size(), statsScrollRow + visible);

            int ry = tableTop + 15;
            for (int i = statsScrollRow; i < endIdx; i++) {
                CareerStatsPayload.PlayerRow r = rows.get(i);
                boolean isSelf = r.name().equalsIgnoreCase(me.name());
                int rowBg = isSelf ? 0xAA163348 : ((i % 2 == 0) ? 0xAA0C131C : 0xAA101925);
                gg.fill(cardX0, ry, cardX1, ry + 12, rowBg);

                String rankCol = (i == 0) ? "§e" : (i == 1 ? "§f" : (i == 2 ? "§6" : "§7"));
                gg.drawString(this.font, rankCol + "#" + (i + 1), cardX0 + 4, ry + 2, 0xFFFFFF);
                String pName = this.font.plainSubstrByWidth(r.name(), 116);
                gg.drawString(this.font, (isSelf ? "§b" : "§f") + pName, cardX0 + 24, ry + 2, 0xFFFFFF);
                gg.drawString(this.font, "§e" + r.points(), cardX0 + 148, ry + 2, 0xFFEE66);
                gg.drawString(this.font, "§a" + r.kills() + "§7/§c" + r.deaths() + "§7/§e" + r.assists(), cardX0 + 194, ry + 2, 0xFFFFFF);
                gg.drawString(this.font, "§b" + String.format("%.2f", r.kdRatio()), cardX0 + 252, ry + 2, 0x55DDFF);
                gg.drawString(this.font, "§6" + r.roundsWon() + "§7/" + r.roundsPlayed(), cardX0 + 292, ry + 2, 0xFFBB44);
                gg.drawString(this.font, "§e" + r.mvps(), cardX0 + 332, ry + 2, 0xFFEE66);
                ry += 13;
            }
            return;
        }

        // Operator Stats Screen (Self OR Global): Highlights card + Sortable Operator Table!
        List<CareerStatsPayload.OperatorRow> opRows = getSortedOperatorRows(cp);
        gg.fill(cardX0 - 1, cardY0 - 1, cardX1 + 1, cardY1 + 1, 0x88FFAA33);
        gg.fill(cardX0, cardY0, cardX1, cardY1, 0xDD0E131B);

        String scopeHdr = I18n.get(statsSubView == 1
                ? "gui.breachable.stats.op_header_self"
                : "gui.breachable.stats.op_header_global");
        gg.drawString(this.font, scopeHdr, cardX0 + 6, cardY0 + 3, 0xFFDD66);

        if (!opRows.isEmpty()) {
            CareerStatsPayload.OperatorRow mostPlayed = opRows.stream()
                    .max(java.util.Comparator.comparingInt(CareerStatsPayload.OperatorRow::roundsPlayed))
                    .orElse(opRows.get(0));
            CareerStatsPayload.OperatorRow mostWon = opRows.stream()
                    .max(java.util.Comparator.comparingDouble(CareerStatsPayload.OperatorRow::winRate)
                            .thenComparingInt(CareerStatsPayload.OperatorRow::roundsWon))
                    .orElse(opRows.get(0));
            CareerStatsPayload.OperatorRow leastWon = opRows.stream()
                    .min(java.util.Comparator.comparingDouble(CareerStatsPayload.OperatorRow::winRate)
                            .thenComparingInt(CareerStatsPayload.OperatorRow::roundsWon))
                    .orElse(opRows.get(0));
            CareerStatsPayload.OperatorRow bestKd = opRows.stream()
                    .max(java.util.Comparator.comparingDouble(CareerStatsPayload.OperatorRow::kdRatio)
                            .thenComparingInt(CareerStatsPayload.OperatorRow::kills))
                    .orElse(opRows.get(0));

            String hl1 = I18n.get("gui.breachable.stats.op_most_played", shortOp(mostPlayed.kitName()), mostPlayed.roundsPlayed())
                    + "   " + I18n.get("gui.breachable.stats.op_best_kd", shortOp(bestKd.kitName()), String.format("%.2f", bestKd.kdRatio()));
            String hl2 = I18n.get("gui.breachable.stats.op_most_won", shortOp(mostWon.kitName()), String.format("%.0f%%", mostWon.winRate()))
                    + "   " + I18n.get("gui.breachable.stats.op_least_won", shortOp(leastWon.kitName()), String.format("%.0f%%", leastWon.winRate()));
            gg.drawString(this.font, hl1, cardX0 + 6, cardY0 + 16, 0xEEEEEE);
            gg.drawString(this.font, hl2, cardX0 + 6, cardY0 + 29, 0xCCCCCC);
        } else {
            gg.drawString(this.font, I18n.get("gui.breachable.stats.op_empty"), cardX0 + 6, cardY0 + 20, 0x888888);
        }

        int tableTop = y + 84;
        gg.fill(cardX0, tableTop, cardX1, tableTop + 13, 0xFF1A2230);
        gg.drawString(this.font, "§7#", cardX0 + 4, tableTop + 3, 0xAAAAAA);
        gg.drawString(this.font, "§7" + I18n.get("gui.breachable.stats.col_operator"), cardX0 + 24, tableTop + 3, 0xAAAAAA);
        gg.drawString(this.font, "§e" + I18n.get("gui.breachable.stats.col_played"), cardX0 + 134, tableTop + 3, 0xFFDD66);
        gg.drawString(this.font, "§6WIN%", cardX0 + 178, tableTop + 3, 0xFFBB44);
        gg.drawString(this.font, "§bK/D", cardX0 + 236, tableTop + 3, 0x55DDFF);
        gg.drawString(this.font, "§aK/D/A", cardX0 + 276, tableTop + 3, 0x66EE88);
        gg.drawString(this.font, "§7DMG", cardX0 + 332, tableTop + 3, 0xCCCCCC);

        if (opRows.isEmpty()) {
            gg.drawCenteredString(this.font, I18n.get("gui.breachable.stats.op_empty"), left + PANEL_W / 2, tableTop + 36, 0x888888);
            return;
        }

        int visible = 8;
        int maxScroll = Math.max(0, opRows.size() - visible);
        statsScrollRow = Math.max(0, Math.min(statsScrollRow, maxScroll));
        int endIdx = Math.min(opRows.size(), statsScrollRow + visible);

        int ry = tableTop + 15;
        for (int i = statsScrollRow; i < endIdx; i++) {
            CareerStatsPayload.OperatorRow r = opRows.get(i);
            int rowBg = (i % 2 == 0) ? 0xAA0C131C : 0xAA101925;
            gg.fill(cardX0, ry, cardX1, ry + 12, rowBg);

            String rankCol = (i == 0) ? "§e" : (i == 1 ? "§f" : (i == 2 ? "§6" : "§7"));
            gg.drawString(this.font, rankCol + "#" + (i + 1), cardX0 + 4, ry + 2, 0xFFFFFF);
            String kName = this.font.plainSubstrByWidth(r.kitName(), 104);
            gg.drawString(this.font, "§f" + kName, cardX0 + 24, ry + 2, 0xFFFFFF);
            gg.drawString(this.font, "§e" + r.roundsPlayed(), cardX0 + 138, ry + 2, 0xFFEE66);
            String winCol = r.winRate() >= 55.0 ? "§a" : (r.winRate() <= 40.0 ? "§c" : "§6");
            gg.drawString(this.font, winCol + String.format("%.0f%%", r.winRate()) + " §8(" + r.roundsWon() + ")", cardX0 + 178, ry + 2, 0xFFFFFF);
            gg.drawString(this.font, "§b" + String.format("%.2f", r.kdRatio()), cardX0 + 236, ry + 2, 0x55DDFF);
            gg.drawString(this.font, "§a" + r.kills() + "§7/§c" + r.deaths() + "§7/§e" + r.assists(), cardX0 + 276, ry + 2, 0xFFFFFF);
            gg.drawString(this.font, "§7" + r.damage(), cardX0 + 332, ry + 2, 0xCCCCCC);
            ry += 13;
        }
    }

    private String shortOp(String s) {
        return s.length() > 12 ? s.substring(0, 11) + "…" : s;
    }

    private void renderArenaMap(GuiGraphics gg, MatchSyncPayload st, String viewTeam, int mouseX, int mouseY) {
        int mapX = left + MAP_REL_X;
        int mapY = top + MAP_REL_Y;

        // Tactical border & backdrop
        gg.fill(mapX - 1, mapY - 1, mapX + MAP_SIZE + 1, mapY + MAP_SIZE + 1, 0xCC33CCEE);
        gg.fill(mapX, mapY, mapX + MAP_SIZE, mapY + MAP_SIZE, 0xFF0A1017);

        ArenaMapPayload mp = ArenaMapClientState.getLatest();
        if (mp == null) {
            gg.drawCenteredString(this.font, I18n.get("gui.breachable.map.loading"), mapX + MAP_SIZE / 2, mapY + MAP_SIZE / 2 - 4, 0x88AABB);
            return;
        }

        ResourceLocation texId = ArenaMapClientTexture.getOrUpdateTexture(mp);
        if (texId != null) {
            gg.blit(texId, mapX, mapY, MAP_SIZE, MAP_SIZE, 0.0f, 0.0f, mp.gridSize(), mp.gridSize(), mp.gridSize(), mp.gridSize());
        }

        // Subtle tactical coordinate grid overlay
        for (int g = 1; g < 4; g++) {
            int offset = (MAP_SIZE * g) / 4;
            gg.fill(mapX + offset, mapY, mapX + offset + 1, mapY + MAP_SIZE, 0x2288CCEE);
            gg.fill(mapX, mapY + offset, mapX + MAP_SIZE, mapY + offset + 1, 0x2288CCEE);
        }

        // North compass tag
        gg.fill(mapX + 2, mapY + 2, mapX + 13, mapY + 13, 0xAA081018);
        gg.drawString(this.font, "§bN", mapX + 5, mapY + 4, 0x55EEFF);

        // Draw Plant Sites (amber translucent zones + label)
        for (ArenaMapPayload.SitePin site : mp.sitePins()) {
            int sx = mapX + worldToMapPixel(site.x(), mp.minX(), mp.worldSpan());
            int sy = mapY + worldToMapPixel(site.z(), mp.minZ(), mp.worldSpan());
            int rPx = Mth.clamp((int) Math.round((site.radius() / mp.worldSpan()) * MAP_SIZE), 6, 22);

            int x0 = Mth.clamp(sx - rPx, mapX + 1, mapX + MAP_SIZE - 2);
            int y0 = Mth.clamp(sy - rPx, mapY + 1, mapY + MAP_SIZE - 2);
            int x1 = Mth.clamp(sx + rPx, mapX + 2, mapX + MAP_SIZE - 1);
            int y1 = Mth.clamp(sy + rPx, mapY + 2, mapY + MAP_SIZE - 1);

            gg.fill(x0, y0, x1, y1, 0x44FFAA22);
            gg.fill(x0, y0, x1, y0 + 1, 0xCCFFCC33);
            gg.fill(x0, y1 - 1, x1, y1, 0xCCFFCC33);
            gg.fill(x0, y0, x0 + 1, y1, 0xCCFFCC33);
            gg.fill(x1 - 1, y0, x1, y1, 0xCCFFCC33);

            String tag = site.name().length() > 3 ? site.name().substring(0, 3) : site.name();
            gg.drawCenteredString(this.font, "§e" + tag, (x0 + x1) / 2, (y0 + y1) / 2 - 4, 0xFFEE66);
        }

        boolean viewingDef = viewTeam.equals("DEF");
        boolean sameAsMyTeam = (viewingDef && st.myTeam().equals("DEF")) || (!viewingDef && !st.myTeam().equals("DEF"));

        // Draw inactive team's pins muted in the background (visible to admins / in lobby)
        List<ArenaMapPayload.MapPin> secondaryPins = viewingDef ? mp.atkPins() : mp.defPins();
        for (ArenaMapPayload.MapPin pin : secondaryPins) {
            int px = mapX + worldToMapPixel(pin.x(), mp.minX(), mp.worldSpan());
            int py = mapY + worldToMapPixel(pin.z(), mp.minZ(), mp.worldSpan());
            int col = viewingDef ? 0x88CC8822 : 0x882299BB;
            gg.fill(px - 2, py - 2, px + 3, py + 3, col);
        }

        // Draw selectable team's spawn pins on top with numbered markers
        List<ArenaMapPayload.MapPin> activePins = viewingDef ? mp.defPins() : mp.atkPins();
        ArenaMapPayload.MapPin hoveredPin = null;
        double bestHoverSq = 10.0 * 10.0;
        boolean blink = (System.currentTimeMillis() / 350L) % 2L == 0L;

        for (ArenaMapPayload.MapPin pin : activePins) {
            int px = mapX + worldToMapPixel(pin.x(), mp.minX(), mp.worldSpan());
            int py = mapY + worldToMapPixel(pin.z(), mp.minZ(), mp.worldSpan());
            boolean selected = sameAsMyTeam && (st.mySpawnIndex() == pin.index());

            double dx = mouseX - px;
            double dy = mouseY - py;
            double dSq = dx * dx + dy * dy;
            if (dSq <= bestHoverSq) {
                bestHoverSq = dSq;
                hoveredPin = pin;
            }

            if (selected) {
                int ring = blink ? 7 : 6;
                gg.fill(px - ring, py - ring, px + ring + 1, py - ring + 1, 0xFF55FF88);
                gg.fill(px - ring, py + ring, px + ring + 1, py + ring + 1, 0xFF55FF88);
                gg.fill(px - ring, py - ring, px - ring + 1, py + ring + 1, 0xFF55FF88);
                gg.fill(px + ring, py - ring, px + ring + 1, py + ring + 1, 0xFF55FF88);
            }

            int fillCol = selected ? 0xFF22DD66 : (viewingDef ? 0xFF22BBEE : 0xFFFF9911);
            gg.fill(px - 5, py - 5, px + 6, py + 6, 0xEE080D14);
            gg.fill(px - 4, py - 4, px + 5, py + 5, fillCol);
            gg.drawCenteredString(this.font, String.valueOf(pin.index() + 1), px + 1, py - 3, 0xFFFFFF);
        }

        // Compact map hint along bottom inside the map box
        if (hoveredPin != null) {
            String tip = "#" + (hoveredPin.index() + 1) + " " + hoveredPin.name() + " (Y=" + Mth.floor(hoveredPin.y()) + ")";
            int tw = this.font.width(tip);
            int tx = Mth.clamp(mouseX + 8, mapX + 2, mapX + MAP_SIZE - tw - 6);
            int ty = Mth.clamp(mouseY - 14, mapY + 2, mapY + MAP_SIZE - 14);
            gg.fill(tx - 3, ty - 2, tx + tw + 3, ty + 10, 0xEE0A121C);
            gg.fill(tx - 3, ty - 2, tx + tw + 3, ty - 1, 0xCC33CCEE);
            gg.drawString(this.font, tip, tx, ty, 0xFFFFFF);
        } else {
            String hint = I18n.get("gui.breachable.map.click_hint");
            gg.fill(mapX + 1, mapY + MAP_SIZE - 11, mapX + MAP_SIZE - 1, mapY + MAP_SIZE - 1, 0x99070D14);
            gg.drawCenteredString(this.font, hint, mapX + MAP_SIZE / 2, mapY + MAP_SIZE - 10, 0x99BBCC);
        }
    }

    private void renderSelectedKitDescriptionBar(GuiGraphics gg, MatchSyncPayload st) {
        int barY = top + PANEL_H - 34;
        gg.fill(left + 10, barY - 1, left + PANEL_W - 10, barY + 25, 0x7733CCEE);
        gg.fill(left + 11, barY, left + PANEL_W - 11, barY + 24, 0xCC0A1118);

        String myKit = st.myKit();
        int idx = myKit.isEmpty() ? -1 : st.kitNames().indexOf(myKit);
        if (idx < 0) {
            gg.drawString(this.font, I18n.get("gui.breachable.kits.hover_hint"), left + 16, barY + 8, 0x8899AA);
            return;
        }
        String desc = idx < st.kitDescriptions().size() ? st.kitDescriptions().get(idx) : "";
        gg.drawString(this.font, "§b" + myKit + (desc.isEmpty() ? " §7— " + I18n.get("gui.breachable.kits.no_desc") : ""), left + 16, barY + 3, 0xFFFFFF);
        if (!desc.isEmpty()) {
            String trimmed = this.font.plainSubstrByWidth(desc, PANEL_W - 34);
            gg.drawString(this.font, "§7" + trimmed, left + 16, barY + 13, 0xCCCCCC);
        }
    }

    private void renderHoveredKitTooltip(GuiGraphics gg, MatchSyncPayload st, int y, int mouseX, int mouseY) {
        List<String> names = st.kitNames();
        if (names.isEmpty()) return;

        int visibleRows = getKitVisibleRows(st);
        int maxScroll = getKitMaxScroll(st);
        boolean scrollable = maxScroll > 0;
        int listTop = y + 18;
        int bw = scrollable ? 171 : 176;
        int gap = scrollable ? 6 : 8;
        int startX = scrollable ? (left + 10) : (left + 12);
        int startIdx = kitScrollRow * 2;
        int endIdx = Math.min(names.size(), startIdx + visibleRows * 2);

        for (int i = startIdx; i < endIdx; i++) {
            int rel = i - startIdx;
            int col = rel % 2;
            int row = rel / 2;
            int bx = startX + col * (bw + gap);
            int by = listTop + row * 23;
            boolean isBanning = st.phase().equals("BANNING");
            int mainW = (!isBanning && st.isAdmin()) ? (bw - 56) : bw;

            if (mouseX >= bx && mouseX <= bx + mainW && mouseY >= by && mouseY <= by + 20) {
                String kName = names.get(i);
                String kTeam = i < st.kitTeams().size() ? st.kitTeams().get(i) : "ANY";
                String takenBy = i < st.kitTakenBy().size() ? st.kitTakenBy().get(i) : "";
                String desc = i < st.kitDescriptions().size() ? st.kitDescriptions().get(i) : "";

                String color = kTeam.equals("ATK") ? "§6" : (kTeam.equals("DEF") ? "§b" : "§a");
                List<FormattedCharSequence> lines = new ArrayList<>();
                lines.add(Component.literal(color + kName + " §7[" + kTeam + "]").getVisualOrderText());
                if (st.bannedKits().contains(kName)) {
                    lines.add(Component.translatable("msg.breachable.kit_banned", kName).getVisualOrderText());
                } else if (st.uniqueKitsPerTeam() && !takenBy.isEmpty()) {
                    lines.add(Component.translatable("msg.breachable.kit_taken", kName, takenBy).getVisualOrderText());
                }
                if (!desc.isEmpty()) {
                    lines.addAll(this.font.split(Component.literal("§f" + desc), 190));
                } else {
                    lines.add(Component.translatable("gui.breachable.kits.no_desc").getVisualOrderText());
                }
                gg.renderTooltip(this.font, lines, mouseX, mouseY);
                return;
            }
        }
    }

    private static String extractSiteName(String summary) {
        int idx = summary.indexOf(" (");
        return idx > 0 ? summary.substring(0, idx) : summary;
    }

    private void renderHoveredSiteTooltip(GuiGraphics gg, List<String> sites, int y, int mouseX, int mouseY) {
        int startIdx = sitePage * 6;
        int endIdx = Math.min(sites.size(), startIdx + 6);
        int chipTop = y + 119;
        int chipW = 117;
        int chipGap = 5;

        for (int i = startIdx; i < endIdx; i++) {
            int rel = i - startIdx;
            int col = rel % 3;
            int row = rel / 3;
            int cx = left + 12 + col * (chipW + chipGap);
            int cy = chipTop + row * 21;

            if (mouseX >= cx && mouseX <= cx + chipW && mouseY >= cy && mouseY <= cy + 18) {
                List<FormattedCharSequence> lines = new ArrayList<>();
                lines.add(Component.literal("§e" + sites.get(i)).getVisualOrderText());
                lines.add(Component.translatable("gui.breachable.admin.site_delete_hint").getVisualOrderText());
                gg.renderTooltip(this.font, lines, mouseX, mouseY);
                return;
            }
        }
    }

    private static int worldToMapPixel(double worldCoord, double minCoord, double span) {
        double frac = (worldCoord - minCoord) / Math.max(1.0, span);
        return Mth.clamp((int) Math.round(frac * MAP_SIZE), 5, MAP_SIZE - 6);
    }

    private void drawScrollbar(GuiGraphics gg, int trackTop, int trackBottom, int scrollRow, int maxScroll, int visibleRows, int totalRows) {
        int trackH = trackBottom - trackTop;
        if (trackH <= 4) return;
        int x1 = left + PANEL_W - 16;
        int x2 = left + PANEL_W - 12;
        gg.fill(x1, trackTop, x2, trackBottom, 0x881A2433);

        int thumbH = Math.max(12, Math.round(trackH * (visibleRows / (float) Math.max(1, totalRows))));
        thumbH = Math.min(trackH, thumbH);
        int movable = trackH - thumbH;
        int thumbTop = trackTop + Math.round(movable * (scrollRow / (float) Math.max(1, maxScroll)));
        gg.fill(x1, thumbTop, x2, thumbTop + thumbH, 0xDD33CCEE);
    }

    private void drawTeamColumn(GuiGraphics gg, int x, int y, int w, int h, String title, List<String> players, int borderCol) {
        gg.fill(x - 1, y - 1, x + w + 1, y + h + 1, borderCol);
        gg.fill(x, y, x + w, y + h, 0xCC0C1118);
        gg.drawString(this.font, title, x + 5, y + 5, 0xFFFFFF);
        if (players.isEmpty()) {
            gg.drawString(this.font, I18n.get("gui.breachable.empty"), x + 6, y + 20, 0x777777);
        } else {
            int maxW = Math.max(24, w - 16);
            for (int i = 0; i < Math.min(players.size(), 8); i++) {
                String trimmed = this.font.plainSubstrByWidth(players.get(i), maxW);
                gg.drawString(this.font, "§f• " + trimmed, x + 6, y + 19 + i * 11, 0xEEEEEE);
            }
        }
    }
}
