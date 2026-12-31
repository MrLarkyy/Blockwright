package dev.blockwright.agent.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
    @Accessor("leftPos")
    int blockwrightLeftPos();

    @Accessor("topPos")
    int blockwrightTopPos();

    @Accessor("hoveredSlot")
    Slot blockwrightHoveredSlot();

    @Accessor("hoveredSlot")
    void blockwrightSetHoveredSlot(Slot slot);
}
