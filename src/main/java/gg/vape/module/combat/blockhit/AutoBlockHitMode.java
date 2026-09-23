package gg.vape.module.combat.blockhit;

import gg.vape.config.ClientSettings;
import gg.vape.event.EventHandler;
import gg.vape.event.impl.EventMouseButton;
import gg.vape.module.Mod;
import gg.vape.module.combat.BlockHit;
import gg.vape.rotation.RotationManager;
import gg.vape.utils.ItemStackScoreUtil;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RayTraceResult;
import gg.vape.wrapper.impl.RayTraceResult_type;

public class AutoBlockHitMode extends BlockHitMode {
    private int targetStreak = 1;

    public AutoBlockHitMode(Mod parent, String name) {
        super(parent, name);
    }

    @Override
    public boolean isBlocking() {
        return this.shouldBlock();
    }

    @EventHandler
    public void onMouseButton(EventMouseButton event) {
        BlockHit parent = (BlockHit) this.getParent();
        if (!parent.isHoldingSword()) {
            return;
        }
        int buttonBinding = -100 + event.getButton();
        if (event.getButtonState()
                && buttonBinding == Minecraft.gameSettings().b$src$Lgg_vape_wrapper_impl_KeyBinding_$1yi3362().getKeyCode()
                && parent.requiresMouseDown() && ClientSettings.isAttackButtonDown()) {
            event.setCancelled(true);
        }
    }

    @Override
    public boolean shouldBlock() {
        BlockHit parent = (BlockHit) this.getParent();
        if (parent.requiresMouseDown() && !ClientSettings.isUseItemButtonDown()) {
            return false;
        }
        EntityPlayerSP player = Minecraft.thePlayer();
        ItemStack itemStack = player.B$src$Lgg_vape_wrapper_impl_ItemStack_$impdvt();
        if (itemStack.isNull() || itemStack.getItem().isNull() || !ItemStackScoreUtil.h(itemStack.getItem())) {
            return false;
        }
        RayTraceResult rayTrace = RotationManager.INSTANCE.getExtendedReachRayTrace();
        boolean targetingEntity = rayTrace.isNotNull()
                && rayTrace.getTypeOfHit().equals(RayTraceResult_type.entity());
        boolean shouldBlock = this.targetStreak == 1 && targetingEntity;
        if (this.targetStreak >= 3) {
            this.targetStreak = 0;
        }
        this.targetStreak = targetingEntity ? this.targetStreak + 1 : 1;
        return shouldBlock;
    }
}
