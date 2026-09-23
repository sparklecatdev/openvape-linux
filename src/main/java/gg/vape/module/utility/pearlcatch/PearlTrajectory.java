package gg.vape.module.utility.pearlcatch;

public final class PearlTrajectory {
    public final PearlCatchVector[] positionsBeforeStep, positionsAfterCollision;
    public final int lastTick;
    public PearlTrajectory(PearlCatchVector[] before, PearlCatchVector[] after, int lastTick) { this.positionsBeforeStep = before; this.positionsAfterCollision = after; this.lastTick = lastTick; }
}
