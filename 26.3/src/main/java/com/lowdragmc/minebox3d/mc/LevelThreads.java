package com.lowdragmc.minebox3d.mc;

import net.minecraft.world.level.Level;

/** Which thread a level belongs to: the server thread for server levels, the client thread for the client's. */
public final class LevelThreads {

    private LevelThreads() {}

    public static boolean isLevelThread(Level level) {
        return Thread.currentThread() == level.thread;
    }
}
