package dev.blockwright.agent.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.blockwright.agent.AgentHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(InputConstants.class)
abstract class InputConstantsMixin {
    // Only the SDL calls are cut; MouseHandler keeps its own grabbed state, which game logic reads.
    @Inject(
        method = {
            "grabMouse(Lcom/mojang/blaze3d/platform/Window;DD)V",
            "releaseMouse(Lcom/mojang/blaze3d/platform/Window;DD)V"
        },
        at = @At("HEAD"),
        cancellable = true,
        require = 2
    )
    private static void blockwright$cursor(CallbackInfo info) {
        if (AgentHooks.blocksPhysicalInput()) {
            info.cancel();
        }
    }

    @Inject(method = "isKeyDown(I)Z", at = @At("HEAD"), cancellable = true)
    private static void blockwright$keyDown(CallbackInfoReturnable<Boolean> info) {
        if (AgentHooks.blocksPhysicalInput()) {
            info.setReturnValue(false);
        }
    }
}
