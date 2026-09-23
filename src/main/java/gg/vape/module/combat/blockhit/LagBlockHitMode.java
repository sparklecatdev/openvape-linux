package gg.vape.module.combat.blockhit;

import gg.vape.combat.AttackPacketTimingTracker;
import gg.vape.config.ClientSettings;
import gg.vape.event.EventHandler;
import gg.vape.event.EventPriority;
import gg.vape.event.impl.EventPacketSend;
import gg.vape.event.impl.EventPreTick;
import gg.vape.event.impl.EventTickBase;
import gg.vape.input.InputEventDispatcher;
import gg.vape.input.KeyBindingInputState;
import gg.vape.mapping.MappedClasses;
import gg.vape.module.Mod;
import gg.vape.module.combat.BlockHit;
import gg.vape.module.control.PrimaryActionControlClaim;
import gg.vape.module.control.SharedModuleControlClaims;
import gg.vape.utils.ItemStackScoreUtil;
import gg.vape.utils.TimerUtil;
import gg.vape.utils.network.PacketDispatchGuard;
import gg.vape.value.RandomValue;
import gg.vape.wrapper.impl.CPacketPlayerDigging;
import gg.vape.wrapper.impl.EntityLivingBase;
import gg.vape.wrapper.impl.ForgeVersion;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.NetHandlerPlayClientImpl;
import gg.vape.wrapper.impl.NetworkManager;
import gg.vape.wrapper.impl.Packet;
import gg.vape.wrapper.impl.PlayerDiggingAction;

import java.util.LinkedList;
import java.util.Queue;

public class LagBlockHitMode extends BlockHitMode {
    private final Queue<EventPacketSend> queuedPackets = new LinkedList<>();
    private final PrimaryActionControlClaim primaryActionClaim = SharedModuleControlClaims.primaryAction;
    private final TimerUtil bufferTimer = new TimerUtil();
    private final RandomValue delay = RandomValue.create(this, "Delay", "#", "", 0.0, 50.0, 100.0, 500.0);
    private final PacketDispatchGuard dispatchGuard = PacketDispatchGuard.b;
    private int delayMillis;
    private boolean blockCycleCompleted;
    private boolean blocking;
    private boolean bufferingPackets;

    public LagBlockHitMode(Mod parent, String name) {
        super(parent, name);
        this.addValue(this.delay);
        this.primaryActionClaim.setPriority(this, 5);
    }

    @EventHandler
    public void onTick(EventPreTick event) {
        if (Minecraft.thePlayer().isNull() || !InputEventDispatcher.getInstance().getFocusState().isFocused()) {
            return;
        }
        BlockHit parent = (BlockHit) this.getParent();
        if (this.findTarget() != null) {
            boolean shouldBlock = this.isHoldingSword();
            if (parent.requiresMouseDown() && !ClientSettings.isUseItemButtonDown()) {
                shouldBlock = false;
            }
            if (this.hurtTimeExpired(event)) {
                this.resetBlockingCycle();
                return;
            }
            if (shouldBlock) {
                if (this.bufferingPackets && this.bufferTimer.hasTimeElapsed(this.delayMillis - 50)) {
                    this.setBlocking(true);
                    return;
                }
                if (!this.blockCycleCompleted) {
                    if (!this.blocking) {
                        this.setBlocking(true);
                    } else {
                        this.setBlocking(false);
                        this.blockCycleCompleted = true;
                    }
                } else if (!this.blocking && !event.getThePlayer().o$src$Z$1iprrmi()) {
                    this.blockCycleCompleted = false;
                }
            } else if (this.blocking) {
                this.resetBlockingCycle();
            }
            return;
        }
        if (this.isHoldingSword() && parent.requiresMouseDown() && parent.ignoreManualBlock.getEffectiveValue()
                && !this.bufferingPackets && ClientSettings.isUseItemButtonDown()
                && Minecraft.thePlayer().o$src$Z$1iprrmi()) {
            KeyBindingInputState.sendRightButtonUp();
            this.blocking = false;
            this.blockCycleCompleted = false;
            return;
        }
        if (this.hurtTimeExpired(event) || this.blocking) {
            this.resetBlockingCycle();
        }
    }

    private boolean hurtTimeExpired(EventPreTick event) {
        return event.getThePlayer().c$src$I$15a9iwo()
                > AttackPacketTimingTracker.INSTANCE.getExpectedHurtTimeTicks() + 1;
    }

    private void resetBlockingCycle() {
        this.setBlocking(false);
        this.blockCycleCompleted = false;
    }

    @Override
    public boolean isBlocking() {
        return this.blocking;
    }

    public void setBlocking(boolean blocking) {
        if (this.blocking == blocking) {
            return;
        }
        this.blocking = blocking;
        if (blocking) {
            KeyBindingInputState.sendRightButtonDown();
        } else {
            KeyBindingInputState.sendRightButtonUp();
        }
    }

    private boolean isReleaseUseItemPacket(Packet packet) {
        if (!packet.isInstance(MappedClasses.DN)) {
            return false;
        }
        CPacketPlayerDigging diggingPacket = new CPacketPlayerDigging(packet);
        return ForgeVersion.MC_1_8_9.d()
                ? diggingPacket.getAction().equals(PlayerDiggingAction.releaseUseItem())
                : diggingPacket.getLegacyActionId() == 5;
    }

    private void flushPackets() {
        if (!Thread.currentThread().equals(EventTickBase.PRE_TICK_EXECUTOR.getOwnerThread())) {
            return;
        }
        NetHandlerPlayClientImpl connection = Minecraft.thePlayer().sendQueue();
        NetworkManager networkManager = connection.a();
        PacketDispatchGuard.b(networkManager, this::flushQueuedPackets);
    }

    @Override
    public String getDetailedSuffix() {
        String displayText = "Lag " + this.delay.getDisplayValue() + "ms";
        return this.bufferingPackets ? "\u00a7c" + displayText : displayText;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPacketSend(EventPacketSend event) {
        if (event.isCanceled() || event.wasModified()) {
            return;
        }
        Packet packet = event.getPacket();
        if (this.dispatchGuard.R(packet) || Minecraft.thePlayer().isNull() || packet.isInstance(MappedClasses.VP)
                || !Thread.currentThread().equals(EventTickBase.PRE_TICK_EXECUTOR.getOwnerThread())) {
            return;
        }
        if (this.bufferingPackets) {
            boolean targetLost = this.findTarget() == null || !this.isHoldingSword();
            if (targetLost || this.bufferTimer.hasTimeElapsed(this.delayMillis)) {
                this.flushPackets();
                this.bufferingPackets = false;
                this.blockCycleCompleted = false;
            } else {
                this.queuedPackets.add(event);
                event.setCancelled(true);
            }
            return;
        }
        if (this.isReleaseUseItemPacket(packet)) {
            this.primaryActionClaim.markClaimed();
            this.queuedPackets.add(event);
            event.setCancelled(true);
            this.bufferingPackets = true;
            this.delayMillis = (int) this.delay.getRandomValue();
            this.bufferTimer.reset();
        }
        if (!this.bufferingPackets && this.queuedPackets.isEmpty()) {
            this.primaryActionClaim.clearClaimed();
            this.dispatchGuard.J(packet);
        }
    }

    public EntityLivingBase findTarget() {
        BlockHit parent = (BlockHit) this.getParent();
        return parent.findTarget(parent.targetAngle.getValue(), parent.targetDistance.getValue());
    }

    private boolean isHoldingSword() {
        return Minecraft.currentScreen().isNull() && Minecraft.thePlayer().getHeldItemHand().isNotNull()
                && ItemStackScoreUtil.h(Minecraft.thePlayer().getHeldItemHand().getItem());
    }

    private void flushQueuedPackets() {
        for (EventPacketSend event : this.queuedPackets) {
            this.dispatchGuard.o(event);
        }
        this.queuedPackets.clear();
    }
}
