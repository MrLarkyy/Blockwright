package dev.blockwright.agent.mixin;

import com.mojang.authlib.GameProfile;
import dev.blockwright.agent.AgentHooks;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SkinManager.class)
abstract class SkinManagerMixin {
    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private void blockwright$defaultSkin(GameProfile profile, CallbackInfoReturnable<CompletableFuture<Optional<PlayerSkin>>> info) {
        if (AgentHooks.blocksSkinLookup()) {
            info.setReturnValue(CompletableFuture.completedFuture(Optional.of(DefaultPlayerSkin.get(profile))));
        }
    }
}
