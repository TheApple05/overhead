package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.qa.PhotonBodyMinimumEvidence;
import dev.overhead.qa.PhotonPresentationEvidence;
import dev.overhead.qa.ShaderCompatibilityEvidence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** One owned setUv2 callsite, original fluent delegate and actual int return; default never applied. */
@Mixin(targets="dev.overhead.render.SceneGeometry$Packed",remap=false)
public abstract class PhotonBodyMinimumPackedMixin {
    @WrapMethod(method="emitIrisEntitySelectedBodyLit(Lcom/mojang/blaze3d/vertex/VertexConsumer;II)I")
    private int overheadqa$bodyEmitter(VertexConsumer consumer,int mask,int floor,Operation<Integer> original){
        if(!PhotonBodyMinimumEvidence.active())return original.call(consumer,mask,floor);
        boolean begun=false;
        try{
            PhotonBodyMinimumEvidence.emitterBegin(this,mask,floor);begun=true;
            PhotonPresentationEvidence.emissionBegin(2,true,this,mask);ShaderCompatibilityEvidence.emissionBegin(2,this);
            int actual=original.call(consumer,mask,floor);
            PhotonPresentationEvidence.emissionReturned(2,true,actual);ShaderCompatibilityEvidence.emissionReturned(2,this,actual);
            PhotonBodyMinimumEvidence.emitterReturned(actual);PhotonPresentationEvidence.naturalEmissionReturned(this,mask,actual);return actual;
        }finally{if(begun)PhotonBodyMinimumEvidence.emitterClosed();}
    }
    @WrapOperation(method="emitIrisEntitySelectedBodyLit(Lcom/mojang/blaze3d/vertex/VertexConsumer;II)I",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/vertex/VertexConsumer;setUv2(II)Lcom/mojang/blaze3d/vertex/VertexConsumer;"),require=1,remap=false)
    private VertexConsumer overheadqa$actualUv2(VertexConsumer consumer,int block,int sky,Operation<VertexConsumer> original){
        VertexConsumer returned=original.call(consumer,block,sky);PhotonBodyMinimumEvidence.uv2Returned(block,sky);return returned;
    }
}
