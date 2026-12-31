package dev.blockwright.agent.mixin;

import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SectionOcclusionGraph.class)
public interface SectionOcclusionGraphAccessor {
    @Accessor("needsFullUpdate")
    boolean blockwrightNeedsFullUpdate();

    @Accessor("fullUpdateTask")
    Future<?> blockwrightFullUpdateTask();

    @Accessor("needsFrustumUpdate")
    AtomicBoolean blockwrightNeedsFrustumUpdate();
}
