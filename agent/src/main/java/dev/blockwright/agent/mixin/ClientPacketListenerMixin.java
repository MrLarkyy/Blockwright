package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Observation only: nothing is cancelled or changed.
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    private static final String START_WAITING =
        "Lnet/minecraft/client/multiplayer/ClientPacketListener;startWaitingForNewLevel(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/gui/screens/LevelLoadingScreen$Reason;)V";
    private static final String LOADING_REASON =
        "Lnet/minecraft/client/multiplayer/ClientPacketListener;determineLevelLoadingReason(ZLnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/client/gui/screens/LevelLoadingScreen$Reason;";

    // The login packet loads exactly one level, on the client thread.
    @Inject(method = "handleLogin", at = @At(value = "INVOKE", target = START_WAITING))
    private void blockwright$login(ClientboundLoginPacket packet, CallbackInfo info) {
        AgentHooks.onLogin(packet);
    }

    // After the thread check, before the old player is replaced, so the hook runs once and still sees the old dimension.
    @Inject(method = "handleRespawn", at = @At(value = "INVOKE", target = LOADING_REASON))
    private void blockwright$respawn(ClientboundRespawnPacket packet, CallbackInfo info) {
        AgentHooks.onRespawn(packet);
    }
}
