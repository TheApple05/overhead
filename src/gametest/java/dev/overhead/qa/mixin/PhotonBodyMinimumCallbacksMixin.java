package dev.overhead.qa.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.qa.PhotonBodyMinimumEvidence;
import dev.overhead.qa.PhotonPresentationEvidence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Added only by the separately pinned P26 resource overlay. */
@Mixin(targets="dev.overhead.render.OverheadRenderer",remap=false)
public abstract class PhotonBodyMinimumCallbacksMixin {
    @Inject(method="lambda$selectedBodyDraw$0(Ldev/overhead/render/OverheadRenderer$FrameState;Ldev/overhead/render/SceneGeometry$Packed;IILcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;)V",at=@At("HEAD"),require=1,remap=false)
    private static void overheadqa$bodyBegin(@Coerce Object state,@Coerce Object packed,int mask,int floor,PoseStack.Pose pose,VertexConsumer consumer,CallbackInfo ci){
        PhotonPresentationEvidence.callbackBegin(true);PhotonBodyMinimumEvidence.callbackBegin(packed,mask,floor);
    }
    @Inject(method="lambda$selectedBodyDraw$0(Ldev/overhead/render/OverheadRenderer$FrameState;Ldev/overhead/render/SceneGeometry$Packed;IILcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;)V",at=@At("RETURN"),require=1,remap=false)
    private static void overheadqa$bodyReturned(CallbackInfo ci){PhotonBodyMinimumEvidence.callbackReturned();PhotonPresentationEvidence.callbackReturned(true);}
}
