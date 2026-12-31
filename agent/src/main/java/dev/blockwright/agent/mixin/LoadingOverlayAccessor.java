package dev.blockwright.agent.mixin;

import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LoadingOverlay.class)
public interface LoadingOverlayAccessor {
    @Accessor("fadeOutStart")
    long blockwrightFadeOutStart();

    @Accessor("fadeInStart")
    long blockwrightFadeInStart();

    @Accessor("fadeInStart")
    void blockwrightSetFadeInStart(long millis);
}
