package dev.blockwright.agent.mixin;

import dev.blockwright.agent.control.SystemMessages;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatListener.class)
abstract class ChatListenerMixin {
    @Inject(method = "handleSystemMessage", at = @At("HEAD"))
    private void blockwright$systemMessage(Component message, boolean overlay, CallbackInfo info) {
        SystemMessages.received(message, overlay);
    }
}
