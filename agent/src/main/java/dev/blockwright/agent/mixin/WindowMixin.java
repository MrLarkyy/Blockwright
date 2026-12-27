package dev.blockwright.agent.mixin;

import com.mojang.blaze3d.platform.MacosUtil;
import com.mojang.blaze3d.platform.Window;
import dev.blockwright.agent.AgentHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Redirects the call in Window, not MacosUtil itself: its body references classes that only exist on macOS.
@Mixin(Window.class)
abstract class WindowMixin {
    @Redirect(
        // Window has two constructors and a bare <init> picks the delegating one, which does not make the call.
        method = "<init>(Lcom/mojang/blaze3d/platform/WindowEventHandler;Lcom/mojang/blaze3d/platform/DisplayData;Ljava/lang/String;ZLjava/lang/String;Lcom/mojang/blaze3d/platform/MonitorManager;Lcom/mojang/renderpearl/api/device/GpuBackend;I)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/MacosUtil;disableCloseWindowMenuItem()V")
    )
    private void blockwright$skipWindowMenu() {
        if (!AgentHooks.skipsWindowMenu()) MacosUtil.disableCloseWindowMenuItem();
    }
}
