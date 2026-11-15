package dev.overhead.qa;

import dev.overhead.scene.Vec3d;

/** Predetermined station geometry only, no game/client creation. */
public final class BodyLightFramingRegression {
    public static void main(String[] args){
        var center=new Vec3d(196.5,78,-2.5);var eye=new Vec3d(196.5,78.02,-5.5);var foot=new Vec3d(196.5,76.4,-5.5);
        for(int distance:new int[]{8,12}){
            var p=BodyLightDiagnosticFixture.framingPosition(center,eye,foot,distance);
            require(p.x()==196.5&&p.z()==center.z()-distance&&p.y()==foot.y(),"Station changed original direction/height");
            var diagonal=BodyLightDiagnosticFixture.framingPosition(center,center.add(-3,0,-4),foot,distance);
            require(Math.abs(Math.hypot(diagonal.x()-center.x(),diagonal.z()-center.z())-distance)<=1e-12,"Diagonal station changed declared distance");
        }
        expect(()->BodyLightDiagnosticFixture.framingPosition(center,eye,foot,10));
        expect(()->BodyLightDiagnosticFixture.framingPosition(center,center,foot,8));
        expect(()->BodyLightDiagnosticFixture.framingPosition(center,new Vec3d(Double.NaN,0,0),foot,8));
        require(BodyLightDiagnosticEvidence.name(8,0).equals("body-light-8m-reference")&&BodyLightDiagnosticEvidence.BLOCK_FLOORS.equals(java.util.List.of(0,128,240)),"Predeclared image/input sequence changed");
        require(BodyLightDiagnosticEvidence.blockFloors().equals(BodyLightDiagnosticEvidence.BLOCK_FLOORS),"Default v1 selection changed");
        try{System.setProperty(BodyLightDiagnosticEvidence.MIDPOINT_PROPERTY,"true");
            require(BodyLightDiagnosticEvidence.blockFloors().equals(java.util.List.of(0,192,240))
                    &&BodyLightDiagnosticEvidence.name(8,192).equals("body-light-8m-floor12"),"Explicit midpoint plan/name differs");}
        finally{System.clearProperty(BodyLightDiagnosticEvidence.MIDPOINT_PROPERTY);}
        System.out.println("BodyLightFramingRegression passed; two fixed distances with original direction/foot height");
    }
    private static void expect(Runnable action){try{action.run();throw new AssertionError("Expected unknown station rejection");}catch(IllegalStateException expected){ }}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
