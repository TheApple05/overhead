package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Pure selected-emitter and fluent UV2-only proof, without shader startup or graphics. */
public final class BodyLightDiagnosticRegression {
    public static void main(String[] args)throws Exception {
        if(args.length==1&&args[0].equals("--midpoint"))System.setProperty(dev.overhead.qa.BodyLightDiagnosticEvidence.MIDPOINT_PROPERTY,"true");
        else require(args.length==0,"Unknown BODY regression variant");
        var source=source();var originalBody=new Chain();var originalCore=new Chain();
        int body=source.emitIrisEntitySelected(originalBody,BodyLightDiagnosticRenderer.mask(ShaderMaterialRoles.Role.LIT_BODY));
        int core=source.emitIrisEntitySelected(originalCore,BodyLightDiagnosticRenderer.mask(ShaderMaterialRoles.Role.ORGANISM_CORE));
        require(body==6&&core==6,"Original selected source fixture did not return actual whole triangles");
        Map<String,Object> first=null;
        for(int light:dev.overhead.qa.BodyLightDiagnosticEvidence.blockFloors()){
            var target=new Chain();var sink=new BodyLightDiagnosticRenderer.LightSink(target,light,true);
            int actual=source.emitIrisEntitySelected(sink,BodyLightDiagnosticRenderer.mask(ShaderMaterialRoles.Role.LIT_BODY));
            require(actual==body&&actual==sink.vertices&&target.vertices.size()==body,"Selected original body count changed");
            for(int v=0;v<body;v++)for(int attribute=0;attribute<13;attribute++)
                require(target.vertices.get(v).get(attribute).equals(attribute==8?Math.max(light,originalBody.vertices.get(v).get(attribute)):originalBody.vertices.get(v).get(attribute)),"Non-BODY-UV2 attribute changed");
            var audit=sink.audit();require(audit.get("sourceLightDistribution").equals(Map.of("0,240",3,"240,240",3))
                    &&audit.get("forwardedLightDistribution").equals(light==240?Map.of("240,240",body):Map.of(light+",240",3,"240,240",3)),"Actual source/forwarded UV2 distribution lost");
            if(light==0)require(target.vertices.equals(originalBody.vertices),"REFERENCE differs from original selected emission");
            require(audit.get("blockLightDeltaDistribution").equals(light==0?Map.of("0",body):Map.of("0",3,Integer.toString(light),3)),"Original brighter inputs were lowered or diagnostic deltas lost");
            if(first!=null){var a=(Map<?,?>)first.get("attributeSha256");var b=(Map<?,?>)audit.get("attributeSha256");
                for(Object key:a.keySet())if(!key.equals("lightSha256"))require(a.get(key).equals(b.get(key)),"Position/color/UV/overlay/normal hash changed");
                require(!a.get("lightSha256").equals(b.get("lightSha256")),"Distinct diagnostic UV2 inputs produced same raw stream");}
            first=audit;
            var coreTarget=new Chain();var unchanged=new BodyLightDiagnosticRenderer.LightSink(coreTarget,null,true);
            int coreActual=source.emitIrisEntitySelected(unchanged,BodyLightDiagnosticRenderer.mask(ShaderMaterialRoles.Role.ORGANISM_CORE));
            require(coreActual==core&&coreTarget.vertices.equals(originalCore.vertices),"CORE attributes were changed by body input");
            var coreAudit=unchanged.audit();require(coreAudit.get("sourceLightDistribution").equals(coreAudit.get("forwardedLightDistribution")),"CORE light distribution changed");
        }
        var wrongSky=new BodyLightDiagnosticRenderer.LightSink(new Chain(),dev.overhead.qa.BodyLightDiagnosticEvidence.blockFloors().get(1),false);wrongSky.addVertex(0,0,0);expect(()->wrongSky.setUv2(0,224));
        expect(()->new BodyLightDiagnosticRenderer.LightSink(new Chain(),127,false));
        var frame=new BodyLightDiagnosticRenderer.Draw(1,1,128,true);frame.complete(0,"ENTITIES_TRANSLUCENT",body);require(!frame.complete(),"Missing core return completed frame");
        expect(()->frame.complete(0,"ENTITIES_TRANSLUCENT",body));expect(()->frame.complete(1,"ENTITIES_TRANSLUCENT",core));
        expect(()->frame.complete(1,"EMISSIVE_ENTITIES",0));frame.complete(1,"EMISSIVE_ENTITIES",core);require(frame.complete(),"Actual two positive returns did not complete frame");
        var foreign=new BodyLightDiagnosticRenderer.Draw(2,2,0,false);var rejected=new java.util.concurrent.atomic.AtomicBoolean();
        Thread thread=new Thread(()->{try{foreign.complete(0,"ENTITIES_TRANSLUCENT",body);}catch(IllegalStateException expected){rejected.set(true);}});thread.start();thread.join();
        require(rejected.get()&&!foreign.complete(),"Wrong-thread program return acquired evidence");
        System.out.println("BodyLightDiagnosticRegression passed; actual selected counts, exact fluent attributes and BODY-only UV2 changes; midpoint="
                +dev.overhead.qa.BodyLightDiagnosticEvidence.midpointRequested());
        System.clearProperty(dev.overhead.qa.BodyLightDiagnosticEvidence.MIDPOINT_PROPERTY);
    }
    private static SceneGeometry.Packed source(){
        float[] points=new float[45],uv=new float[30];int[] colors=new int[15];byte[] lights={(byte)0xf0,(byte)0xff,(byte)0xf0,(byte)0xff,(byte)0xff},roles={1,1,2,2,3};
        for(int i=0;i<15;i++){points[i*3]=i;points[i*3+1]=i%3;points[i*3+2]=(i%3)*(i%3);uv[i*2]=i/16f;uv[i*2+1]=i/32f;colors[i]=0xc0010000+i;}
        return new SceneGeometry.Packed(points,colors,uv,lights,roles);
    }
    private static final class Chain implements VertexConsumer {
        final List<List<Integer>> vertices;final boolean root;List<Integer> current;
        Chain(){this(new ArrayList<>(),true,null);}Chain(List<List<Integer>> vertices,boolean root,List<Integer> current){this.vertices=vertices;this.root=root;this.current=current;}
        VertexConsumer next(){return new Chain(vertices,false,current);}void attribute(){require(!root&&current!=null,"Fluent returned attribute sink was ignored");}
        @Override public VertexConsumer addVertex(float x,float y,float z){require(root,"Each vertex must start at original target");current=new ArrayList<>(List.of(Float.floatToRawIntBits(x),Float.floatToRawIntBits(y),Float.floatToRawIntBits(z),0,0,0,0,0,0,0,0,0,0));vertices.add(current);return next();}
        @Override public VertexConsumer setColor(int value){attribute();current.set(3,value);return next();}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){return setColor(a<<24|r<<16|g<<8|b);}
        @Override public VertexConsumer setUv(float u,float v){attribute();current.set(4,Float.floatToRawIntBits(u));current.set(5,Float.floatToRawIntBits(v));return next();}
        @Override public VertexConsumer setUv1(int u,int v){attribute();current.set(6,u);current.set(7,v);return next();}
        @Override public VertexConsumer setUv2(int u,int v){attribute();current.set(8,u);current.set(9,v);return next();}
        @Override public VertexConsumer setUv3(float u,float v){attribute();return next();}
        @Override public VertexConsumer setNormal(float x,float y,float z){attribute();current.set(10,Float.floatToRawIntBits(x));current.set(11,Float.floatToRawIntBits(y));current.set(12,Float.floatToRawIntBits(z));return next();}
        @Override public VertexConsumer setLineWidth(float width){attribute();return next();}
    }
    private static void expect(Runnable action){try{action.run();throw new AssertionError("Expected strict selected-input rejection");}catch(IllegalStateException expected){ }}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
