package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class ClientCommonPacketListenerImplMixin {
    private static final String ON_CLIENT_THREAD =
        "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V";

    @Shadow
    @Final
    protected Connection connection;

    // After the thread check, so the hook runs once, on the client thread.
    @Inject(method = "handleResourcePackPush", at = @At(value = "INVOKE", target = ON_CLIENT_THREAD, shift = At.Shift.AFTER), cancellable = true)
    private void blockwright$resourcePackPush(ClientboundResourcePackPushPacket packet, CallbackInfo info) {
        if (AgentHooks.onResourcePackPush(connection, packet)) info.cancel();
    }

    @Inject(method = "handleResourcePackPop", at = @At(value = "INVOKE", target = ON_CLIENT_THREAD, shift = At.Shift.AFTER), cancellable = true)
    private void blockwright$resourcePackPop(ClientboundResourcePackPopPacket packet, CallbackInfo info) {
        if (AgentHooks.onResourcePackPop(connection, packet)) info.cancel();
    }
}
