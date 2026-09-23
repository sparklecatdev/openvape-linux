package gg.vape.module.utility.pearlcatch;

public final class ChargeAimCandidate {
    public final float yaw, pitch;
    public final PearlCatchVector direction;
    public final int flightTicks;
    public final double score, hitProbability;
    public ChargeAimCandidate(float yaw, float pitch, PearlCatchVector direction, int flightTicks, double score) { this(yaw, pitch, direction, flightTicks, score, 0.0); }
    public ChargeAimCandidate(float yaw, float pitch, PearlCatchVector direction, int flightTicks, double score, double probability) { this.yaw = yaw; this.pitch = pitch; this.direction = direction; this.flightTicks = flightTicks; this.score = score; this.hitProbability = probability; }
}
