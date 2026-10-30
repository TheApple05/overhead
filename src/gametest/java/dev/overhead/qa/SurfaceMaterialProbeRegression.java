package dev.overhead.qa;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** CPU-only checks against real P15 Packed/MaterialAtlas ABI; never starts a client or accesses a world. */
public final class SurfaceMaterialProbeRegression {
    private SurfaceMaterialProbeRegression() { }
    public static void main(String[] args) throws Exception {
        Object marker = new Object();
        require(!SurfaceMaterialProbe.preparedForRegression(), "Probe eagerly resolved reflection ABI");
        require(SurfaceMaterialProbe.transform(marker) == marker && !SurfaceMaterialProbe.preparedForRegression(), "Inactive probe did work");
        String jarValue = args.length == 1 ? args[0] : System.getProperty("overhead.qa.evidenceJar");
        if (jarValue == null || jarValue.isBlank()) throw new IllegalArgumentException("Pass the explicit frozen P15 JAR path");
        Path jar = Path.of(jarValue);
        var properties = new LinkedHashMap<String, String>();
        String[] names = {SurfaceMaterialProbe.PROPERTY,"overhead.qa.evidenceJar","overhead.qa.earlyOceanPixelControls",
                "overhead.qa.earlyOceanAllocationOnly","overhead.qa.earlyOceanTimingOnly","overhead.qa.earlyOceanDetailProbe","overhead.qa.cloudPublicationStages"};
        for (String name : names) properties.put(name,System.getProperty(name));
        try {
            for (String name : names) System.clearProperty(name);
            SurfaceMaterialProbe.validateRequestedMode();
            require(!SurfaceMaterialProbe.preparedForRegression(), "Disabled validation inspected ABI");
            System.setProperty(SurfaceMaterialProbe.PROPERTY,"true");
            fails(SurfaceMaterialProbe::validateRequestedMode,"Non-pixel activation accepted");
            System.setProperty("overhead.qa.earlyOceanPixelControls","true");
            for (String conflicting : new String[]{"overhead.qa.earlyOceanAllocationOnly","overhead.qa.earlyOceanTimingOnly",
                    "overhead.qa.earlyOceanDetailProbe","overhead.qa.cloudPublicationStages"}) {
                System.setProperty(conflicting,"true"); fails(SurfaceMaterialProbe::validateRequestedMode,"Mixed diagnostic accepted"); System.clearProperty(conflicting);
            }
            fails(() -> SurfaceMaterialProbe.prevalidateAbi(jar.resolveSibling("surface-probe-missing.jar")),"Missing JAR accepted");
            Map<String,Object> identity = SurfaceMaterialProbe.prevalidateAbi(jar);
            require(Boolean.TRUE.equals(identity.get("verifiedComplete")) && Boolean.FALSE.equals(identity.get("readsOrWritesWorldState"))
                    && SurfaceMaterialProbe.JAR_SHA.equals(identity.get("productionJarSha256"))
                    && ((Map<?,?>)identity.get("classSha256")).size()==5,"Pinned actual P15 ABI missing");
            Fixture fixture = new Fixture();
            List<float[]> grid = new ArrayList<>();
            for (int x=0;x<5;x++) for(int y=0;y<5;y++) grid.add(fixture.rect("BLOOM",x/5f,y/5f,(x+1)/5f,(y+1)/5f));
            float[] bands={0,.3f,.7f,1};
            for (int x=0;x<4;x++) for(int y=0;y<3;y++) grid.add(fixture.rect("BLOOM",x/4f,bands[y],(x+1)/4f,bands[y+1]));
            grid.add(fixture.rect("FOAM",0,0,1,1)); grid.add(fixture.rect("GLOW",0,0,1,1)); grid.add(fixture.rect("WATER",0,0,1,1));
            Object surface=fixture.packed(grid,true), solid=fixture.triangle(), translucent=fixture.triangle();
            Object original=fixture.geometry(solid,translucent,surface);
            Snapshot before=fixture.snapshot(surface);
            String sourceDigest=null, fullSourceDigest=null;
            for (SurfaceMaterialProbe.Mode mode:SurfaceMaterialProbe.Mode.values()) {
                var result=SurfaceMaterialProbe.copyForMode(original,mode); Map<String,Object> audit=result.audit();
                Object output=fixture.phase(result.geometry(),"surface"); Snapshot copied=fixture.snapshot(output);
                require(result.geometry()!=original && output!=surface && fixture.phase(result.geometry(),"solid")==solid
                        && fixture.phase(result.geometry(),"translucent")==translucent,"Non-surface phase identity changed");
                require(copied.p!=before.p && copied.c!=before.c && copied.u!=before.u && copied.l!=before.l,"Submitted surface aliases original arrays");
                require(audit.get("fifthQuads").equals(25) && audit.get("quarterQuads").equals(12)
                        && audit.get("foamQuads").equals(1) && audit.get("otherMaterialQuads").equals(2)
                        && audit.get("sourceQuads").equals(40),"Exact grid/material counts changed");
                if(sourceDigest==null) { sourceDigest=(String)audit.get("sourceSurfaceSha256"); fullSourceDigest=(String)audit.get("sourceGeometrySha256"); }
                require(sourceDigest.equals(audit.get("sourceSurfaceSha256")) && fullSourceDigest.equals(audit.get("sourceGeometrySha256")),"Source digest changed between modes");
                int[] retained=switch(mode) { case FIFTH_ONLY -> range(0,25); case QUARTER_ONLY -> range(25,37); default -> range(0,40); };
                require(copied.c.length==retained.length*6 && copied.l.length==retained.length*2,"Partial quad/light copied");
                for(int q=0;q<retained.length;q++) {
                    int from=retained[q];
                    same(before.p,from*18,copied.p,q*18,18,"Position/order changed");
                    same(before.c,from*6,copied.c,q*6,6,"Color/order changed");
                    require(before.l[from*2]==copied.l[q*2] && before.l[from*2+1]==copied.l[q*2+1],"Triangle lighting changed");
                    if(mode==SurfaceMaterialProbe.Mode.ALL_BLOOM_CENTER_UV && from<37) {
                        for(int vertex=0;vertex<6;vertex++) {
                            equal(fixture.atlas("u","BLOOM",.5f),copied.u[q*12+vertex*2],"BLOOM center U changed");
                            equal(fixture.atlas("v","BLOOM",.5f),copied.u[q*12+vertex*2+1],"BLOOM center V changed");
                        }
                    } else same(before.u,from*12,copied.u,q*12,12,"Non-target UV changed");
                }
                if(mode==SurfaceMaterialProbe.Mode.ALL) require(audit.get("sourceSurfaceSha256").equals(audit.get("submittedSurfaceSha256"))
                        && audit.get("sourceGeometrySha256").equals(audit.get("submittedGeometrySha256")),"ALL is not byte-identical");
                else require(!audit.get("sourceSurfaceSha256").equals(audit.get("submittedSurfaceSha256")),"Modified digest missed change");
                before.assertUnchanged(fixture.snapshot(surface));
                // A queued returned buffer can be changed by this synthetic test without touching the original.
                if(copied.p.length>0) copied.p[0]+=99;
                before.assertUnchanged(fixture.snapshot(surface));
            }
            Object nullLight=fixture.packed(List.of(grid.getFirst()),false);
            var nullResult=SurfaceMaterialProbe.copyForMode(fixture.geometry(solid,translucent,nullLight),SurfaceMaterialProbe.Mode.ALL);
            require(fixture.snapshot(fixture.phase(nullResult.geometry(),"surface")).l==null,"Legacy null light was materialized");
            Object empty=fixture.packed(List.of(),false);
            var emptyResult=SurfaceMaterialProbe.copyForMode(fixture.geometry(solid,translucent,empty),SurfaceMaterialProbe.Mode.FIFTH_ONLY);
            require(emptyResult.audit().get("submittedQuads").equals(0),"Empty valid geometry rejected");
            for(String material:new String[]{"FOAM","GLOW","WATER"}) {
                Object other=fixture.packed(List.of(fixture.rect(material,0,0,.2f,.2f)),false);
                var result=SurfaceMaterialProbe.copyForMode(fixture.geometry(solid,translucent,other),SurfaceMaterialProbe.Mode.FIFTH_ONLY);
                require(result.audit().get("fifthQuads").equals(0) && result.audit().get("submittedQuads").equals(0),"Other atlas tile mislabeled by width");
            }
            for(float[] badRect:new float[][]{fixture.rect("BLOOM",0,0,1,1),fixture.rect("BLOOM",0,0,.2f,.3f),fixture.rect("BLOOM",.1f,0,.3f,.2f)})
                reject(fixture,solid,translucent,fixture.packed(List.of(badRect),false),"Unknown BLOOM layout accepted");
            for(int failure=0;failure<12;failure++) {
                Object malformed=fixture.packed(List.of(grid.getFirst()),true); Snapshot data=fixture.snapshot(malformed);
                switch(failure) {
                    case 0 -> data.p[9]+=1; // Vertex3 must repeat vertex0.
                    case 1 -> data.p[12]+=1; // Vertex4 must repeat vertex2.
                    case 2 -> data.c[3]^=1;
                    case 3 -> data.u[7]=Math.nextUp(data.u[7]);
                    case 4 -> data.p[0]=Float.NaN;
                    case 5 -> data.u[0]=Float.POSITIVE_INFINITY;
                    case 6 -> fixture.field("positions").set(malformed,new float[17]);
                    case 7 -> fixture.field("uv").set(malformed,new float[11]);
                    case 8 -> fixture.field("shaderLight").set(malformed,new byte[1]);
                    case 9 -> fixture.field("colors").set(malformed,null);
                    case 10 -> { // Well-ordered but crosses BLOOM -> next material tile.
                        float[] cross=fixture.rect("BLOOM",0,0,.2f,.2f); float edge=fixture.atlas("u","BLOOM",1)+.002f;
                        cross[2]=cross[4]=cross[8]=edge;fixture.field("uv").set(malformed,cross);
                    }
                    case 11 -> { float swap=data.u[2];data.u[2]=data.u[4];data.u[4]=swap;data.u[3]=data.u[5]; }
                    default -> throw new AssertionError();
                }
                reject(fixture,solid,translucent,malformed,"Malformed surface case accepted: "+failure);
            }
            reject(fixture,solid,translucent,fixture.triangle(),"Partial three-vertex surface accepted");
            fails(() -> SurfaceMaterialProbe.copyForMode(marker,SurfaceMaterialProbe.Mode.ALL),"Wrong geometry class accepted");
            fails(() -> SurfaceMaterialProbe.copyForMode(original,null),"Null mode accepted");
            System.setProperty("overhead.qa.evidenceJar",jar.toString());SurfaceMaterialProbe.prepare();
            try {
                SurfaceMaterialProbe.select(SurfaceMaterialProbe.Mode.ALL);
                require(!SurfaceMaterialProbe.flushed(SurfaceMaterialProbe.Mode.ALL),"Unobserved mode marked flushed");
                for(int i=0;i<3;i++) SurfaceMaterialProbe.transform(original);
                require(SurfaceMaterialProbe.flushed(SurfaceMaterialProbe.Mode.ALL)
                        && !SurfaceMaterialProbe.flushed(SurfaceMaterialProbe.Mode.FIFTH_ONLY)
                        && SurfaceMaterialProbe.counts().get("observedExtractions").equals(3L),"Observed extraction readiness changed");
                SurfaceMaterialProbe.select(SurfaceMaterialProbe.Mode.FIFTH_ONLY);
                require(!SurfaceMaterialProbe.flushed(SurfaceMaterialProbe.Mode.FIFTH_ONLY),"Readiness leaked between modes");
                // Force a diagnostic failure and prove finally cleanup independently of fixture integration.
                fails(() -> SurfaceMaterialProbe.transform(marker),"Active probe accepted wrong ABI object");
            } finally { SurfaceMaterialProbe.clear(); }
            require(!SurfaceMaterialProbe.isActive() && SurfaceMaterialProbe.transform(marker)==marker,"Probe cleanup failed");
            System.out.println("Surface material probe regression passed: pinned P15 archive/five classes, real atlas25/12grids, lazy inactive path, whole-quad stable copies, unchanged source/other phases, lighting/nulls, UV-only center sampling, digests, malformed inputs and mode readiness/cleanup; no world/client/GPU.");
        } finally {
            SurfaceMaterialProbe.clear();
            for(var property:properties.entrySet()) if(property.getValue()==null) System.clearProperty(property.getKey()); else System.setProperty(property.getKey(),property.getValue());
        }
    }

    private static void reject(Fixture f,Object solid,Object translucent,Object surface,String message) throws Exception {
        Object geometry=f.geometry(solid,translucent,surface);fails(() -> SurfaceMaterialProbe.copyForMode(geometry,SurfaceMaterialProbe.Mode.ALL),message);
    }
    private interface Action { void run() throws Exception; }
    private static void fails(Action action,String message) throws Exception {
        try { action.run(); } catch(IllegalStateException expected) { return; }
        throw new AssertionError(message);
    }
    private static int[] range(int from,int to) { int[] out=new int[to-from];for(int i=0;i<out.length;i++)out[i]=from+i;return out; }
    private static void equal(float a,float b,String message) { require(Float.floatToRawIntBits(a)==Float.floatToRawIntBits(b),message); }
    private static void same(float[] a,int ai,float[] b,int bi,int n,String message) { for(int i=0;i<n;i++)equal(a[ai+i],b[bi+i],message); }
    private static void same(int[] a,int ai,int[] b,int bi,int n,String message) { for(int i=0;i<n;i++)require(a[ai+i]==b[bi+i],message); }
    private static void require(boolean value,String message) { if(!value)throw new AssertionError(message); }

    private static final class Snapshot {
        final float[] p,u,copyP,copyU; final int[] c,copyC; final byte[] l,copyL;
        Snapshot(float[] p,int[] c,float[] u,byte[] l) { this.p=p;this.c=c;this.u=u;this.l=l;copyP=p.clone();copyC=c.clone();copyU=u.clone();copyL=l==null?null:l.clone(); }
        void assertUnchanged(Snapshot now) {
            require(now.p==p && now.c==c && now.u==u && now.l==l && Arrays.equals(copyP,now.p) && Arrays.equals(copyC,now.c)
                    && Arrays.equals(copyU,now.u) && Arrays.equals(copyL,now.l),"Original packed arrays were changed/replaced");
        }
    }
    private static final class Fixture {
        final Class<?> geometry,packed,material; final Constructor<?> gc,pc;final Method u,v;
        Fixture() throws Exception {
            geometry=Class.forName("dev.overhead.render.SceneGeometry");packed=Class.forName("dev.overhead.render.SceneGeometry$Packed");
            gc=geometry.getDeclaredConstructor(packed,packed,packed);pc=packed.getDeclaredConstructor(float[].class,int[].class,float[].class,byte[].class);
            gc.setAccessible(true);pc.setAccessible(true);material=Class.forName("dev.overhead.render.AmbientQuad$Material");
            Class<?> atlas=Class.forName("dev.overhead.render.MaterialAtlas");u=atlas.getDeclaredMethod("u",material,int.class,float.class);v=atlas.getDeclaredMethod("v",material,int.class,float.class);u.setAccessible(true);v.setAccessible(true);
        }
        @SuppressWarnings({"unchecked","rawtypes"}) float atlas(String axis,String name,float local) throws Exception {
            Object value=Enum.valueOf((Class<? extends Enum>)material,name);return(float)(axis.equals("u")?u:v).invoke(null,value,0,local);
        }
        float[] rect(String name,float u0,float v0,float u1,float v1) throws Exception {
            float a=atlas("u",name,u0),b=atlas("u",name,u1),c=atlas("v",name,v0),d=atlas("v",name,v1);
            return new float[]{a,c,b,c,b,d,a,c,b,d,a,d};
        }
        Field field(String name) throws Exception { Field result=packed.getDeclaredField(name);result.setAccessible(true);return result; }
        Object geometry(Object a,Object b,Object c) throws Exception { return gc.newInstance(a,b,c); }
        Object phase(Object value,String name) throws Exception { Method m=geometry.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(value); }
        Snapshot snapshot(Object value) throws Exception { return new Snapshot((float[])field("positions").get(value),(int[])field("colors").get(value),(float[])field("uv").get(value),(byte[])field("shaderLight").get(value)); }
        Object triangle() throws Exception { return pc.newInstance(new float[]{0,0,0,1,0,0,1,0,1},new int[]{1,2,3},new float[]{0,0,.01f,0,.01f,.01f},new byte[]{(byte)0xf0}); }
        Object packed(List<float[]> rectangles,boolean lighting) throws Exception {
            int n=rectangles.size();float[] p=new float[n*18],uv=new float[n*12];int[] c=new int[n*6];byte[] l=lighting?new byte[n*2]:null;
            int[] corners={0,1,2,0,2,3};
            for(int q=0;q<n;q++) {
                float x=q*2;float[][] positions={{x,0,0},{x+1,0,0},{x+1,0,1},{x,0,1}};
                for(int i=0;i<6;i++) {System.arraycopy(positions[corners[i]],0,p,q*18+i*3,3);c[q*6+i]=0x80402010+q*8+corners[i];}
                System.arraycopy(rectangles.get(q),0,uv,q*12,12);
                if(l!=null) {l[q*2]=(byte)(q*2);l[q*2+1]=(byte)(q*2+1);}
            }
            return pc.newInstance(p,c,uv,l);
        }
    }
}
