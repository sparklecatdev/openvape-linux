package gg.vape.module.utility;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventEntityJoinWorld;
import gg.vape.event.impl.EventPreTick;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.UtilityMod;
import gg.vape.module.control.RightClickUseControlClaim;
import gg.vape.module.control.SharedModuleControlClaims;
import gg.vape.module.render.proj.EnderPearlProjectileBridge;
import gg.vape.module.utility.pearlcatch.ChargeAimCandidate;
import gg.vape.module.utility.pearlcatch.CollisionStep;
import gg.vape.module.utility.pearlcatch.CurrentAimCandidate;
import gg.vape.module.utility.pearlcatch.PearlCatchPlan;
import gg.vape.module.utility.pearlcatch.PearlCatchState;
import gg.vape.module.utility.pearlcatch.PearlCatchVector;
import gg.vape.module.utility.pearlcatch.PearlTrajectory;
import gg.vape.module.utility.pearlcatch.ProjectileState;
import gg.vape.rotation.AdaptiveRotationController;
import gg.vape.rotation.FixedRotationController;
import gg.vape.rotation.RotationControlClaim;
import gg.vape.rotation.RotationManager;
import gg.vape.unmap.ModeOption;
import gg.vape.unmap.ModeSelection;
import gg.vape.utils.MathUtil;
import gg.vape.value.BooleanValue;
import gg.vape.value.ModeValue;
import gg.vape.value.NumberValue;
import gg.vape.wrapper.impl.Entity;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.InventoryPlayer;
import gg.vape.wrapper.impl.Item;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.KeyBinding;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RayTraceResult;
import gg.vape.wrapper.impl.Vec3;

public class PearlCatch extends UtilityMod {
    private static final double HIGH_HIT_PROBABILITY = 0.95;
    private static final double PROBABILITY_IMPROVEMENT_THRESHOLD = 0.02;
    private static final double MINIMUM_HIT_PROBABILITY = 0.6;
    private static final double PLAYER_MOTION_THRESHOLD_SQUARED = 0.003;
    private static final double PROJECTILE_GRAVITY = 0.03;
    private static final double ROTATION_DEGREES_PER_SPEED = 1.875;
    private static final double PROJECTILE_DRAG = 0.99;
    private static final float MAX_MOVEMENT_YAW_DIFFERENCE = 20.0f;
    private static final double PROJECTILE_SPREAD = 0.02584125;
    private static final float AIM_TOLERANCE = 0.35f;
    private static final double PROJECTILE_SPEED = 1.5;
    private static final double COLLISION_MIN_Y = -0.15;
    private static final double COLLISION_EXPANSION_LIMIT = 0.3;
    private static final double PLAYER_MOTION_TOLERANCE_SQUARED = 9.0E-4;
    private static final double COLLISION_HORIZONTAL_RADIUS = 0.15625;
    private static final double COLLISION_MAX_Y = 0.1625;
    private static final float VISIBLE_AIM_PITCH_TOLERANCE = 1.5f;
    private static final int[] THROW_TICK_OFFSETS = {-1, 0, 1};
    private static final double[] THROW_TICK_WEIGHTS = {0.25, 0.5, 0.25};
    private static final double[] SPREAD_OFFSETS = {-0.632455532, 0.0, 0.632455532};
    private static final double[] SPREAD_WEIGHTS = {0.20833333333333334, 0.5833333333333334, 0.20833333333333334};
    private static final double[][] ROBUSTNESS_OFFSETS = {
            {0.0, 0.0, 0.0}, {-0.632455532, 0.0, 0.0}, {0.632455532, 0.0, 0.0},
            {0.0, -0.632455532, 0.0}, {0.0, 0.632455532, 0.0},
            {0.0, 0.0, -0.632455532}, {0.0, 0.0, 0.632455532},
            {-0.632455532, -0.632455532, -0.632455532},
            {-0.632455532, -0.632455532, 0.632455532},
            {-0.632455532, 0.632455532, -0.632455532},
            {-0.632455532, 0.632455532, 0.632455532},
            {0.632455532, -0.632455532, -0.632455532},
            {0.632455532, -0.632455532, 0.632455532},
            {0.632455532, 0.632455532, -0.632455532},
            {0.632455532, 0.632455532, 0.632455532}
    };
    private static final double[] ROBUSTNESS_WEIGHTS = {
            0.25, 0.08333333333333333, 0.08333333333333333, 0.08333333333333333,
            0.08333333333333333, 0.08333333333333333, 0.08333333333333333,
            0.03125, 0.03125, 0.03125, 0.03125, 0.03125, 0.03125, 0.03125, 0.03125
    };

    private final ModeOption upwardMode = new ModeOption("Upward");
    private final ModeOption currentAimMode = new ModeOption("Current aim");
    private final ModeValue aimMode;
    private final NumberValue aimSpeed;
    private final BooleanValue silentAim;
    private final NumberValue chargeDelay;
    private final RightClickUseControlClaim rightClickUseClaim = SharedModuleControlClaims.rightClickUse;
    private final RotationControlClaim rotationClaim = SharedModuleControlClaims.rotation;
    private int waitingTicks;
    private int originalSlot = -1;
    private boolean chargeThrowScheduled;
    private EnderPearlProjectileBridge spawnedPearl;
    private int ticksSincePearlThrow;
    private PearlCatchState state = PearlCatchState.IDLE;
    private int scheduledChargeTick = -1;
    private int rotationWaitTicks;
    private boolean currentAim;
    private int windChargeSlot = -1;
    private ProjectileState pearlState;
    private int pearlSlot = -1;
    private FixedRotationController rotationController;
    private PearlCatchPlan plan = PearlCatchPlan.idle();

    public PearlCatch() {
        super("PearlCatch", "Throws a pearl, then throws a wind charge to catch it");
        this.aimMode = ModeValue.create((Object)this, "Aim mode",
                "Upward - throws the pearl straight up\nCurrent aim - throws the wind charge where you were looking",
                (ModeSelection)this.upwardMode, this.upwardMode, this.currentAimMode);
        this.aimSpeed = NumberValue.create(this, "Aim speed", "#.#", "", 1.0, 10.0, 10.0);
        this.silentAim = BooleanValue.create(this, "Silent aim", true);
        this.chargeDelay = NumberValue.create(this, "Charge delay", "#", " ticks", 0.0, 0.0, 10.0, 1.0,
                "Ticks to wait after the pearl before throwing the wind charge");
        this.addValue(this.aimMode, this.aimSpeed, this.silentAim, this.chargeDelay);
        this.rotationClaim.setPriority(this, 7);
    }

    @Override
    public void onEnable() {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNull() || Minecraft.theWorld().isNull() || this.rightClickUseClaim.isClaimed()) {
            this.setEnabled(false, true);
            return;
        }
        InventoryPlayer inventory = player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6();
        this.pearlSlot = this.findPearlSlot(inventory);
        this.windChargeSlot = this.findWindChargeSlot(inventory);
        if (this.pearlSlot == -1 || this.windChargeSlot == -1) {
            this.setEnabled(false, true);
            return;
        }
        this.originalSlot = inventory.v();
        this.currentAim = this.currentAimMode.isSelected();
        float viewYaw = RotationManager.getViewYaw(player);
        float viewPitch = RotationManager.getViewPitch(player);
        int minimumDelay = Math.max(2, this.chargeDelay.getValue().intValue());
        this.plan = this.currentAim
                ? this.findCurrentAimPlan(player, viewYaw, viewPitch, minimumDelay)
                : this.findUpwardPlan(player, this.chargeDelay.getValue().intValue());
        if (this.plan == null) {
            this.setEnabled(false, true);
            return;
        }
        this.rotationWaitTicks = 0;
        this.waitingTicks = 0;
        this.ticksSincePearlThrow = 0;
        this.spawnedPearl = null;
        this.pearlState = null;
        this.chargeThrowScheduled = false;
        this.scheduledChargeTick = -1;
        this.state = PearlCatchState.AIM_PEARL;
    }

    @Override
    public void onDisable() {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNotNull() && this.originalSlot != -1) {
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.originalSlot);
        }
        this.releaseRotationController();
        this.rotationClaim.release(this);
        this.rightClickUseClaim.clearClaimed();
        this.state = PearlCatchState.IDLE;
        this.pearlSlot = -1;
        this.windChargeSlot = -1;
        this.originalSlot = -1;
        this.rotationWaitTicks = 0;
        this.waitingTicks = 0;
        this.ticksSincePearlThrow = 0;
        this.spawnedPearl = null;
        this.pearlState = null;
        this.currentAim = false;
        this.chargeThrowScheduled = false;
        this.scheduledChargeTick = -1;
        this.plan = PearlCatchPlan.idle();
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        EntityPlayerSP player = event.getThePlayer();
        if (player.isNull() || Minecraft.theWorld().isNull()) {
            this.setEnabled(false, true);
            return;
        }
        if (!this.currentAim) {
            this.tickUpwardMode(player);
            return;
        }
        if (this.state == PearlCatchState.AIM_CHARGE || this.state == PearlCatchState.WAIT_FOR_CHARGE) {
            ++this.ticksSincePearlThrow;
        }
        if (this.state == PearlCatchState.AIM_PEARL) {
            if (!this.acquireRotationControl()) return;
            if (this.rotationController == null) {
                this.rotationController = this.createRetainedRotationController(this.plan.pearlYaw, this.plan.pearlPitch);
                RotationManager.INSTANCE.setController(this.rotationController);
                this.rotationWaitTicks = 0;
            }
            if (this.waitForRotation(this.plan.pearlYaw, this.plan.pearlPitch)) {
                this.state = PearlCatchState.THROW_PEARL;
            }
            return;
        }
        if (this.state == PearlCatchState.THROW_PEARL) {
            int minimumDelay = Math.max(2, this.chargeDelay.getValue().intValue());
            PearlCatchPlan updatedPlan;
            if (this.currentAim) {
                updatedPlan = this.findCurrentAimPlan(
                        player, this.plan.chargeYaw, this.plan.chargePitch, minimumDelay);
            } else {
                ProjectileState initialPearlState = this.createPearlState(
                        player, this.plan.pearlYaw, this.plan.pearlPitch);
                updatedPlan = this.findChargePlan(player, initialPearlState,
                        this.plan.pearlYaw, this.plan.pearlPitch, minimumDelay, minimumDelay);
            }
            if (updatedPlan == null) {
                this.setEnabled(false, true);
                return;
            }
            if (this.currentAim
                    && !this.isManagedRotationAligned(updatedPlan.pearlYaw, updatedPlan.pearlPitch)) {
                this.plan = updatedPlan;
                this.updateRotation(updatedPlan.pearlYaw, updatedPlan.pearlPitch);
                this.rotationWaitTicks = 0;
                this.state = PearlCatchState.AIM_PEARL;
                return;
            }
            this.plan = updatedPlan;
            this.pearlState = this.createPearlState(player, this.plan.pearlYaw, this.plan.pearlPitch);
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.pearlSlot);
            this.useSelectedItem();
            this.ticksSincePearlThrow = 0;
            this.spawnedPearl = null;
            this.chargeThrowScheduled = false;
            this.scheduledChargeTick = -1;
            this.state = PearlCatchState.AIM_CHARGE;
            return;
        }
        if (this.state == PearlCatchState.AIM_CHARGE) {
            if (!this.acquireRotationControl()) return;
            if (!this.currentAim) {
                int targetChargeTick;
                int ticksUntilCharge;
                if (this.spawnedPearl == null) {
                    targetChargeTick = Math.max(
                            this.ticksSincePearlThrow + 1, this.chargeDelay.getValue().intValue());
                    ticksUntilCharge = Math.max(0, targetChargeTick - this.ticksSincePearlThrow);
                } else {
                    targetChargeTick = Math.max(
                            this.ticksSincePearlThrow + 3, this.chargeDelay.getValue().intValue());
                    ticksUntilCharge = targetChargeTick - this.ticksSincePearlThrow;
                }
                if (!this.updateChargePlan(player, targetChargeTick, ticksUntilCharge)) {
                    this.setEnabled(false, true);
                    return;
                }
                if (this.spawnedPearl != null) {
                    this.chargeThrowScheduled = true;
                    this.scheduledChargeTick = targetChargeTick;
                }
            }
            this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
            this.rotationWaitTicks = 0;
            this.state = PearlCatchState.WAIT_FOR_CHARGE;
            return;
        }
        if (this.state == PearlCatchState.WAIT_FOR_CHARGE) {
            if (!this.acquireRotationControl()) return;
            if (this.rotationController == null) {
                this.state = PearlCatchState.AIM_CHARGE;
                return;
            }
            if (this.spawnedPearl == null) {
                if (this.currentAim) {
                    this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
                } else {
                    int targetChargeTick = Math.max(
                            this.ticksSincePearlThrow + 1, this.chargeDelay.getValue().intValue());
                    int ticksUntilCharge = Math.max(0, targetChargeTick - this.ticksSincePearlThrow);
                    if (!this.updateChargePlan(player, targetChargeTick, ticksUntilCharge)) {
                        this.setEnabled(false, true);
                        return;
                    }
                    this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
                }
                if (this.ticksSincePearlThrow >= 40) this.setEnabled(false, true);
                return;
            }
            if (!this.chargeThrowScheduled) {
                if (this.currentAim) {
                    this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
                    if (!this.waitForRotation(this.plan.chargeYaw, this.plan.chargePitch)) return;
                    if (!this.finalizeTrackedPearlPlan(player)) {
                        this.setEnabled(false, true);
                        return;
                    }
                } else {
                    this.scheduledChargeTick = Math.max(
                            this.ticksSincePearlThrow + 3, this.chargeDelay.getValue().intValue());
                    int ticksUntilCharge = this.scheduledChargeTick - this.ticksSincePearlThrow;
                    if (!this.updateChargePlan(player, this.scheduledChargeTick, ticksUntilCharge)) {
                        this.setEnabled(false, true);
                        return;
                    }
                    this.chargeThrowScheduled = true;
                }
                this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
                return;
            }
            this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
            if (this.currentAim && !this.matchesScheduledPlayerMotion(player)) {
                this.chargeThrowScheduled = false;
                this.scheduledChargeTick = -1;
                return;
            }
            if (this.ticksSincePearlThrow < this.scheduledChargeTick) return;
            if (this.ticksSincePearlThrow > this.scheduledChargeTick
                    || !this.isManagedRotationAligned(this.plan.chargeYaw, this.plan.chargePitch)
                    || !this.isScheduledChargeValid(player)) {
                this.setEnabled(false, true);
                return;
            }
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.windChargeSlot);
            this.useSelectedItem();
            this.releaseRotationController();
            this.state = PearlCatchState.DISABLE;
            return;
        }
        if (this.state == PearlCatchState.DISABLE) this.setEnabled(false, true);
    }

    private void tickUpwardMode(EntityPlayerSP player) {
        if (this.state == PearlCatchState.AIM_PEARL) {
            if (!this.acquireRotationControl()) return;
            if (this.rotationController == null) {
                this.rotationController = this.createNonRetainedRotationController(this.plan.pearlYaw, this.plan.pearlPitch);
                RotationManager.INSTANCE.setController(this.rotationController);
                this.rotationWaitTicks = 0;
            }
            if (this.isVisiblePitchReady(this.plan.pearlPitch)) this.state = PearlCatchState.THROW_PEARL;
            return;
        }
        if (this.state == PearlCatchState.THROW_PEARL) {
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.pearlSlot);
            this.useSelectedItem();
            this.waitingTicks = 0;
            this.state = PearlCatchState.AIM_CHARGE;
            return;
        }
        if (this.state == PearlCatchState.AIM_CHARGE) {
            if (!this.acquireRotationControl()) return;
            if (this.rotationController == null) {
                this.rotationController = this.createNonRetainedRotationController(this.plan.chargeYaw, this.plan.chargePitch);
                RotationManager.INSTANCE.setController(this.rotationController);
            } else {
                if (this.rotationController instanceof AdaptiveRotationController) {
                    ((AdaptiveRotationController)this.rotationController).setRelativeMode(false);
                }
                this.rotationController.setTargetRotation(this.plan.chargeYaw, this.plan.chargePitch);
            }
            this.rotationWaitTicks = 0;
            this.state = PearlCatchState.WAIT_FOR_CHARGE;
            return;
        }
        if (this.state == PearlCatchState.WAIT_FOR_CHARGE) {
            if (!this.acquireRotationControl()) return;
            if (this.rotationController == null) {
                this.state = PearlCatchState.AIM_CHARGE;
                return;
            }
            if (++this.waitingTicks >= this.chargeDelay.getValue().intValue()
                    && this.isVisiblePitchReady(this.plan.chargePitch)) {
                this.state = PearlCatchState.THROW_CHARGE;
            }
            return;
        }
        if (this.state == PearlCatchState.THROW_CHARGE) {
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.windChargeSlot);
            this.useSelectedItem();
            this.releaseRotationController();
            this.state = PearlCatchState.DISABLE;
            return;
        }
        if (this.state == PearlCatchState.DISABLE) this.setEnabled(false, true);
    }

    @EventHandler
    public void onEntityJoinWorld(EventEntityJoinWorld event) {
        if (!this.currentAim
                || this.state != PearlCatchState.AIM_CHARGE && this.state != PearlCatchState.WAIT_FOR_CHARGE
                || this.spawnedPearl != null) return;
        Entity entity = event.getEntity();
        if (!entity.isInstance(MappedClasses.Zg)) return;
        EnderPearlProjectileBridge pearl = new EnderPearlProjectileBridge(entity.getObject());
        Entity owner = pearl.getOwnerEntity();
        EntityPlayerSP player = Minecraft.thePlayer();
        if (owner.isNull() || player.isNull() || owner.S() != player.S()) return;
        this.spawnedPearl = pearl;
        this.pearlState = new ProjectileState(
                new PearlCatchVector(pearl.z(), pearl.N(), pearl.h()),
                new PearlCatchVector(pearl.t(), pearl.q(), pearl.T()));
        this.chargeThrowScheduled = false;
        this.scheduledChargeTick = -1;
        this.rotationWaitTicks = 0;
    }

    private PearlCatchPlan findUpwardPlan(EntityPlayerSP player, int chargeDelay) {
        double playerX = player.z();
        double playerY = player.N();
        double playerZ = player.h();
        double eyeHeight = player.Y();
        double motionX = player.t();
        double motionY = player.b$src$Z$fqlxe4() ? 0.0 : player.q();
        double motionZ = player.T();
        float playerYaw = player.J();
        float[] pearlBaseYaws = this.getCandidatePearlYaws(playerYaw, motionX, motionZ);
        PearlCatchPlan bestPlan = PearlCatchPlan.upward(playerYaw);
        double bestScore = Double.MAX_VALUE;
        for (float pearlPitch = -90.0f; pearlPitch <= -76.0f; pearlPitch += 0.5f) {
            for (float pearlBaseYaw : pearlBaseYaws) {
                for (float pearlYawOffset = -20.0f; pearlYawOffset <= 20.0f; pearlYawOffset += 2.5f) {
                    float pearlYaw = pearlBaseYaw + pearlYawOffset;
                    PearlCatchVector pearlDirection = direction(pearlYaw, pearlPitch);
                    PearlCatchVector pearlPosition = new PearlCatchVector(
                            playerX, playerY + eyeHeight - 0.1, playerZ);
                    PearlCatchVector pearlMotion = PearlCatchVector.add(
                            PearlCatchVector.scale(pearlDirection, PROJECTILE_SPEED), motionX, motionY, motionZ);
                    for (float chargePitch = -90.0f; chargePitch <= -86.0f; chargePitch += 1.0f) {
                        for (float chargeYawOffset = -20.0f; chargeYawOffset <= 20.0f; chargeYawOffset += 5.0f) {
                            float chargeYaw = playerYaw + chargeYawOffset;
                            PearlCatchVector chargeDirection = direction(chargeYaw, chargePitch);
                            PearlCatchVector chargePosition = new PearlCatchVector(
                                    playerX + motionX * chargeDelay,
                                    playerY + eyeHeight + motionY * chargeDelay,
                                    playerZ + motionZ * chargeDelay);
                            PearlCatchVector chargeMotion = PearlCatchVector.add(
                                    PearlCatchVector.scale(chargeDirection, PROJECTILE_SPEED), motionX, motionY, motionZ);
                            PearlCatchVector simulatedPosition = pearlPosition;
                            PearlCatchVector simulatedMotion = pearlMotion;
                            for (int tick = 1; tick <= chargeDelay + 30; ++tick) {
                                simulatedMotion = PearlCatchVector.scale(
                                        PearlCatchVector.add(simulatedMotion, 0.0, -PROJECTILE_GRAVITY, 0.0),
                                        PROJECTILE_DRAG);
                                simulatedPosition = PearlCatchVector.add(simulatedPosition, simulatedMotion);
                                if (tick <= chargeDelay) continue;
                                chargePosition = PearlCatchVector.add(chargePosition, chargeMotion);
                                double score = Math.sqrt(PearlCatchVector.distanceSquared(simulatedPosition, chargePosition))
                                        + Math.abs(MathUtil.wrapAngleTo180(chargeYaw - playerYaw)) * 0.01
                                        + Math.abs(MathUtil.wrapAngleTo180(pearlYaw - playerYaw)) * 0.003
                                        + Math.abs(chargePitch - -90.0f) * 0.03;
                                if (score < bestScore) {
                                    bestScore = score;
                                    bestPlan = new PearlCatchPlan(pearlYaw, pearlPitch, chargeYaw, chargePitch,
                                            null, null, -1, -1);
                                }
                            }
                        }
                    }
                }
            }
        }
        return bestPlan;
    }

    private float[] getCandidatePearlYaws(float playerYaw, double motionX, double motionZ) {
        if (motionX * motionX + motionZ * motionZ < PLAYER_MOTION_THRESHOLD_SQUARED) {
            return new float[]{playerYaw};
        }
        float movementYaw = (float)Math.toDegrees(Math.atan2(-motionX, motionZ));
        if (Math.abs(MathUtil.wrapAngleTo180(movementYaw - playerYaw)) < MAX_MOVEMENT_YAW_DIFFERENCE) {
            return new float[]{playerYaw};
        }
        return new float[]{playerYaw, movementYaw};
    }

    private PearlCatchPlan findCurrentAimPlan(
            EntityPlayerSP player, float chargeYaw, float chargePitch, int minimumDelay) {
        PearlCatchVector pearlOrigin = new PearlCatchVector(player.z(), player.N() + player.Y() - 0.1, player.h());
        PearlCatchVector playerOrigin = new PearlCatchVector(player.z(), player.N() + player.Y(), player.h());
        PearlCatchVector playerMotion = this.getPlayerMotion(player);
        PearlCatchVector chargeDirection = direction(chargeYaw, chargePitch);
        PearlCatchVector chargeMotion = PearlCatchVector.add(
                PearlCatchVector.scale(chargeDirection, PROJECTILE_SPEED), playerMotion);
        CurrentAimCandidate[] rawCandidates = new CurrentAimCandidate[26];
        int rawCandidateCount = 0;
        int firstChargeTick = Math.max(3, minimumDelay);
        int lastChargeTick = firstChargeTick + 12;
        for (int chargeTick = firstChargeTick; chargeTick <= lastChargeTick; ++chargeTick) {
            PearlCatchVector chargeOrigin = PearlCatchVector.add(
                    playerOrigin, PearlCatchVector.scale(playerMotion, chargeTick));
            int maximumChargeFlightTicks = this.rayTraceFlightTicks(chargeOrigin, chargeMotion, player);
            for (int chargeFlightTicks = 1; chargeFlightTicks <= maximumChargeFlightTicks; ++chargeFlightTicks) {
                int pearlTick = chargeTick + chargeFlightTicks + 1;
                PearlCatchVector chargePosition = PearlCatchVector.add(
                        chargeOrigin, PearlCatchVector.scale(chargeMotion, chargeFlightTicks));
                PearlCatchVector previousPearlPosition = predictPearlPosition(pearlOrigin, playerMotion, pearlTick - 1);
                PearlCatchVector pearlPosition = predictPearlPosition(pearlOrigin, playerMotion, pearlTick);
                PearlCatchVector pearlSegmentDelta = PearlCatchVector.subtract(pearlPosition, previousPearlPosition);
                PearlCatchVector relativePosition = PearlCatchVector.subtract(chargePosition, previousPearlPosition);
                double dragDistance = accumulatedDrag(pearlTick - 1);
                double nextDrag = Math.pow(PROJECTILE_DRAG, pearlTick);
                double startDistance = PROJECTILE_SPEED * dragDistance;
                double endDistanceDelta = PROJECTILE_SPEED * nextDrag;
                double quadratic = PearlCatchVector.dot(pearlSegmentDelta, pearlSegmentDelta)
                        - endDistanceDelta * endDistanceDelta;
                double linear = -2.0 * PearlCatchVector.dot(relativePosition, pearlSegmentDelta)
                        - 2.0 * startDistance * endDistanceDelta;
                double constant = PearlCatchVector.dot(relativePosition, relativePosition)
                        - startDistance * startDistance;
                double[] fixedInterpolations = {0.0, 0.5, 1.0};
                for (double interpolation : fixedInterpolations) {
                    rawCandidateCount = this.addCurrentAimCandidate(rawCandidates, rawCandidateCount,
                            this.createCurrentAimCandidate(relativePosition, pearlSegmentDelta,
                                    previousPearlPosition, pearlPosition, chargePosition, chargeOrigin,
                                    playerMotion, chargeYaw, chargePitch, chargeTick, chargeFlightTicks,
                                    pearlTick, dragDistance, nextDrag, interpolation));
                }
                if (Math.abs(quadratic) < 1.0E-9) {
                    if (Math.abs(linear) >= 1.0E-9) {
                        rawCandidateCount = this.addCurrentAimCandidate(rawCandidates, rawCandidateCount,
                                this.createCurrentAimCandidate(relativePosition, pearlSegmentDelta,
                                        previousPearlPosition, pearlPosition, chargePosition, chargeOrigin,
                                        playerMotion, chargeYaw, chargePitch, chargeTick, chargeFlightTicks,
                                        pearlTick, dragDistance, nextDrag, -constant / linear));
                    }
                    continue;
                }
                double discriminant = linear * linear - 4.0 * quadratic * constant;
                if (discriminant < 0.0) continue;
                double squareRoot = Math.sqrt(discriminant);
                double denominator = 2.0 * quadratic;
                double[] roots = {(-linear - squareRoot) / denominator, (-linear + squareRoot) / denominator};
                for (double root : roots) {
                    rawCandidateCount = this.addCurrentAimCandidate(rawCandidates, rawCandidateCount,
                            this.createCurrentAimCandidate(relativePosition, pearlSegmentDelta,
                                    previousPearlPosition, pearlPosition, chargePosition, chargeOrigin,
                                    playerMotion, chargeYaw, chargePitch, chargeTick, chargeFlightTicks,
                                    pearlTick, dragDistance, nextDrag, root));
                }
            }
        }
        int chargeTickCount = lastChargeTick - firstChargeTick + 1;
        CurrentAimCandidate[] bestByChargeTick = new CurrentAimCandidate[chargeTickCount];
        double[] bestScores = new double[chargeTickCount];
        for (int i = 0; i < chargeTickCount; ++i) bestScores[i] = Double.MAX_VALUE;
        for (int i = 0; i < rawCandidateCount; ++i) {
            CurrentAimCandidate candidate = rawCandidates[i];
            ProjectileState candidatePearlState = new ProjectileState(pearlOrigin,
                    PearlCatchVector.add(PearlCatchVector.scale(candidate.pearlDirection, PROJECTILE_SPEED), playerMotion));
            PearlTrajectory trajectory = this.simulatePearl(player, candidatePearlState,
                    candidate.chargeTick + 30 + 2);
            if (candidate.pearlTick > trajectory.lastTick
                    || !intersectsProjectile(trajectory.positionsBeforeStep[candidate.pearlTick],
                            trajectory.positionsAfterCollision[candidate.pearlTick], candidate.interceptPosition,
                            candidate.pearlTick)
                    || this.isPathBlocked(candidate.chargeOrigin, candidate.interceptPosition, player)) continue;
            double hitProbability = this.calculateHitProbability(player, trajectory, chargeDirection,
                    candidate.chargeOrigin, candidate.playerMotion, candidate.chargeTick);
            if (hitProbability < MINIMUM_HIT_PROBABILITY) continue;
            double score = (1.0 - hitProbability) * 10000.0 + candidate.score;
            int index = candidate.chargeTick - firstChargeTick;
            if (score < bestScores[index]) {
                bestByChargeTick[index] = candidate;
                bestScores[index] = score;
            }
        }
        boolean[] selected = new boolean[bestByChargeTick.length];
        int selectedCount = 0;
        for (int i = 0; i < bestByChargeTick.length && selectedCount < 3; ++i) {
            if (bestByChargeTick[i] != null) {
                selected[i] = true;
                ++selectedCount;
            }
        }
        while (selectedCount < 5) {
            int nextIndex = -1;
            for (int i = 0; i < bestByChargeTick.length; ++i) {
                if (!selected[i] && bestByChargeTick[i] != null
                        && (nextIndex == -1 || bestScores[i] < bestScores[nextIndex])) nextIndex = i;
            }
            if (nextIndex == -1) break;
            selected[nextIndex] = true;
            ++selectedCount;
        }
        PearlCatchPlan bestPlan = null;
        double bestRobustness = -1.0;
        for (int i = 0; i < bestByChargeTick.length; ++i) {
            CurrentAimCandidate candidate = bestByChargeTick[i];
            if (candidate == null || !selected[i]) continue;
            double robustness = this.calculateRobustnessScore(player, candidate, pearlOrigin, playerOrigin,
                    playerMotion, chargeDirection, firstChargeTick);
            if (robustness < MINIMUM_HIT_PROBABILITY
                    || bestPlan != null && robustness <= bestRobustness + PROBABILITY_IMPROVEMENT_THRESHOLD) continue;
            bestPlan = new PearlCatchPlan(candidate.pearlYaw, candidate.pearlPitch, chargeYaw, chargePitch,
                    candidate.chargeOrigin, candidate.playerMotion, candidate.chargeTick,
                    candidate.chargeFlightTicks);
            bestRobustness = robustness;
        }
        return bestPlan;
    }

    private CurrentAimCandidate createCurrentAimCandidate(
            PearlCatchVector relativePosition, PearlCatchVector pearlSegmentDelta,
            PearlCatchVector previousPearlPosition, PearlCatchVector pearlPosition,
            PearlCatchVector chargePosition, PearlCatchVector chargeOrigin, PearlCatchVector playerMotion,
            float chargeYaw, float chargePitch, int chargeTick, int chargeFlightTicks, int pearlTick,
            double dragDistance, double nextDrag, double interpolation) {
        if (interpolation < 0.0 || interpolation > 1.0) return null;
        double launchDistance = PROJECTILE_SPEED * (dragDistance + interpolation * nextDrag);
        if (launchDistance < 1.0E-9) return null;
        PearlCatchVector pearlDirection = PearlCatchVector.normalize(PearlCatchVector.scale(
                PearlCatchVector.subtract(relativePosition,
                        PearlCatchVector.scale(pearlSegmentDelta, interpolation)), 1.0 / launchDistance));
        if (pearlDirection == null) return null;
        PearlCatchVector chargeDirection = direction(chargeYaw, chargePitch);
        if (chargeTick < this.calculateAimTicks(pearlDirection, chargeDirection)) return null;
        double previousTravelDistance = PROJECTILE_SPEED * dragDistance;
        double travelDistance = PROJECTILE_SPEED * (dragDistance + nextDrag);
        PearlCatchVector previousDirectedPosition = PearlCatchVector.add(
                previousPearlPosition, PearlCatchVector.scale(pearlDirection, previousTravelDistance));
        PearlCatchVector directedPosition = PearlCatchVector.add(
                pearlPosition, PearlCatchVector.scale(pearlDirection, travelDistance));
        if (!intersectsProjectile(previousDirectedPosition, directedPosition, chargePosition, pearlTick)) return null;
        PearlCatchVector segmentMidpoint = PearlCatchVector.scale(
                PearlCatchVector.add(previousDirectedPosition, directedPosition), 0.5);
        double midpointDragDistance = dragDistance + 0.5 * nextDrag;
        double score = midpointDragDistance * midpointDragDistance
                + chargeFlightTicks * chargeFlightTicks + chargeTick * 0.25
                + PearlCatchVector.distanceSquared(chargePosition, segmentMidpoint) * 0.01;
        float pearlYaw = (float)Math.toDegrees(Math.atan2(-pearlDirection.x, pearlDirection.z));
        float pearlPitch = (float)-Math.toDegrees(Math.atan2(pearlDirection.y,
                Math.sqrt(pearlDirection.x * pearlDirection.x + pearlDirection.z * pearlDirection.z)));
        return new CurrentAimCandidate(pearlYaw, pearlPitch, pearlDirection, chargePosition, chargeOrigin,
                playerMotion, chargeTick, chargeFlightTicks, pearlTick, score);
    }

    private int addCurrentAimCandidate(
            CurrentAimCandidate[] candidates, int candidateCount, CurrentAimCandidate candidate) {
        if (candidate == null) return candidateCount;
        int sameChargeTickCount = 0;
        int worstCandidateIndex = -1;
        int nearbyCandidateIndex = -1;
        int nearbyCandidateCount = 0;
        for (int i = 0; i < candidateCount; ++i) {
            CurrentAimCandidate existing = candidates[i];
            if (existing.chargeTick != candidate.chargeTick) continue;
            if (Math.abs(existing.chargeFlightTicks - candidate.chargeFlightTicks) < 3) {
                nearbyCandidateIndex = i;
                ++nearbyCandidateCount;
            }
            ++sameChargeTickCount;
            if (worstCandidateIndex == -1 || existing.score > candidates[worstCandidateIndex].score) {
                worstCandidateIndex = i;
            }
        }
        if (nearbyCandidateCount > 0) {
            if (nearbyCandidateCount == 1 && candidate.score < candidates[nearbyCandidateIndex].score) {
                candidates[nearbyCandidateIndex] = candidate;
            }
            return candidateCount;
        }
        if (sameChargeTickCount >= 2) {
            if (candidate.score < candidates[worstCandidateIndex].score) candidates[worstCandidateIndex] = candidate;
            return candidateCount;
        }
        if (candidateCount < candidates.length) candidates[candidateCount++] = candidate;
        return candidateCount;
    }

    private double calculateRobustnessScore(
            EntityPlayerSP player, CurrentAimCandidate candidate, PearlCatchVector pearlOrigin,
            PearlCatchVector playerOrigin, PearlCatchVector playerMotion,
            PearlCatchVector chargeDirection, int firstChargeTick) {
        int firstTestTick = Math.max(firstChargeTick, candidate.chargeTick - 1);
        int lastTestTick = candidate.chargeTick + 1;
        int testedTickCount = lastTestTick - firstTestTick + 1;
        int requiredAimTicks = this.calculateAimTicks(candidate.pearlDirection, chargeDirection);
        PearlCatchVector[] chargeOrigins = new PearlCatchVector[testedTickCount];
        int[][] collisionLimitsByTick = new int[testedTickCount][];
        for (int i = 0; i < testedTickCount; ++i) {
            int chargeTick = firstTestTick + i;
            chargeOrigins[i] = PearlCatchVector.add(playerOrigin, PearlCatchVector.scale(playerMotion, chargeTick));
            collisionLimitsByTick[i] = this.calculateSpreadCollisionLimits(
                    player, chargeOrigins[i], chargeDirection, playerMotion);
        }
        double robustness = 0.0;
        for (int i = 0; i < ROBUSTNESS_OFFSETS.length; ++i) {
            double[] offset = ROBUSTNESS_OFFSETS[i];
            PearlCatchVector pearlMotion = PearlCatchVector.add(PearlCatchVector.add(
                    PearlCatchVector.scale(candidate.pearlDirection, PROJECTILE_SPEED), playerMotion),
                    offset[0] * PROJECTILE_SPREAD, offset[1] * PROJECTILE_SPREAD,
                    offset[2] * PROJECTILE_SPREAD);
            PearlTrajectory trajectory = this.simulatePearl(player,
                    new ProjectileState(pearlOrigin, pearlMotion), lastTestTick + 30 + 2);
            double[] probabilities = new double[testedTickCount];
            for (int j = 0; j < testedTickCount; ++j) {
                probabilities[j] = this.calculateHitProbability(player, trajectory, chargeDirection,
                        chargeOrigins[j], playerMotion, firstTestTick + j, false, collisionLimitsByTick[j]);
            }
            for (int j = 0; j < 3; ++j) {
                int windowStart = Math.max(firstChargeTick + j, requiredAimTicks);
                int windowEnd = windowStart + 12;
                double bestProbability = 0.0;
                for (int k = 0; k < testedTickCount; ++k) {
                    int chargeTick = firstTestTick + k;
                    if (chargeTick >= windowStart && chargeTick <= windowEnd) {
                        bestProbability = Math.max(bestProbability, probabilities[k]);
                    }
                }
                if (bestProbability >= MINIMUM_HIT_PROBABILITY) {
                    robustness += ROBUSTNESS_WEIGHTS[i] * THROW_TICK_WEIGHTS[j] * bestProbability;
                }
            }
        }
        return robustness;
    }

    private PearlCatchPlan refineTrackedPearlPlan(
            EntityPlayerSP player, ProjectileState trackedState, float pearlYaw, float pearlPitch,
            float chargeYaw, float chargePitch, int firstChargeTick) {
        if (trackedState == null) return null;
        int lastChargeTick = firstChargeTick + 12;
        PearlTrajectory trajectory = this.simulatePearl(player, trackedState, lastChargeTick + 30 + 2);
        PearlCatchVector chargeDirection = direction(chargeYaw, chargePitch);
        PearlCatchVector playerMotion = this.getPlayerMotion(player);
        PearlCatchPlan bestPlan = null;
        double bestScore = Double.MAX_VALUE;
        for (int chargeTick = firstChargeTick; chargeTick <= lastChargeTick; ++chargeTick) {
            int ticksFromNow = chargeTick - this.ticksSincePearlThrow;
            if (ticksFromNow < 0) continue;
            PearlCatchVector chargeOrigin = new PearlCatchVector(
                    player.z() + playerMotion.x * ticksFromNow,
                    player.N() + player.Y() + playerMotion.y * ticksFromNow,
                    player.h() + playerMotion.z * ticksFromNow);
            double hitProbability = this.calculateHitProbability(
                    player, trajectory, chargeDirection, chargeOrigin, playerMotion, chargeTick);
            if (hitProbability < MINIMUM_HIT_PROBABILITY) continue;
            int chargeFlightTicks = this.findMaxChargeFlightTicks(
                    player, trajectory, chargeDirection, chargeOrigin, playerMotion, chargeTick);
            PearlCatchPlan candidate = new PearlCatchPlan(pearlYaw, pearlPitch, chargeYaw, chargePitch,
                    chargeOrigin, playerMotion, chargeTick, chargeFlightTicks);
            if (hitProbability >= HIGH_HIT_PROBABILITY) return candidate;
            double score = (1.0 - hitProbability) * 100.0 + chargeTick * 0.05;
            if (score < bestScore) {
                bestPlan = candidate;
                bestScore = score;
            }
        }
        return bestPlan;
    }

    private boolean finalizeTrackedPearlPlan(EntityPlayerSP player) {
        int firstChargeTick = Math.max(
                this.ticksSincePearlThrow + 1, this.chargeDelay.getValue().intValue());
        PearlCatchPlan updatedPlan = this.refineTrackedPearlPlan(player, this.pearlState,
                this.plan.pearlYaw, this.plan.pearlPitch, this.plan.chargeYaw, this.plan.chargePitch,
                firstChargeTick);
        if (updatedPlan == null) return false;
        this.plan = updatedPlan;
        this.scheduledChargeTick = updatedPlan.chargeTick;
        this.chargeThrowScheduled = true;
        return true;
    }

    private PearlCatchPlan findChargePlan(
            EntityPlayerSP player, ProjectileState initialPearlState, float pearlYaw, float pearlPitch,
            int chargeTick, int playerPredictionTicks) {
        PearlCatchVector playerMotion = this.getPlayerMotion(player);
        PearlCatchVector chargeOrigin = new PearlCatchVector(
                player.z() + playerMotion.x * playerPredictionTicks,
                player.N() + player.Y() + playerMotion.y * playerPredictionTicks,
                player.h() + playerMotion.z * playerPredictionTicks);
        PearlTrajectory trajectory = this.simulatePearl(player, initialPearlState, chargeTick + 30 + 2);
        ChargeAimCandidate bestCandidate = null;
        int lastPearlTick = Math.min(trajectory.lastTick, chargeTick + 30 + 1);
        for (int pearlTick = 1; pearlTick <= lastPearlTick; ++pearlTick) {
            int chargeFlightTicks = pearlTick - chargeTick - 1;
            if (chargeFlightTicks < 1) continue;
            ChargeAimCandidate candidate = this.solveChargeAim(player, trajectory,
                    trajectory.positionsBeforeStep[pearlTick], trajectory.positionsAfterCollision[pearlTick],
                    pearlTick, chargeOrigin, playerMotion, chargeTick, chargeFlightTicks);
            if (candidate == null) continue;
            if (candidate.hitProbability >= HIGH_HIT_PROBABILITY) {
                return new PearlCatchPlan(pearlYaw, pearlPitch, candidate.yaw, candidate.pitch,
                        chargeOrigin, playerMotion, chargeTick, candidate.flightTicks);
            }
            if (bestCandidate == null || candidate.score < bestCandidate.score) bestCandidate = candidate;
        }
        return bestCandidate == null ? null : new PearlCatchPlan(pearlYaw, pearlPitch,
                bestCandidate.yaw, bestCandidate.pitch, chargeOrigin, playerMotion,
                chargeTick, bestCandidate.flightTicks);
    }

    private boolean updateChargePlan(EntityPlayerSP player, int chargeTick, int playerPredictionTicks) {
        if (this.pearlState == null) return false;
        PearlCatchPlan updatedPlan = this.findChargePlan(player, this.pearlState,
                this.plan.pearlYaw, this.plan.pearlPitch, chargeTick, playerPredictionTicks);
        if (updatedPlan == null) return false;
        this.plan = updatedPlan;
        return true;
    }

    private ChargeAimCandidate solveChargeAim(
            EntityPlayerSP player, PearlTrajectory trajectory, PearlCatchVector pearlSegmentStart,
            PearlCatchVector pearlSegmentEnd, int pearlTick, PearlCatchVector chargeOrigin,
            PearlCatchVector playerMotion, int chargeTick, int chargeFlightTicks) {
        PearlCatchVector pearlSegmentDelta = PearlCatchVector.subtract(pearlSegmentEnd, pearlSegmentStart);
        PearlCatchVector relativePosition = PearlCatchVector.subtract(
                PearlCatchVector.subtract(pearlSegmentStart, chargeOrigin),
                PearlCatchVector.scale(playerMotion, chargeFlightTicks));
        double travelDistance = PROJECTILE_SPEED * chargeFlightTicks;
        double quadratic = PearlCatchVector.dot(pearlSegmentDelta, pearlSegmentDelta);
        double linear = 2.0 * PearlCatchVector.dot(relativePosition, pearlSegmentDelta);
        double constant = PearlCatchVector.dot(relativePosition, relativePosition) - travelDistance * travelDistance;
        ChargeAimCandidate[] candidates = new ChargeAimCandidate[5];
        int candidateCount = 0;
        double[] fixedInterpolations = {0.0, 0.5, 1.0};
        for (double interpolation : fixedInterpolations) {
            ChargeAimCandidate candidate = this.createChargeAimCandidate(player, pearlSegmentStart,
                    pearlSegmentDelta, pearlTick, chargeOrigin, playerMotion, chargeFlightTicks, interpolation);
            if (candidate != null) candidates[candidateCount++] = candidate;
        }
        double discriminant = linear * linear - 4.0 * quadratic * constant;
        if (quadratic >= 1.0E-9 && discriminant >= 0.0) {
            double squareRoot = Math.sqrt(discriminant);
            double denominator = 2.0 * quadratic;
            double[] roots = {(-linear - squareRoot) / denominator, (-linear + squareRoot) / denominator};
            for (double root : roots) {
                ChargeAimCandidate candidate = this.createChargeAimCandidate(player, pearlSegmentStart,
                        pearlSegmentDelta, pearlTick, chargeOrigin, playerMotion, chargeFlightTicks, root);
                if (candidate != null) candidates[candidateCount++] = candidate;
            }
        }
        ChargeAimCandidate bestCandidate = null;
        for (int i = 0; i < candidateCount; ++i) {
            int nearestCandidateIndex = -1;
            for (int j = 0; j < candidateCount; ++j) {
                if (candidates[j] != null && (nearestCandidateIndex == -1
                        || candidates[j].score < candidates[nearestCandidateIndex].score)) {
                    nearestCandidateIndex = j;
                }
            }
            ChargeAimCandidate nearestCandidate = candidates[nearestCandidateIndex];
            candidates[nearestCandidateIndex] = null;
            ChargeAimCandidate scoredCandidate = this.scoreChargeCandidate(
                    player, trajectory, nearestCandidate, chargeOrigin, playerMotion, chargeTick);
            if (scoredCandidate == null) continue;
            if (scoredCandidate.hitProbability >= HIGH_HIT_PROBABILITY) return scoredCandidate;
            if (bestCandidate == null || scoredCandidate.score < bestCandidate.score) {
                bestCandidate = scoredCandidate;
            }
        }
        return bestCandidate;
    }

    private ChargeAimCandidate createChargeAimCandidate(
            EntityPlayerSP player, PearlCatchVector pearlSegmentStart, PearlCatchVector pearlSegmentDelta,
            int pearlTick, PearlCatchVector chargeOrigin, PearlCatchVector playerMotion,
            int chargeFlightTicks, double interpolation) {
        if (interpolation < 0.0 || interpolation > 1.0) return null;
        PearlCatchVector intercept = PearlCatchVector.add(
                pearlSegmentStart, PearlCatchVector.scale(pearlSegmentDelta, interpolation));
        PearlCatchVector chargeDirection = PearlCatchVector.normalize(PearlCatchVector.subtract(
                PearlCatchVector.subtract(intercept, chargeOrigin),
                PearlCatchVector.scale(playerMotion, chargeFlightTicks)));
        if (chargeDirection == null) return null;
        PearlCatchVector chargeMotion = PearlCatchVector.add(
                PearlCatchVector.scale(chargeDirection, PROJECTILE_SPEED), playerMotion);
        PearlCatchVector chargePosition = PearlCatchVector.add(
                chargeOrigin, PearlCatchVector.scale(chargeMotion, chargeFlightTicks));
        if (!intersectsProjectile(pearlSegmentStart,
                PearlCatchVector.add(pearlSegmentStart, pearlSegmentDelta), chargePosition, pearlTick)
                || this.isPathBlocked(chargeOrigin, chargePosition, player)) return null;
        PearlCatchVector pearlSegmentMidpoint = PearlCatchVector.add(
                pearlSegmentStart, PearlCatchVector.scale(pearlSegmentDelta, 0.5));
        double missDistanceSquared = PearlCatchVector.distanceSquared(chargePosition, pearlSegmentMidpoint);
        float yaw = (float)Math.toDegrees(Math.atan2(-chargeDirection.x, chargeDirection.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(chargeDirection.y,
                Math.sqrt(chargeDirection.x * chargeDirection.x + chargeDirection.z * chargeDirection.z)));
        return new ChargeAimCandidate(yaw, pitch, chargeDirection, chargeFlightTicks, missDistanceSquared);
    }

    private ChargeAimCandidate scoreChargeCandidate(
            EntityPlayerSP player, PearlTrajectory trajectory, ChargeAimCandidate candidate,
            PearlCatchVector chargeOrigin, PearlCatchVector playerMotion, int chargeTick) {
        double hitProbability = this.spawnedPearl == null ? 1.0 : this.calculateHitProbability(
                player, trajectory, candidate.direction, chargeOrigin, playerMotion, chargeTick);
        if (hitProbability < MINIMUM_HIT_PROBABILITY) return null;
        double score = (1.0 - hitProbability) * 100.0 + candidate.flightTicks * 0.05;
        return new ChargeAimCandidate(candidate.yaw, candidate.pitch, candidate.direction,
                candidate.flightTicks, score, hitProbability);
    }

    private double calculateHitProbability(
            EntityPlayerSP player, PearlTrajectory trajectory, PearlCatchVector chargeDirection,
            PearlCatchVector chargeOrigin, PearlCatchVector playerMotion, int chargeTick) {
        return this.calculateHitProbabilityInternal(
                player, trajectory, chargeDirection, chargeOrigin, playerMotion, chargeTick, true, null);
    }

    private double calculateHitProbabilityInternal(
            EntityPlayerSP player, PearlTrajectory trajectory, PearlCatchVector chargeDirection,
            PearlCatchVector chargeOrigin, PearlCatchVector playerMotion, int chargeTick,
            boolean rejectBlockedPaths, int[] collisionLimits) {
        return this.calculateHitProbability(player, trajectory, chargeDirection, chargeOrigin,
                playerMotion, chargeTick, rejectBlockedPaths, collisionLimits);
    }

    private double calculateHitProbability(
            EntityPlayerSP player, PearlTrajectory trajectory, PearlCatchVector chargeDirection,
            PearlCatchVector chargeOrigin, PearlCatchVector playerMotion, int chargeTick,
            boolean rejectBlockedPaths, int[] collisionLimits) {
        double probability = 0.0;
        for (int i = 0; i < THROW_TICK_OFFSETS.length; ++i) {
            int adjustedChargeTick = chargeTick + THROW_TICK_OFFSETS[i];
            if (adjustedChargeTick < 0) continue;
            for (int x = 0; x < SPREAD_OFFSETS.length; ++x) {
                for (int y = 0; y < SPREAD_OFFSETS.length; ++y) {
                    for (int z = 0; z < SPREAD_OFFSETS.length; ++z) {
                        int sampleIndex = (x * SPREAD_OFFSETS.length + y) * SPREAD_OFFSETS.length + z;
                        PearlCatchVector chargeMotion = PearlCatchVector.add(PearlCatchVector.add(
                                PearlCatchVector.scale(chargeDirection, PROJECTILE_SPEED), playerMotion),
                                SPREAD_OFFSETS[x] * PROJECTILE_SPREAD,
                                SPREAD_OFFSETS[y] * PROJECTILE_SPREAD,
                                SPREAD_OFFSETS[z] * PROJECTILE_SPREAD);
                        boolean hit = false;
                        for (int pearlTick = adjustedChargeTick + 2; pearlTick <= trajectory.lastTick; ++pearlTick) {
                            int chargeFlightTicks = pearlTick - adjustedChargeTick - 1;
                            if (chargeFlightTicks > 30
                                    || collisionLimits != null && chargeFlightTicks > collisionLimits[sampleIndex]) break;
                            PearlCatchVector chargePosition = PearlCatchVector.add(
                                    chargeOrigin, PearlCatchVector.scale(chargeMotion, chargeFlightTicks));
                            if (intersectsProjectile(trajectory.positionsBeforeStep[pearlTick],
                                    trajectory.positionsAfterCollision[pearlTick], chargePosition, pearlTick)
                                    && (!rejectBlockedPaths
                                            || !this.isPathBlocked(chargeOrigin, chargePosition, player))) {
                                hit = true;
                                break;
                            }
                        }
                        if (hit) {
                            probability += THROW_TICK_WEIGHTS[i] * SPREAD_WEIGHTS[x]
                                    * SPREAD_WEIGHTS[y] * SPREAD_WEIGHTS[z];
                        }
                    }
                }
            }
        }
        return probability;
    }

    private int[] calculateSpreadCollisionLimits(
            EntityPlayerSP player, PearlCatchVector chargeOrigin,
            PearlCatchVector chargeDirection, PearlCatchVector playerMotion) {
        int sampleCount = SPREAD_OFFSETS.length;
        int[] collisionLimits = new int[sampleCount * sampleCount * sampleCount];
        int sampleIndex = 0;
        for (int x = 0; x < sampleCount; ++x) {
            for (int y = 0; y < sampleCount; ++y) {
                for (int z = 0; z < sampleCount; ++z) {
                    PearlCatchVector chargeMotion = PearlCatchVector.add(PearlCatchVector.add(
                            PearlCatchVector.scale(chargeDirection, PROJECTILE_SPEED), playerMotion),
                            SPREAD_OFFSETS[x] * PROJECTILE_SPREAD,
                            SPREAD_OFFSETS[y] * PROJECTILE_SPREAD,
                            SPREAD_OFFSETS[z] * PROJECTILE_SPREAD);
                    collisionLimits[sampleIndex++] = this.rayTraceFlightTicks(chargeOrigin, chargeMotion, player);
                }
            }
        }
        return collisionLimits;
    }

    private int findMaxChargeFlightTicks(
            EntityPlayerSP player, PearlTrajectory trajectory, PearlCatchVector chargeDirection,
            PearlCatchVector chargeOrigin, PearlCatchVector playerMotion, int chargeTick) {
        PearlCatchVector chargeMotion = PearlCatchVector.add(
                PearlCatchVector.scale(chargeDirection, PROJECTILE_SPEED), playerMotion);
        int maximumFlightTicks = 0;
        for (int tickOffset : THROW_TICK_OFFSETS) {
            int adjustedChargeTick = chargeTick + tickOffset;
            for (int pearlTick = adjustedChargeTick + 2; pearlTick <= trajectory.lastTick; ++pearlTick) {
                int chargeFlightTicks = pearlTick - adjustedChargeTick - 1;
                if (chargeFlightTicks > 30) break;
                PearlCatchVector chargePosition = PearlCatchVector.add(
                        chargeOrigin, PearlCatchVector.scale(chargeMotion, chargeFlightTicks));
                if (intersectsProjectile(trajectory.positionsBeforeStep[pearlTick],
                        trajectory.positionsAfterCollision[pearlTick], chargePosition, pearlTick)
                        && !this.isPathBlocked(chargeOrigin, chargePosition, player)) {
                    maximumFlightTicks = Math.max(maximumFlightTicks, chargeFlightTicks);
                    break;
                }
            }
        }
        return maximumFlightTicks > 0 ? maximumFlightTicks : 30;
    }

    private PearlTrajectory simulatePearl(EntityPlayerSP player, ProjectileState initialState, int maximumTicks) {
        PearlCatchVector[] positionsBeforeStep = new PearlCatchVector[maximumTicks + 1];
        PearlCatchVector[] positionsAfterCollision = new PearlCatchVector[maximumTicks + 1];
        PearlCatchVector position = initialState.position;
        PearlCatchVector motion = initialState.motion;
        Entity raySource = this.spawnedPearl == null ? player : this.spawnedPearl;
        int lastTick = maximumTicks;
        for (int tick = 1; tick <= maximumTicks; ++tick) {
            PearlCatchVector previousPosition = position;
            motion = PearlCatchVector.scale(
                    PearlCatchVector.add(motion, 0.0, -PROJECTILE_GRAVITY, 0.0), PROJECTILE_DRAG);
            position = PearlCatchVector.add(previousPosition, motion);
            CollisionStep collision = this.tracePearlStep(previousPosition, position, raySource);
            positionsBeforeStep[tick] = previousPosition;
            positionsAfterCollision[tick] = collision.position;
            if (collision.collided) {
                lastTick = tick;
                break;
            }
        }
        return new PearlTrajectory(positionsBeforeStep, positionsAfterCollision, lastTick);
    }

    private CollisionStep tracePearlStep(PearlCatchVector start, PearlCatchVector end, Entity raySource) {
        RayTraceResult hit = Minecraft.theWorld().K(Vec3.create(start.x, start.y, start.z),
                Vec3.create(end.x, end.y, end.z), true, true, false, raySource);
        if (hit.isNull() || !hit.isBlockHit()) return new CollisionStep(end, false);
        Vec3 hitPosition = hit.getHitVec();
        return new CollisionStep(new PearlCatchVector(
                hitPosition.getX(), hitPosition.getY(), hitPosition.getZ()), true);
    }

    private int rayTraceFlightTicks(PearlCatchVector start, PearlCatchVector motion, Entity raySource) {
        PearlCatchVector end = PearlCatchVector.add(start, PearlCatchVector.scale(motion, 30.0));
        RayTraceResult hit = Minecraft.theWorld().K(Vec3.create(start.x, start.y, start.z),
                Vec3.create(end.x, end.y, end.z), false, true, false, raySource);
        if (hit.isNull() || !hit.isBlockHit()) return 30;
        Vec3 hitVector = hit.getHitVec();
        PearlCatchVector hitPosition = new PearlCatchVector(
                hitVector.getX(), hitVector.getY(), hitVector.getZ());
        double speed = Math.sqrt(PearlCatchVector.dot(motion, motion));
        if (speed < 1.0E-9) return 0;
        double distance = Math.sqrt(PearlCatchVector.distanceSquared(start, hitPosition));
        int flightTicks = (int)Math.ceil(distance / speed - 1.0E-9) - 1;
        return Math.max(0, Math.min(30, flightTicks));
    }

    private boolean isPathBlocked(PearlCatchVector start, PearlCatchVector end, Entity raySource) {
        RayTraceResult hit = Minecraft.theWorld().K(Vec3.create(start.x, start.y, start.z),
                Vec3.create(end.x, end.y, end.z), false, true, false, raySource);
        return hit.isNotNull() && hit.isBlockHit();
    }

    private static boolean intersectsProjectile(
            PearlCatchVector segmentStart, PearlCatchVector segmentEnd,
            PearlCatchVector projectilePosition, int tick) {
        double expansion = Math.max(0.0, Math.min(COLLISION_EXPANSION_LIMIT, (tick - 2) / 20.0));
        double[] interval = {0.0, 1.0};
        PearlCatchVector segmentDelta = PearlCatchVector.subtract(segmentEnd, segmentStart);
        return clipAxis(segmentStart.x, segmentDelta.x,
                projectilePosition.x - COLLISION_HORIZONTAL_RADIUS - expansion,
                projectilePosition.x + COLLISION_HORIZONTAL_RADIUS + expansion, interval)
                && clipAxis(segmentStart.y, segmentDelta.y,
                        projectilePosition.y + COLLISION_MIN_Y - expansion,
                        projectilePosition.y + COLLISION_MAX_Y + expansion, interval)
                && clipAxis(segmentStart.z, segmentDelta.z,
                        projectilePosition.z - COLLISION_HORIZONTAL_RADIUS - expansion,
                        projectilePosition.z + COLLISION_HORIZONTAL_RADIUS + expansion, interval);
    }

    private static boolean clipAxis(
            double start, double delta, double minimum, double maximum, double[] interval) {
        if (Math.abs(delta) < 1.0E-9) return start >= minimum && start <= maximum;
        double entry = (minimum - start) / delta;
        double exit = (maximum - start) / delta;
        if (entry > exit) {
            double swap = entry;
            entry = exit;
            exit = swap;
        }
        interval[0] = Math.max(interval[0], entry);
        interval[1] = Math.min(interval[1], exit);
        return interval[0] <= interval[1];
    }

    private boolean matchesScheduledPlayerMotion(EntityPlayerSP player) {
        if (this.plan.playerPositionAtCharge == null || this.plan.playerMotion == null) return false;
        int ticksUntilCharge = this.scheduledChargeTick - this.ticksSincePearlThrow;
        if (ticksUntilCharge < 0) return false;
        PearlCatchVector expectedCurrentPosition = PearlCatchVector.subtract(
                this.plan.playerPositionAtCharge,
                PearlCatchVector.scale(this.plan.playerMotion, ticksUntilCharge));
        PearlCatchVector currentPosition = new PearlCatchVector(player.z(), player.N() + player.Y(), player.h());
        PearlCatchVector currentMotion = this.getPlayerMotion(player);
        double positionErrorSquared = PearlCatchVector.distanceSquared(currentPosition, expectedCurrentPosition);
        if (positionErrorSquared > 0.01) return false;
        double motionToleranceSquared = PLAYER_MOTION_TOLERANCE_SQUARED;
        if (this.currentAim) {
            double collisionAllowance = Math.min(COLLISION_HORIZONTAL_RADIUS,
                    Math.min(-COLLISION_MIN_Y, COLLISION_MAX_Y)) + COLLISION_EXPANSION_LIMIT;
            int predictionTicks = ticksUntilCharge + Math.max(1, this.plan.chargeFlightTicks);
            double remainingAllowance = Math.max(0.0, collisionAllowance - Math.sqrt(positionErrorSquared));
            double motionAllowance = remainingAllowance / predictionTicks;
            motionToleranceSquared = Math.min(motionToleranceSquared, motionAllowance * motionAllowance);
        }
        return PearlCatchVector.distanceSquared(currentMotion, this.plan.playerMotion) <= motionToleranceSquared;
    }

    private boolean isScheduledChargeValid(EntityPlayerSP player) {
        return this.ticksSincePearlThrow == this.scheduledChargeTick
                && this.matchesScheduledPlayerMotion(player);
    }

    private ProjectileState createPearlState(EntityPlayerSP player, float yaw, float pitch) {
        PearlCatchVector position = new PearlCatchVector(player.z(), player.N() + player.Y() - 0.1, player.h());
        PearlCatchVector playerMotion = this.getPlayerMotion(player);
        PearlCatchVector pearlMotion = PearlCatchVector.add(
                PearlCatchVector.scale(direction(yaw, pitch), PROJECTILE_SPEED), playerMotion);
        return new ProjectileState(position, pearlMotion);
    }

    private PearlCatchVector getPlayerMotion(EntityPlayerSP player) {
        return new PearlCatchVector(player.z() - player.M(),
                player.b$src$Z$fqlxe4() ? 0.0 : player.N() - player.W(),
                player.h() - player.m$src$D$fwnne5());
    }

    private static PearlCatchVector predictPearlPosition(
            PearlCatchVector start, PearlCatchVector playerMotion, int ticks) {
        if (ticks <= 0) return start;
        double dragDistance = accumulatedDrag(ticks);
        double gravityDistance = 98.99999999999991 * (ticks - dragDistance);
        return PearlCatchVector.add(PearlCatchVector.add(
                start, PearlCatchVector.scale(playerMotion, dragDistance)),
                0.0, -PROJECTILE_GRAVITY * gravityDistance, 0.0);
    }

    private static double accumulatedDrag(int ticks) {
        if (ticks <= 0) return 0.0;
        return PROJECTILE_DRAG * (1.0 - Math.pow(PROJECTILE_DRAG, ticks)) / (1.0 - PROJECTILE_DRAG);
    }

    private static PearlCatchVector direction(float yaw, float pitch) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        return new PearlCatchVector(-Math.sin(yawRadians) * Math.cos(pitchRadians),
                -Math.sin(pitchRadians), Math.cos(yawRadians) * Math.cos(pitchRadians));
    }

    private int calculateAimTicks(PearlCatchVector fromDirection, PearlCatchVector toDirection) {
        double dot = MathUtil.clamp(PearlCatchVector.dot(fromDirection, toDirection), -1.0, 1.0);
        double angle = Math.toDegrees(Math.acos(dot));
        int rotationTicks = (int)Math.ceil(angle / (ROTATION_DEGREES_PER_SPEED * this.aimSpeed.getValue()));
        return rotationTicks + 2;
    }

    private boolean isManagedRotationAligned(float yaw, float pitch) {
        PearlCatchVector managedDirection = direction(
                RotationManager.INSTANCE.getManagedYaw(), RotationManager.INSTANCE.getManagedPitch());
        double dot = MathUtil.clamp(PearlCatchVector.dot(managedDirection, direction(yaw, pitch)), -1.0, 1.0);
        return Math.toDegrees(Math.acos(dot)) <= AIM_TOLERANCE;
    }

    private boolean waitForRotation(float yaw, float pitch) {
        if (this.isManagedRotationAligned(yaw, pitch)) return true;
        if (++this.rotationWaitTicks >= 40) this.setEnabled(false, true);
        return false;
    }

    private boolean isVisiblePitchReady(float targetPitch) {
        if (this.rotationController != null && this.rotationController.isComplete()) return true;
        float managedPitch = RotationManager.INSTANCE.getManagedPitch();
        if (Math.abs(MathUtil.wrapAngleTo180(managedPitch - targetPitch)) <= VISIBLE_AIM_PITCH_TOLERANCE) {
            return true;
        }
        return ++this.rotationWaitTicks >= 40;
    }

    private boolean acquireRotationControl() {
        return this.rotationClaim.isOwnedBy(this)
                || this.rotationClaim.acquire(this, this.silentAim.getEffectiveValue());
    }

    private FixedRotationController createRetainedRotationController(float yaw, float pitch) {
        FixedRotationController controller = this.silentAim.getEffectiveValue()
                ? new AdaptiveRotationController(yaw, pitch) : new FixedRotationController(yaw, pitch);
        controller.setScaleAxesProportionally(true);
        controller.setTolerance(0.25f);
        controller.setLinearAcceleration(true);
        controller.setClampStepToRemaining(true);
        controller.setRetainAfterCompletion(true);
        controller.setRandomizeMovement(false);
        controller.setSpeed(this.aimSpeed.getValue().floatValue());
        return controller;
    }

    private FixedRotationController createNonRetainedRotationController(float yaw, float pitch) {
        FixedRotationController controller = this.silentAim.getEffectiveValue()
                ? new AdaptiveRotationController(yaw, pitch) : new FixedRotationController(yaw, pitch);
        controller.setScaleAxesProportionally(true);
        controller.setTolerance(1.0f);
        controller.setLinearAcceleration(true);
        controller.setClampStepToRemaining(true);
        controller.setRetainAfterCompletion(false);
        controller.setRandomizeMovement(false);
        controller.setSpeed(this.aimSpeed.getValue().floatValue());
        return controller;
    }

    private void updateRotation(float yaw, float pitch) {
        if (this.rotationController == null) {
            this.rotationController = this.createRetainedRotationController(yaw, pitch);
            RotationManager.INSTANCE.setController(this.rotationController);
            return;
        }
        if (this.rotationController instanceof AdaptiveRotationController) {
            ((AdaptiveRotationController)this.rotationController).setRelativeMode(false);
        }
        this.rotationController.setTargetRotation(yaw, pitch);
        if (RotationManager.INSTANCE.getActiveController() != this.rotationController) {
            RotationManager.INSTANCE.setController(this.rotationController);
        }
    }

    private void releaseRotationController() {
        if (this.rotationController != null) {
            RotationManager.INSTANCE.releaseController(this.rotationController);
            this.rotationController = null;
        }
    }

    private int findPearlSlot(InventoryPlayer inventory) {
        for (int slot = 0; slot < 9; ++slot) {
            ItemStack stack = inventory.c(slot);
            if (stack.isNotNull() && !stack.r() && stack.getItem().isNotNull()
                    && stack.getItem().isInstance(MappedClasses.ZH)) return slot;
        }
        return -1;
    }

    private int findWindChargeSlot(InventoryPlayer inventory) {
        Item expectedItem = Item.L("minecraft:wind_charge");
        for (int slot = 0; slot < 9; ++slot) {
            ItemStack stack = inventory.c(slot);
            if (stack.isNull() || stack.r() || stack.getItem().isNull()) continue;
            Item item = stack.getItem();
            if (expectedItem != null && expectedItem.isNotNull() && item.equals(expectedItem)) return slot;
            String itemName = item.toString();
            if (itemName.contains("Wind Charge") || itemName.contains("Windcharge")) return slot;
        }
        return -1;
    }

    private void useSelectedItem() {
        KeyBinding useKey = Minecraft.gameSettings().b$src$Lgg_vape_wrapper_impl_KeyBinding_$1yi3362();
        this.rightClickUseClaim.blockUse();
        KeyBinding.setKeyBindState(useKey, true);
        KeyBinding.onTick(useKey);
        KeyBinding.setKeyBindState(useKey, false);
        this.rightClickUseClaim.clearClaimed();
    }
}
