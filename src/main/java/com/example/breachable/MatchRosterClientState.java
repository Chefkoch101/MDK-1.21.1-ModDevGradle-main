package com.example.breachable;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Dedicated-server-safe client cache for the top match roster and newly-revealed highlight flashes. */
public final class MatchRosterClientState {
    @Nullable
    private static volatile MatchRosterPayload latest = null;
    private static final Map<String, Boolean> PREV_REVEALED = new HashMap<>();
    private static final Map<String, Long> REVEAL_FLASH_UNTIL = new HashMap<>();

    private MatchRosterClientState() {}

    public static void update(MatchRosterPayload payload) {
        if (!payload.active()) {
            clear();
            return;
        }
        long now = System.currentTimeMillis();
        trackFlashes(payload.atkSlots(), "ATK:", now);
        trackFlashes(payload.defSlots(), "DEF:", now);
        latest = payload;
    }

    private static void trackFlashes(List<MatchRosterPayload.Slot> slots, String prefix, long now) {
        for (MatchRosterPayload.Slot s : slots) {
            String key = prefix + s.playerName();
            Boolean prev = PREV_REVEALED.put(key, s.revealed());
            if (Boolean.FALSE.equals(prev) && s.revealed()) {
                REVEAL_FLASH_UNTIL.put(key, now + 2600L);
            }
        }
    }

    public static boolean isFlashing(String teamPrefix, String playerName) {
        Long until = REVEAL_FLASH_UNTIL.get(teamPrefix + playerName);
        return until != null && System.currentTimeMillis() < until;
    }

    @Nullable
    public static MatchRosterPayload getLatest() {
        return latest;
    }

    public static void clear() {
        latest = null;
        PREV_REVEALED.clear();
        REVEAL_FLASH_UNTIL.clear();
    }
}
