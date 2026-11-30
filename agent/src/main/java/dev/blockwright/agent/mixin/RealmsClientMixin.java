package dev.blockwright.agent.mixin;

import com.mojang.realmsclient.client.RealmsClient;
import dev.blockwright.agent.AgentHooks;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RealmsClient.class)
abstract class RealmsClientMixin {
    @Inject(method = "fetchFeatureFlags", at = @At("HEAD"), cancellable = true)
    private void blockwright$noRealmsCall(CallbackInfoReturnable<Set<String>> info) {
        if (AgentHooks.blocksRealms()) {
            info.setReturnValue(Set.of());
        }
    }
}
