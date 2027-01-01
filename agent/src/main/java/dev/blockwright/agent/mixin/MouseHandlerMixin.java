package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
    @Inject(method = "resyncMousePosition()V", at = @At("HEAD"), cancellable = true)
    private void blockwright$resync(CallbackInfo info) {
        if (AgentHooks.blocksPhysicalInput()) {
            info.cancel();
        }
    }

    @Inject(method = "getScaledXPos(Lcom/mojang/blaze3d/platform/Window;)D", at = @At("HEAD"), cancellable = true)
    private void blockwright$x(CallbackInfoReturnable<Double> info) {
        Double x = AgentHooks.cursorX();
        if (x != null) {
            info.setReturnValue(x);
        }
    }

    @Inject(method = "getScaledYPos(Lcom/mojang/blaze3d/platform/Window;)D", at = @At("HEAD"), cancellable = true)
    private void blockwright$y(CallbackInfoReturnable<Double> info) {
        Double y = AgentHooks.cursorY();
        if (y != null) {
            info.setReturnValue(y);
        }
    }
}
