package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.overhead.qa.OceanStageProbe;
import dev.overhead.render.PlanktonColumn;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.ArrayList;
import java.util.List;

/** Exact frozen P22 target only. No observer clocks inside face or column loops. */
@Mixin(targets="dev.overhead.environment.BioluminescentSwarm",remap=false)
public abstract class OceanStageSwarmMixin {
    @WrapMethod(method="tick(Lnet/minecraft/client/Minecraft;Ldev/overhead/scene/Observation;Ldev/overhead/scene/SceneSettings;ZLdev/overhead/scene/Vec3d;)V",require=1,remap=false)
    private void overheadqa$ocean(Minecraft client,Observation observation,SceneSettings settings,boolean enabled,Vec3d wind,Operation<Void> original) {
        boolean measured=OceanStageProbe.recording();if(measured)OceanStageProbe.enter(OceanStageProbe.Stage.OCEAN_CORE);
        try { original.call(client,observation,settings,enabled,wind); }
        finally { if(measured)OceanStageProbe.exit(OceanStageProbe.Stage.OCEAN_CORE); }
    }
    @WrapMethod(method="updateHabitats()V",require=1,remap=false)
    private void overheadqa$selection(Operation<Void> original) {
        boolean measured=OceanStageProbe.recording();if(measured)OceanStageProbe.enter(OceanStageProbe.Stage.HABITAT_SELECTION);
        try { original.call(); } finally { if(measured)OceanStageProbe.exit(OceanStageProbe.Stage.HABITAT_SELECTION); }
    }
    @WrapMethod(method="extractAndMove(Z)V",require=1,remap=false)
    private void overheadqa$move(boolean advance,Operation<Void> original) {
        boolean measured=OceanStageProbe.recording();if(measured)OceanStageProbe.enter(OceanStageProbe.Stage.MOVE_AND_EXTRACT);
        try { original.call(advance); } finally { if(measured)OceanStageProbe.exit(OceanStageProbe.Stage.MOVE_AND_EXTRACT); }
    }
    @WrapMethod(method="extractHabitats(Ljava/util/ArrayList;Ljava/util/ArrayList;Ljava/util/List;)V",require=1,remap=false)
    private void overheadqa$habitats(ArrayList<?> faces,ArrayList<?> effects,List<?> columns,Operation<Void> original) {
        boolean measured=OceanStageProbe.recording();if(measured)OceanStageProbe.enter(OceanStageProbe.Stage.HABITAT_EFFECTS);
        try { original.call(faces,effects,columns); }
        finally { if(measured)OceanStageProbe.exit(OceanStageProbe.Stage.HABITAT_EFFECTS); }
    }
    @Inject(method="extractHabitats(Ljava/util/ArrayList;Ljava/util/ArrayList;Ljava/util/List;)V",
        at=@At(value="INVOKE",target="Ljava/util/List;iterator()Ljava/util/Iterator;",ordinal=1),remap=false,require=1,allow=1)
    private void overheadqa$planktonPassStart(CallbackInfo ci) { OceanStageProbe.enter(OceanStageProbe.Stage.PLANKTON_GLINT_PASS); }
    @Inject(method="extractHabitats(Ljava/util/ArrayList;Ljava/util/ArrayList;Ljava/util/List;)V",
        at=@At(value="INVOKE",target="Ljava/util/List;iterator()Ljava/util/Iterator;",ordinal=2),remap=false,require=1,allow=1)
    private void overheadqa$planktonPassEnd(CallbackInfo ci) { OceanStageProbe.exit(OceanStageProbe.Stage.PLANKTON_GLINT_PASS); }
    @Inject(method="planktonColumnInto(Ldev/overhead/render/PlanktonColumn$Scratch;Ldev/overhead/scene/Vec3d;Ldev/overhead/scene/Vec3d;JDDID)V",
        at=@At("HEAD"),remap=false,require=1,allow=1)
    private static void overheadqa$columnCount(PlanktonColumn.Scratch ignored,Vec3d center,Vec3d camera,long hash,
                                               double phase,double time,int hue,double fade,CallbackInfo ci) {
        OceanStageProbe.column(hash,time);
    }
}
