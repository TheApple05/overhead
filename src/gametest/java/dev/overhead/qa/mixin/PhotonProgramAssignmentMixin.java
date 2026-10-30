package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.overhead.qa.PhotonPresentationEvidence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.lang.reflect.Method;

@Mixin(targets = "dev.overhead.render.IrisCompat", remap = false)
public abstract class PhotonProgramAssignmentMixin {
    @WrapOperation(method = {"assignPending", "assignEmissionPipeline"}, at = @At(value = "INVOKE",
            target = "Ljava/lang/reflect/Method;invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;"), require = 2, remap = false)
    private Object overheadqa$completedAssignment(Method method, Object receiver, Object[] arguments, Operation<Object> original) throws Throwable {
        if (!method.getName().equals("assignPipeline") || arguments.length != 2)
            throw new IllegalStateException("Unexpected owned Iris assignment invocation ABI");
        Object result;
        try { result = original.call(method, receiver, arguments); }
        catch (Throwable error) {
            try { PhotonPresentationEvidence.assignmentFailed(arguments[0], arguments[1], error); }
            catch (Throwable observationError) { PhotonPresentationEvidence.assignmentFailureObserverRejected(); }
            throw error;
        }
        PhotonPresentationEvidence.assignmentReturned(arguments[0], arguments[1]);
        return result;
    }
}
