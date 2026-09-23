package gg.vape.module.utility;

import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventEntityJoinWorld;
import gg.vape.event.impl.EventPreTick;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.UtilityMod;
import gg.vape.module.control.RightClickUseControlClaim;
import gg.vape.module.control.SharedModuleControlClaims;
import gg.vape.module.render.proj.EnderPearlProjectileBridge;
import gg.vape.module.utility.pearlcatch.PearlCatchPlan;
import gg.vape.module.utility.pearlcatch.PearlCatchState;
import gg.vape.module.utility.pearlcatch.PearlCatchVector;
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

public class PearlCatch extends UtilityMod {
    private static final double PROJECTILE_SPEED = 1.5;
    private static final double PROJECTILE_GRAVITY = 0.03;
    private static final double PROJECTILE_DRAG = 0.99;
    private final ModeOption upwardMode = new ModeOption("Upward");
    private final ModeOption currentAimMode = new ModeOption("Current aim");
    private final ModeValue aimMode;
    private final NumberValue aimSpeed;
    private final BooleanValue silentAim;
    private final NumberValue chargeDelay;
    private final RightClickUseControlClaim rightClickUseClaim = SharedModuleControlClaims.rightClickUse;
    private final RotationControlClaim rotationClaim = SharedModuleControlClaims.rotation;
    private PearlCatchState state = PearlCatchState.IDLE;
    private PearlCatchPlan plan = PearlCatchPlan.idle();
    private FixedRotationController rotationController;
    private EnderPearlProjectileBridge spawnedPearl;
    private int pearlSlot = -1;
    private int windChargeSlot = -1;
    private int originalSlot = -1;
    private int waitingTicks;
    private int rotationWaitTicks;
    private boolean currentAim;

    public PearlCatch() {
        super("PearlCatch", "Throws a pearl, then throws a wind charge to catch it");
        this.aimMode = ModeValue.create((Object)this, "Aim mode",
                "Upward - throws the pearl straight up\nCurrent aim - throws the wind charge where you were looking",
                (ModeSelection)this.upwardMode, this.upwardMode, this.currentAimMode);
        this.aimSpeed = NumberValue.create(this, "Aim speed", "#.#", "", 1.0, 10.0, 10.0);
        this.silentAim = BooleanValue.create(this, "Silent aim", true);
        this.chargeDelay = NumberValue.create(this, "Charge delay", "#", " ticks",
                0.0, 0.0, 10.0, 1.0,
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
        if (this.pearlSlot < 0 || this.windChargeSlot < 0) {
            this.setEnabled(false, true);
            return;
        }
        this.originalSlot = inventory.v();
        this.currentAim = this.currentAimMode.isSelected();
        float yaw = RotationManager.getViewYaw(player);
        float pitch = RotationManager.getViewPitch(player);
        this.plan = this.currentAim ? this.findCurrentAimPlan(player, yaw, pitch) : this.findUpwardPlan(player, yaw);
        if (this.plan == null) {
            this.setEnabled(false, true);
            return;
        }
        this.waitingTicks = 0;
        this.rotationWaitTicks = 0;
        this.spawnedPearl = null;
        this.state = PearlCatchState.AIM_PEARL;
    }

    @Override
    public void onDisable() {
        EntityPlayerSP player = Minecraft.thePlayer();
        if (player.isNotNull() && this.originalSlot >= 0) {
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.originalSlot);
        }
        this.releaseRotationController();
        this.rotationClaim.release(this);
        this.rightClickUseClaim.clearClaimed();
        this.state = PearlCatchState.IDLE;
        this.pearlSlot = -1;
        this.windChargeSlot = -1;
        this.originalSlot = -1;
        this.spawnedPearl = null;
        this.plan = PearlCatchPlan.idle();
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        EntityPlayerSP player = event.getThePlayer();
        if (player.isNull() || Minecraft.theWorld().isNull()) {
            this.setEnabled(false, true);
            return;
        }
        if (this.state == PearlCatchState.AIM_PEARL) {
            if (this.rotateTo(this.plan.pearlYaw, this.plan.pearlPitch)) {
                this.state = PearlCatchState.THROW_PEARL;
            }
        } else if (this.state == PearlCatchState.THROW_PEARL) {
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.pearlSlot);
            this.useSelectedItem();
            this.waitingTicks = 0;
            this.state = PearlCatchState.AIM_CHARGE;
        } else if (this.state == PearlCatchState.AIM_CHARGE) {
            if (this.acquireRotationControl()) {
                this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
                this.rotationWaitTicks = 0;
                this.state = PearlCatchState.WAIT_FOR_CHARGE;
            }
        } else if (this.state == PearlCatchState.WAIT_FOR_CHARGE) {
            if (!this.acquireRotationControl()) {
                return;
            }
            this.updateRotation(this.plan.chargeYaw, this.plan.chargePitch);
            if (++this.waitingTicks >= this.chargeDelay.getValue().intValue()
                    && this.rotationReady(this.plan.chargeYaw, this.plan.chargePitch)) {
                this.state = PearlCatchState.THROW_CHARGE;
            }
        } else if (this.state == PearlCatchState.THROW_CHARGE) {
            player.V$src$Lgg_vape_wrapper_impl_InventoryPlayer_$erqak6().g(this.windChargeSlot);
            this.useSelectedItem();
            this.releaseRotationController();
            this.state = PearlCatchState.DISABLE;
        } else if (this.state == PearlCatchState.DISABLE) {
            this.setEnabled(false, true);
        }
    }

    @EventHandler
    public void onEntityJoinWorld(EventEntityJoinWorld event) {
        if (!this.currentAim || this.spawnedPearl != null
                || this.state != PearlCatchState.AIM_CHARGE && this.state != PearlCatchState.WAIT_FOR_CHARGE) {
            return;
        }
        Entity entity = event.getEntity();
        if (!entity.isInstance(MappedClasses.Zg)) {
            return;
        }
        EnderPearlProjectileBridge pearl = new EnderPearlProjectileBridge(entity.getObject());
        EntityPlayerSP player = Minecraft.thePlayer();
        Entity owner = pearl.getOwnerEntity();
        if (owner.isNotNull() && player.isNotNull() && owner.S() == player.S()) {
            this.spawnedPearl = pearl;
        }
    }

    private PearlCatchPlan findUpwardPlan(EntityPlayerSP player, float yaw) {
        return new PearlCatchPlan(yaw, -90.0f, yaw, -90.0f, null, null, -1, -1);
    }

    private PearlCatchPlan findCurrentAimPlan(EntityPlayerSP player, float chargeYaw, float chargePitch) {
        PearlCatchVector origin = new PearlCatchVector(player.z(), player.N() + player.Y() - 0.1, player.h());
        PearlCatchVector playerMotion = this.getPlayerMotion(player);
        PearlCatchVector chargeDirection = direction(chargeYaw, chargePitch);
        int delay = Math.max(2, this.chargeDelay.getValue().intValue());
        PearlCatchPlan best = null;
        double bestDistance = Double.MAX_VALUE;
        for (float pitch = -90.0f; pitch <= 45.0f; pitch += 3.0f) {
            for (float yawOffset = -90.0f; yawOffset <= 90.0f; yawOffset += 5.0f) {
                float pearlYaw = chargeYaw + yawOffset;
                PearlCatchVector pearlPosition = origin;
                PearlCatchVector pearlMotion = PearlCatchVector.add(
                        PearlCatchVector.scale(direction(pearlYaw, pitch), PROJECTILE_SPEED), playerMotion);
                PearlCatchVector chargePosition = PearlCatchVector.add(origin,
                        PearlCatchVector.scale(playerMotion, delay));
                PearlCatchVector chargeMotion = PearlCatchVector.add(
                        PearlCatchVector.scale(chargeDirection, PROJECTILE_SPEED), playerMotion);
                for (int tick = 1; tick <= delay + 30; ++tick) {
                    pearlMotion = PearlCatchVector.scale(
                            PearlCatchVector.add(pearlMotion, 0.0, -PROJECTILE_GRAVITY, 0.0), PROJECTILE_DRAG);
                    pearlPosition = PearlCatchVector.add(pearlPosition, pearlMotion);
                    if (tick <= delay) continue;
                    chargePosition = PearlCatchVector.add(chargePosition, chargeMotion);
                    double distance = PearlCatchVector.distanceSquared(pearlPosition, chargePosition);
                    if (distance >= bestDistance) continue;
                    bestDistance = distance;
                    best = new PearlCatchPlan(pearlYaw, pitch, chargeYaw, chargePitch,
                            chargePosition, playerMotion, delay, tick - delay);
                }
            }
        }
        return bestDistance <= 2.25 ? best : null;
    }

    private PearlCatchVector getPlayerMotion(EntityPlayerSP player) {
        return new PearlCatchVector(player.z() - player.M(),
                player.b$src$Z$fqlxe4() ? 0.0 : player.N() - player.W(),
                player.h() - player.m$src$D$fwnne5());
    }

    private static PearlCatchVector direction(float yaw, float pitch) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        return new PearlCatchVector(-Math.sin(yawRadians) * Math.cos(pitchRadians),
                -Math.sin(pitchRadians), Math.cos(yawRadians) * Math.cos(pitchRadians));
    }

    private boolean rotateTo(float yaw, float pitch) {
        if (!this.acquireRotationControl()) return false;
        this.updateRotation(yaw, pitch);
        return this.rotationReady(yaw, pitch);
    }

    private boolean rotationReady(float yaw, float pitch) {
        PearlCatchVector managed = direction(RotationManager.INSTANCE.getManagedYaw(), RotationManager.INSTANCE.getManagedPitch());
        double dot = MathUtil.clamp(PearlCatchVector.dot(managed, direction(yaw, pitch)), -1.0, 1.0);
        if (Math.toDegrees(Math.acos(dot)) <= 0.35) return true;
        if (++this.rotationWaitTicks >= 40) this.setEnabled(false, true);
        return false;
    }

    private boolean acquireRotationControl() {
        return this.rotationClaim.isOwnedBy(this)
                || this.rotationClaim.acquire(this, this.silentAim.getEffectiveValue());
    }

    private void updateRotation(float yaw, float pitch) {
        if (this.rotationController == null) {
            this.rotationController = this.silentAim.getEffectiveValue()
                    ? new AdaptiveRotationController(yaw, pitch) : new FixedRotationController(yaw, pitch);
            this.rotationController.setScaleAxesProportionally(true);
            this.rotationController.setLinearAcceleration(true);
            this.rotationController.setClampStepToRemaining(true);
            this.rotationController.setRandomizeMovement(false);
            this.rotationController.setSpeed(this.aimSpeed.getValue().floatValue());
        } else {
            if (this.rotationController instanceof AdaptiveRotationController) {
                ((AdaptiveRotationController)this.rotationController).setRelativeMode(false);
            }
            this.rotationController.setTargetRotation(yaw, pitch);
        }
        RotationManager.INSTANCE.setController(this.rotationController);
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
        Item expected = Item.L("minecraft:wind_charge");
        for (int slot = 0; slot < 9; ++slot) {
            ItemStack stack = inventory.c(slot);
            if (stack.isNull() || stack.r() || stack.getItem().isNull()) continue;
            Item item = stack.getItem();
            if (expected != null && expected.isNotNull() && item.equals(expected)) return slot;
            String name = item.toString();
            if (name.contains("Wind Charge") || name.contains("Windcharge")) return slot;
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
