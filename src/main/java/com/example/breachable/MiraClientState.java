package com.example.breachable;

import java.util.Collections;
import java.util.List;

/** Dedicated-server-safe client cache of intact One-Way Mira Mirrors in the current dimension. */
public final class MiraClientState {
    private static volatile List<MiraSyncPayload.WindowEntry> windows = Collections.emptyList();

    private MiraClientState() {}

    public static void update(MiraSyncPayload payload) {
        windows = Collections.unmodifiableList(payload.windows());
    }

    public static void clear() {
        windows = Collections.emptyList();
    }

    public static List<MiraSyncPayload.WindowEntry> getWindows() {
        return windows;
    }
}
