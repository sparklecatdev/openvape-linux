package gg.vape.module.utility.pearlcatch;

public final class CurrentAimCandidate {
    public final float pearlYaw, pearlPitch;
    public final PearlCatchVector pearlDirection, interceptPosition, chargeOrigin, playerMotion;
    public final int chargeTick, chargeFlightTicks, pearlTick;
    public final double score;
    public CurrentAimCandidate(float pearlYaw, float pearlPitch, PearlCatchVector pearlDirection,
            PearlCatchVector interceptPosition, PearlCatchVector chargeOrigin, PearlCatchVector playerMotion,
            int chargeTick, int chargeFlightTicks, int pearlTick, double score) {
        this.pearlYaw = pearlYaw; this.pearlPitch = pearlPitch; this.pearlDirection = pearlDirection;
        this.interceptPosition = interceptPosition; this.chargeOrigin = chargeOrigin; this.playerMotion = playerMotion;
        this.chargeTick = chargeTick; this.chargeFlightTicks = chargeFlightTicks; this.pearlTick = pearlTick; this.score = score;
    }
}
