package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import java.util.List;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ReloadableResourceManager.class)
abstract class ReloadableResourceManagerMixin {
    @Inject(method = "registerReloadListener", at = @At("HEAD"), cancellable = true)
    private void blockwright$filterListener(PreparableReloadListener listener, CallbackInfo info) {
        if (!AgentHooks.keepsReloadListener(listener)) info.cancel();
    }

    @ModifyArg(
        method = "createReload",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;"
        ),
        index = 1
    )
    private List<PreparableReloadListener> blockwright$filterAtReload(List<PreparableReloadListener> listeners) {
        return AgentHooks.reloadListeners(listeners);
    }
}
