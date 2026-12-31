package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "tick", at = @At("RETURN"))
    private void blockwright$afterTick(CallbackInfo info) {
        AgentHooks.onTickEnd((Minecraft) (Object) this);
    }

    // Skip the acquire, never only the present: renderFrame returns at once while a texture is still acquired.
    // Unacquired, its own isAcquired() checks leave out the blit and the present.
    @Redirect(
        method = "renderFrame(Z)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V")
    )
    private void blockwright$skipAcquire(GpuSurface surface) throws SurfaceException {
        if (!AgentHooks.skipsPresent()) surface.acquireNextTexture();
    }

    @Inject(method = "renderFrame(Z)V", at = @At("RETURN"))
    private void blockwright$afterFrame(boolean advanceGameTime, CallbackInfo info) {
        AgentHooks.onFrameEnd();
    }
}
