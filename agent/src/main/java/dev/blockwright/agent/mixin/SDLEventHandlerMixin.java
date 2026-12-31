package dev.blockwright.agent.mixin;

import com.mojang.blaze3d.platform.SDLEventHandler;
import dev.blockwright.agent.AgentHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SDLEventHandler.class)
abstract class SDLEventHandlerMixin {
    @Inject(
        method = {
            "handleKeyEvent",
            "handleTextInputEvent",
            "handleTextEditingEvent",
            "handleMouseMotionEvent",
            "handleMouseButtonEvent",
            "handleMouseWheelEvent",
            "handleDropBeginEvent",
            "handleDropFileEvent",
            "handleDropCompleteEvent"
        },
        at = @At("HEAD"),
        cancellable = true,
        require = 9
    )
    private void blockwright$physicalInput(CallbackInfo info) {
        if (AgentHooks.blocksPhysicalInput()) {
            info.cancel();
        }
    }
}
