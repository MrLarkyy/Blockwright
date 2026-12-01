package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.textures.GpuTextureView;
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

    @Redirect(
        method = "renderFrame(Z)V",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuSurface;blitFromTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"
        )
    )
    private void blockwright$skipBlit(GpuSurface surface, CommandEncoder encoder, GpuTextureView view) {
        if (!AgentHooks.skipsPresent()) surface.blitFromTexture(encoder, view);
    }

    @Redirect(
        method = "renderFrame(Z)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V")
    )
    private void blockwright$skipPresent(GpuSurface surface) {
        if (!AgentHooks.skipsPresent()) surface.present();
    }

    @Inject(method = "renderFrame(Z)V", at = @At("RETURN"))
    private void blockwright$afterFrame(boolean advanceGameTime, CallbackInfo info) {
        AgentHooks.onFrameEnd();
    }
}
