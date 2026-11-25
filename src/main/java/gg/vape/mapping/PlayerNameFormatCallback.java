package gg.vape.mapping;

import gg.vape.event.impl.EventNameFormat;
import gg.vape.mapping.InsertedEventCallback;
import gg.vape.module.render.entity.RenderEntityContextCache;
import gg.vape.wrapper.impl.EntityPlayer;
import gg.vape.wrapper.impl.ITextComponent;

public class PlayerNameFormatCallback
implements InsertedEventCallback {
    private static final ThreadLocal<Boolean> formatting = new ThreadLocal<Boolean>();
    private final Object U;
    private ITextComponent I;

    private ITextComponent grabDisplayName(EntityPlayer entityPlayer) {
        return RenderEntityContextCache.getDisplayName(entityPlayer);
    }

    @Override
    public boolean fire() {
        if (Boolean.TRUE.equals(formatting.get())) {
            return false;
        }
        formatting.set(Boolean.TRUE);
        try {
            EntityPlayer entityPlayer = new EntityPlayer(this.U);
            ITextComponent iTextComponent = RenderEntityContextCache.getCustomName(entityPlayer);
            if (iTextComponent != null) {
                this.I = iTextComponent;
            } else {
                iTextComponent = this.grabDisplayName(entityPlayer);
                this.I = new ITextComponent(iTextComponent);
                EventNameFormat eventNameFormat = new EventNameFormat(entityPlayer, this.I);
                eventNameFormat.fire();
                this.I = eventNameFormat.getDisplayName();
                RenderEntityContextCache.setCustomName(entityPlayer, this.I);
            }
            return true;
        } finally {
            // Nested hooks must leave the outer guard set. Also restore it
            // when name lookup or a listener throws, and isolate game threads.
            formatting.remove();
        }
    }

    public PlayerNameFormatCallback(Object object) {
        this.U = object;
    }

    public ITextComponent getDisplayName() {
        return this.I;
    }


    public Object getRawDisplayName() {
        return this.I.getObject();
    }
}

