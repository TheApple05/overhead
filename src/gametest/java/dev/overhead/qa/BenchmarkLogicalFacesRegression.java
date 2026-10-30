package dev.overhead.qa;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** CPU-only logical prefix and selected archive ABI checks. Never creates a world or graphics context. */
public final class BenchmarkLogicalFacesRegression {
    private BenchmarkLogicalFacesRegression() { }
    private static AmbientQuad face(int index) {
        return new AmbientQuad(new Vec3d(index,0,0),new Vec3d(index+1,0,0),new Vec3d(index+1,1,0),new Vec3d(index,1,0),
                0x8055bbcc,true,false,index==0?AmbientQuad.Material.AAA_HALO:AmbientQuad.Material.PLANKTON);
    }
    private static BenchmarkLogicalFaces.Session open(BenchmarkLogicalFaces.Access access) {
        var session=new BenchmarkLogicalFaces.Session(access);session.beforeReset();session.afterWarmup();return session;
    }
    private static void require(boolean value,String message) { if(!value)throw new AssertionError(message); }
    private static void rejects(Runnable operation) {
        try{operation.run();throw new AssertionError("Invalid logical observation was accepted");}catch(IllegalStateException expected){ }
    }
    private record Column(List<AmbientQuad> faces) { Column { faces=List.copyOf(faces); } }
    private record Descriptor(AmbientQuad quad,Column column,int sprite) { }
    /** Any accidental legacy get fails instead of hiding the allocation mistake in a test cache. */
    private static final class Faces extends AbstractList<AmbientQuad> {
        final List<Descriptor> descriptors;
        Faces(List<Descriptor> descriptors){this.descriptors=List.copyOf(descriptors);}
        @Override public int size(){return descriptors.size();}
        @Override public AmbientQuad get(int index){throw new AssertionError("Logical observer requested compatibility geometry");}
    }
    private static final class Cursor { final Faces faces;Descriptor selected;Cursor(Faces faces){this.faces=faces;} }
    private static final class FakeAccess implements BenchmarkLogicalFaces.Access {
        long[] counts={0,0,0,0};
        @Override public boolean supports(List<AmbientQuad> faces){return faces instanceof Faces;}
        @Override public Object cursor(List<AmbientQuad> faces){return new Cursor((Faces)faces);}
        @Override public void select(Object cursor,int index){var value=(Cursor)cursor;value.selected=value.faces.descriptors.get(index);}
        @Override public AmbientQuad quad(Object cursor){return ((Cursor)cursor).selected.quad;}
        @Override public Object column(Object cursor){return ((Cursor)cursor).selected.column;}
        @Override public int sprite(Object cursor){return ((Cursor)cursor).selected.sprite;}
        @Override public double coordinate(Object column,int face,int corner,int axis){
            AmbientQuad q=((Column)column).faces.get(face);Vec3d point=switch(corner){case 0->q.a();case 1->q.b();case 2->q.c();case 3->q.d();default->throw new IndexOutOfBoundsException();};
            return switch(axis){case 0->point.x();case 1->point.y();case 2->point.z();default->throw new IndexOutOfBoundsException();};
        }
        @Override public int color(Object column,int face){return ((Column)column).faces.get(face).argb();}
        @Override public AmbientQuad.Material material(int face){return face==0?AmbientQuad.Material.AAA_HALO:AmbientQuad.Material.PLANKTON;}
        @Override public long[] counters(){return counts;}
        @Override public Map<String,Object> abi(){return Map.of("available",true,"testScalarSeam",true);}
    }
    private static Faces compact(Column column){var result=new ArrayList<Descriptor>();for(int i=0;i<5;i++)result.add(new Descriptor(null,column,i));return new Faces(result);}
    private static List<AmbientQuad> five(){var result=new ArrayList<AmbientQuad>();for(int i=0;i<5;i++)result.add(face(i));return List.copyOf(result);}

    public static void main(String[] args) throws Exception {
        int checks=0;
        // Ordinary list equality retains every record attribute, null and empty-prefix behavior.
        var raw=open(null);AmbientQuad q=face(0);
        require(raw.prefixEquals(List.of(q,face(1)),List.of(q)),"Raw prefix failed");checks++;
        require(raw.prefixEquals(List.of(q),List.of()),"Empty prefix failed");checks++;
        require(raw.prefixEquals(Arrays.asList((AmbientQuad)null),Arrays.asList((AmbientQuad)null)),"Null equality changed");checks++;
        require(!raw.prefixEquals(List.of(q),List.of(q,face(1))) && !raw.prefixEquals(List.of(q),List.of(face(1))),"Truncation/reordering passed");checks++;
        var previous=new AmbientQuad.Previous(q.a(),q.b(),q.c(),q.d());
        List<AmbientQuad> changed=List.of(
                new AmbientQuad(q.a(),q.b(),q.c(),q.d(),q.argb(),false,false,q.material()),
                new AmbientQuad(q.a(),q.b(),q.c(),q.d(),q.argb(),true,true,q.material()),q.withMaterial(AmbientQuad.Material.PLAIN),
                new AmbientQuad(q.a(),q.b(),q.c(),q.d(),q.argb()^0x00010000,true,false,q.material()),
                new AmbientQuad(q.a(),q.b(),q.c(),q.d(),q.argb(),true,false,q.material(),previous),
                q.withVertexColors(q.argb(),q.argb(),q.argb(),q.argb()),q.withUvRect(new AmbientQuad.UvRect(0,0,1,1)));
        for(AmbientQuad value:changed)require(!raw.prefixEquals(List.of(value),List.of(q)),"Raw metadata mismatch passed");checks++;
        AmbientQuad animated=q.withMaterial(AmbientQuad.Material.WATER_RIPPLE);
        require(!raw.prefixEquals(List.of(animated),List.of(animated.withFrame(1))),"Raw animation frame mismatch passed");checks++;
        raw.finish();Map<?,?> absent=(Map<?,?>)((Map<?,?>)raw.report().get("compatibilityCounters")).get("routeDelta");
        require(absent.equals(Map.of("available",false)),"Absent counters were represented as measured zeros");checks++;

        var access=new FakeAccess();var column=new Column(five());Faces packed=compact(column);var shared=open(access);
        require(shared.prefixEquals(packed,packed),"Shared immutable descriptors failed");shared.finish();
        require(((Number)shared.report().get("sharedImmutableColumnComparisons")).longValue()==5,"Shared descriptor count changed");checks++;
        var scalar=open(access);require(scalar.prefixEquals(packed,five()) && scalar.prefixEquals(five(),packed)
                && scalar.prefixEquals(packed,compact(new Column(five()))),"Equivalent compact/raw scalar faces failed");checks++;
        for(AmbientQuad value:changed){List<AmbientQuad> values=new ArrayList<>(five());values.set(0,value);require(!scalar.prefixEquals(packed,values),"Compact implicit metadata mismatch passed");}checks++;
        var changedCorners=new ArrayList<>(five());changedCorners.set(0,new AmbientQuad(new Vec3d(-0.,0,0),q.b(),q.c(),q.d(),q.argb(),true,false,q.material()));
        require(!scalar.prefixEquals(packed,changedCorners),"Signed zero changed record equality");checks++;
        var reordered=new ArrayList<Descriptor>(packed.descriptors);reordered.set(0,new Descriptor(null,column,1));
        require(!scalar.prefixEquals(packed,new Faces(reordered)),"Wrong sprite index passed");checks++;
        var mixed=new Faces(List.of(new Descriptor(q,null,-1),new Descriptor(null,column,1)));
        require(scalar.prefixEquals(mixed,List.of(q,face(1))),"Mixed raw/compact prefix failed");scalar.finish();checks++;
        var retained=open(access);Column next=new Column(five());require(retained.prefixEquals(compact(next),packed),"Retained immutable generation changed");retained.finish();checks++;

        var counters=new BenchmarkLogicalFaces.Session(access);counters.beforeReset();access.counts=new long[]{5,20,1,5};counters.afterWarmup();
        require(counters.prefixEquals(packed,packed),"Counter observation changed geometry");access.counts=new long[]{10,40,2,10};counters.finish();
        Map<?,?> deltas=(Map<?,?>)counters.report().get("compatibilityCounters");
        require(deltas.get("warmupDelta").equals(Map.of("available",true,"faces",5L,"cornerVectors",20L,"cacheArrays",1L,"cacheReferenceSlots",5L))
                && deltas.get("warmupDelta").equals(deltas.get("routeDelta")),"Expansion anywhere in phase was hidden");checks++;
        rejects(()->counters.prefixEquals(packed,packed));rejects(counters::finish);checks++;
        var order=new BenchmarkLogicalFaces.Session(null);rejects(order::afterWarmup);rejects(order::finish);rejects(order::report);checks++;
        var bad=new FakeAccess();bad.counts=new long[]{1,0,0,0};rejects(()->new BenchmarkLogicalFaces.Session(bad).beforeReset());checks++;
        bad.counts=new long[]{5,20,1,5};var decreasing=new BenchmarkLogicalFaces.Session(bad);decreasing.beforeReset();bad.counts=new long[]{0,0,0,0};rejects(decreasing::afterWarmup);checks++;
        var wrongThread=open(null);Throwable[] observed=new Throwable[1];Thread worker=new Thread(()->{try{wrongThread.prefixEquals(List.of(),List.of());}catch(Throwable error){observed[0]=error;}});
        worker.start();worker.join();require(observed[0] instanceof IllegalStateException,"Wrong thread passed");wrongThread.finish();checks++;
        var invalid=open(access);require(!invalid.prefixEquals(packed,Arrays.asList((AmbientQuad)null)),"Null scalar face passed");
        rejects(()->invalid.prefixEquals(new Faces(List.of(new Descriptor(q,column,0))),List.of(q)));checks++;

        // Exercise the same helper against the actual selected archive, or explicitly prove
        // the absent optional class path when this regression is run with immutable P21.
        BenchmarkLogicalFaces.Access actual=BenchmarkLogicalFaces.discover(BenchmarkLogicalFacesRegression.class.getClassLoader());
        if(actual!=null){
            Class<?> scratchClass=Class.forName("dev.overhead.render.PlanktonColumn$Scratch");Object scratch=scratchClass.getConstructor().newInstance();
            var vertex=scratchClass.getMethod("vertex",int.class,int.class,double.class,double.class,double.class);
            var color=scratchClass.getMethod("color",int.class,int.class);
            for(int face=0;face<5;face++){AmbientQuad value=face(face);Vec3d[] points={value.a(),value.b(),value.c(),value.d()};
                for(int corner=0;corner<4;corner++)vertex.invoke(scratch,face,corner,points[corner].x(),points[corner].y(),points[corner].z());color.invoke(scratch,face,value.argb());}
            Object actualColumn=scratchClass.getMethod("freeze",int.class).invoke(scratch,0);
            Class<?> facesClass=Class.forName("dev.overhead.render.AmbientFaceList");
            @SuppressWarnings("unchecked") List<AmbientQuad> actualFaces=(List<AmbientQuad>)facesClass.getMethod("compact",List.class,List.class)
                    .invoke(null,Arrays.asList(new AmbientQuad[5]),List.of(actualColumn));
            var real=open(actual);require(real.prefixEquals(actualFaces,five()) && real.prefixEquals(actualFaces,actualFaces),"Selected compact archive scalar ABI failed");real.finish();
            Map<?,?> delta=(Map<?,?>)((Map<?,?>)real.report().get("compatibilityCounters")).get("routeDelta");
            require(delta.equals(Map.of("available",true,"faces",0L,"cornerVectors",0L,"cacheArrays",0L,"cacheReferenceSlots",0L)),"Cold observer expanded compatibility geometry");
        }
        ClassLoader absentLoader=new ClassLoader(BenchmarkLogicalFacesRegression.class.getClassLoader()){
            @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException{
                if(name.startsWith("dev.overhead.render.AmbientFaceList")||name.startsWith("dev.overhead.render.PlanktonColumn"))throw new ClassNotFoundException(name);
                return super.loadClass(name,resolve);
            }
        };
        require(BenchmarkLogicalFaces.discover(absentLoader)==null,"Absent optional ABI linked compact production classes");checks++;
        System.out.println("Logical prefix regression checks="+checks+" selectedCompactAbi="+(actual!=null)+"; no native context or world queries");
    }
}
