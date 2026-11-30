package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Main.class)
abstract class MainArgsMixin {
    @ModifyVariable(method = "main", at = @At("HEAD"), argsOnly = true)
    private static String[] blockwright$accessToken(String[] args) {
        return AgentHooks.withAccessToken(args);
    }
}
