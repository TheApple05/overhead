package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Real Minecraft coordinate/cache behavior, without creating a level or graphics context. */
class OceanWaterCacheTest {
    @BeforeAll static void bootstrapVanillaStates() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void cachedKnownCellRemainsAvailableAfterTheReadBudgetIsExhausted() throws Exception {
        var fixture=new Fixture(512,512);
        var position=new BlockPos(-31,63,17);
        BlockState water=Blocks.WATER.defaultBlockState();
        fixture.cache.put(position,water);
        assertSame(water,fixture.read(position.getX(),position.getY(),position.getZ()));
        assertSame(water,fixture.read(position));
        assertTrue(fixture.water(new Vec3d(-30.1,63.9,17.25)));
        assertEquals(512,fixture.reads());
        assertEquals(1,fixture.cache.size());
        assertSame(position,fixture.cache.keySet().iterator().next());
    }

    @Test void cachedNullDoesNotFallThroughToTheMissingWorld() throws Exception {
        var fixture=new Fixture(0,512);
        var position=new BlockPos(3,4,5);
        fixture.cache.put(position,null);
        assertNull(fixture.read(3,4,5));
        assertNull(fixture.read(position));
        assertFalse(fixture.water(new Vec3d(3.5,4.5,5.5)));
        assertEquals(0,fixture.reads());
        assertTrue(fixture.cache.containsKey(position));
        // The absent level is deliberate: a cache miss must reach the unchanged world
        // guard, whereas a cached unavailable cell must return before that access.
        var miss=assertThrows(InvocationTargetException.class,()->fixture.read(4,4,5));
        assertInstanceOf(NullPointerException.class,miss.getCause());
        assertEquals(0,fixture.reads());
        assertEquals(1,fixture.cache.size());
    }

    @Test void probeMutationKeepsImmutableKeysAndHashCollisionsDistinct() throws Exception {
        var fixture=new Fixture(0,0);
        var a=new BlockPos(31,0,0);
        var b=new BlockPos(0,1,0);
        assertNotEquals(a,b); assertEquals(a.hashCode(),b.hashCode());
        BlockState water=Blocks.WATER.defaultBlockState(),stone=Blocks.STONE.defaultBlockState();
        fixture.cache.put(a,water); fixture.cache.put(b,stone);
        var retained=List.copyOf(fixture.cache.keySet());
        var probe=fixture.probe();
        for(int turn=0;turn<40;turn++) {
            assertSame(water,fixture.read(a.getX(),a.getY(),a.getZ()));
            assertSame(stone,fixture.read(b.getX(),b.getY(),b.getZ()));
            assertNull(fixture.read(turn+100,-64,-turn));
            assertSame(probe,fixture.probe(),"One probe is reused instead of allocated per lookup");
        }
        assertEquals(2,fixture.cache.size());
        assertTrue(retained.stream().allMatch(key->key==a || key==b));
        assertTrue(fixture.cache.keySet().stream().noneMatch(BlockPos.MutableBlockPos.class::isInstance));
        assertSame(water,fixture.cache.get(a)); assertSame(stone,fixture.cache.get(b));
        assertEquals(0,fixture.reads());
    }

    @Test void vectorLookupMatchesContainingAtNegativeFractionalAndExtremeBoundaries() throws Exception {
        double[] coordinates={Double.NEGATIVE_INFINITY,-Double.MAX_VALUE,Integer.MIN_VALUE-1.0,
                Integer.MIN_VALUE,Math.nextDown(-30_000_000.0),-30_000_000,-1.0000000001,-1,
                Math.nextDown(0.0),-0.0,0.0,Math.nextDown(1.0),1,30_000_000,
                Math.nextUp(30_000_000.0),Integer.MAX_VALUE,Integer.MAX_VALUE+1.0,
                Double.MAX_VALUE,Double.POSITIVE_INFINITY,Double.NaN};
        var legacyBlock=method("block",Vec3d.class);
        for(double coordinate:coordinates) {
            Vec3d point=new Vec3d(coordinate,63.9,-coordinate);
            BlockPos expected=BlockPos.containing(point.x(),point.y(),point.z());
            assertEquals(expected,legacyBlock.invoke(null,point),"Historical conversion descriptor remains available");
            var fixture=new Fixture(0,512);
            fixture.cache.put(expected,Blocks.WATER.defaultBlockState());
            assertTrue(fixture.water(point),"A coordinate mismatch would touch the deliberately absent world");
            assertEquals(expected,fixture.probe());
            assertEquals(expected.hashCode(),fixture.probe().hashCode());
            assertEquals(0,fixture.reads());
            assertSame(expected,fixture.cache.keySet().iterator().next());
        }
    }

    @Test void anUncachedBudgetMissDoesNotReadTheWorldOrInsertAKey() throws Exception {
        for(int used:new int[]{0,512,513}) {
            int limit=used==0?0:512;
            var fixture=new Fixture(used,limit);
            for(BlockPos position:List.of(new BlockPos(-30_000_000,-64,30_000_000),
                    new BlockPos(Integer.MIN_VALUE,Integer.MAX_VALUE,Integer.MIN_VALUE),BlockPos.ZERO)) {
                assertNull(fixture.read(position.getX(),position.getY(),position.getZ()));
                assertNull(fixture.read(position));
            }
            assertEquals(used,fixture.reads());
            assertTrue(fixture.cache.isEmpty(),"Budget-exhausted unknown cells are not cached as loaded negatives");
        }
    }

    @Test void clearDropsCachedCellsAndLeavesPreviouslyRetainedKeysStable() throws Exception {
        var fixture=new Fixture(11,512);
        var position=new BlockPos(3,4,5);
        fixture.cache.put(position,null);
        var retained=List.copyOf(fixture.cache.keySet());
        assertNull(fixture.read(3,4,5));
        fixture.swarm.clear();
        assertTrue(fixture.cache.isEmpty());
        assertEquals(0,fixture.reads());
        assertEquals(0,field("readLimit").getInt(fixture.swarm));
        assertNull(fixture.read(99,100,101));
        assertSame(position,retained.getFirst());
        assertEquals(new BlockPos(3,4,5),retained.getFirst());
    }

    @Test void separateSwarmsCannotMutateEachOthersLookupProbe() throws Exception {
        var first=new Fixture(0,512); var second=new Fixture(0,512);
        BlockState water=Blocks.WATER.defaultBlockState(),stone=Blocks.STONE.defaultBlockState();
        var a=new BlockPos(2,4,6);var b=new BlockPos(-2,-4,-6);
        first.cache.put(a,water);second.cache.put(b,stone);
        assertNotSame(first.probe(),second.probe());
        assertSame(water,first.read(2,4,6));
        assertSame(stone,second.read(-2,-4,-6));
        assertEquals(a,first.probe());assertEquals(b,second.probe());
        assertSame(water,first.read(new BlockPos.MutableBlockPos(2,4,6)),
                "The retained object-position method still accepts a caller-owned lookup position");
    }

    private static final class Fixture {
        final BioluminescentSwarm swarm=new BioluminescentSwarm();
        final Map<BlockPos,BlockState> cache;
        @SuppressWarnings("unchecked") Fixture(int reads,int limit) throws Exception {
            cache=(Map<BlockPos,BlockState>)field("blocks").get(swarm);
            field("reads").setInt(swarm,reads);field("readLimit").setInt(swarm,limit);
            assertNull(field("level").get(swarm));
        }
        BlockState read(int x,int y,int z) throws Exception {return (BlockState)method("read",int.class,int.class,int.class).invoke(swarm,x,y,z);}
        BlockState read(BlockPos position) throws Exception {return (BlockState)method("read",BlockPos.class).invoke(swarm,position);}
        boolean water(Vec3d position) throws Exception {return (boolean)method("water",Vec3d.class).invoke(swarm,position);}
        int reads() throws Exception {return field("reads").getInt(swarm);}
        BlockPos.MutableBlockPos probe() throws Exception {return (BlockPos.MutableBlockPos)field("waterLookup").get(swarm);}
    }
    private static Field field(String name) throws Exception {
        Field field=BioluminescentSwarm.class.getDeclaredField(name);field.setAccessible(true);return field;
    }
    private static Method method(String name,Class<?>...parameters) throws Exception {
        Method method=BioluminescentSwarm.class.getDeclaredMethod(name,parameters);method.setAccessible(true);return method;
    }
}
