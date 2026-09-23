package gg.vape.module.utility.pearlcatch;

public final class PearlCatchPlan {
    public final float pearlYaw, pearlPitch, chargeYaw, chargePitch;
    public final PearlCatchVector playerPositionAtCharge, playerMotion;
    public final int chargeTick, chargeFlightTicks;
    public PearlCatchPlan(float pearlYaw, float pearlPitch, float chargeYaw, float chargePitch,
                          PearlCatchVector playerPositionAtCharge, PearlCatchVector playerMotion,
                          int chargeTick, int chargeFlightTicks) {
        this.pearlYaw = pearlYaw; this.pearlPitch = pearlPitch; this.chargeYaw = chargeYaw;
        this.chargePitch = chargePitch; this.playerPositionAtCharge = playerPositionAtCharge;
        this.playerMotion = playerMotion; this.chargeTick = chargeTick; this.chargeFlightTicks = chargeFlightTicks;
    }
    public static PearlCatchPlan idle() { return upward(0.0f); }
    public static PearlCatchPlan upward(float yaw) { return new PearlCatchPlan(yaw, -90.0f, yaw, -90.0f, null, null, -1, -1); }
}
