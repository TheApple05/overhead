package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.overhead.qa.OceanStageProbe;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;

/** Optional outer envelope includes production publication and existing QA injectors. */
@Mixin(targets="dev.overhead.OverheadClient",remap=false)
public abstract class OceanStageClientMixin {
    @WrapMethod(method="tick(Lnet/minecraft/client/Minecraft;)V",require=1,remap=false)
    private void overheadqa$clientEnvelope(Minecraft client,Operation<Void> original) {
        boolean measured=OceanStageProbe.recording();
        if(measured)OceanStageProbe.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE);
        try { original.call(client); }
        finally { if(measured)OceanStageProbe.exit(OceanStageProbe.Stage.CLIENT_ENVELOPE); }
    }
}
