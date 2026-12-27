package dev.blockwright.agent.mixin;

import dev.blockwright.agent.AgentHooks;
import dev.blockwright.agent.capture.CameraPose;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow @Final private Quaternionf rotation;
    @Shadow @Final private Vector3f forwards;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    @Shadow private boolean detached;
    @Shadow private Entity entity;

    @Shadow protected abstract void setPosition(double x, double y, double z);

    @Shadow protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "alignWithEntity(F)V", at = @At("TAIL"))
    private void blockwright$placeCamera(float partialTick, CallbackInfo info) {
        CameraPose pose = AgentHooks.cameraPose();
        if (pose != null) {
            setRotation(pose.getYaw(), pose.getPitch());
            AgentHooks.rollCamera(pose, rotation, forwards, up, left);
            setPosition(pose.getX(), pose.getY(), pose.getZ());
            detached = AgentHooks.showsBody(pose, entity.getBoundingBox());
        }
    }

    @Inject(method = "calculateFov(F)F", at = @At("RETURN"), cancellable = true)
    private void blockwright$fieldOfView(float partialTick, CallbackInfoReturnable<Float> info) {
        info.setReturnValue(AgentHooks.fieldOfView(info.getReturnValueF()));
    }
}
