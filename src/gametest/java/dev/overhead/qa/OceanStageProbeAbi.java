package dev.overhead.qa;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import java.net.JarURLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exact archived bytes/callsites before observation; never accesses a game world. */
public final class OceanStageProbeAbi {
    static final String SWARM="dev/overhead/environment/BioluminescentSwarm.class";
    static final String HABITATS="(Ljava/util/ArrayList;Ljava/util/ArrayList;Ljava/util/List;)V";
    static final Map<String,String> CLASS_HASHES=Map.of(
        SWARM,"76a33125ac8809e4e68934977d70b15b4af15cefcd78eec9bdac692aa42bd29a",
        "dev/overhead/cloud/CloudLayers.class","3481a8460f7b03c5c2fed3abbbe217c5ddf6325a1a931ee4b37018e04972b53b",
        "dev/overhead/OverheadClient.class","b6dc657bbcaccbb402c2595dad17abf7d370a3830b6200d3872c02c00291c66d");
    private OceanStageProbeAbi() { }
    static String sha(byte[] data) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
    public static Map<String,Object> verify() {
        try {
            Path selected=Path.of(System.getProperty("overhead.qa.evidenceJar","")).toRealPath();
            OceanStageProbe.require(Files.isRegularFile(selected) && sha(Files.readAllBytes(selected)).equals(OceanStageProbe.PRODUCTION),"Selected immutable P22 differs");
            var hashes=new LinkedHashMap<String,String>();
            for(var entry:CLASS_HASHES.entrySet()) {
                var resource=OceanStageProbeAbi.class.getClassLoader().getResource(entry.getKey());
                OceanStageProbe.require(resource!=null && resource.openConnection() instanceof JarURLConnection,"Target is not from its selected archive");
                var connection=(JarURLConnection)resource.openConnection();
                OceanStageProbe.require(Path.of(connection.getJarFileURL().toURI()).toRealPath().equals(selected),"Target runtime origin differs");
                byte[] bytes;try(var stream=resource.openStream()){bytes=stream.readAllBytes();}
                OceanStageProbe.require(sha(bytes).equals(entry.getValue()),"Target runtime bytes differ");hashes.put(entry.getKey(),entry.getValue());
                if(entry.getKey().equals(SWARM))validateLoop(bytes);
            }
            return Map.of("productionJarSha256",OceanStageProbe.PRODUCTION,"runtimeClassSha256",hashes,
                    "listIteratorCallsites",3,"planktonLoopOrdinal",1,"loopEndOrdinal",2,
                    "planktonCallInsideLoop",true,"freshValidationInsideLoop",true,"surfaceGlintInsideLoop",true);
        } catch(Exception failure) { throw new IllegalStateException("Ocean stage target ABI unavailable",failure); }
    }
    static void validateLoop(byte[] bytes) {
        ClassNode node=new ClassNode();new ClassReader(bytes).accept(node,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        MethodNode method=node.methods.stream().filter(m->m.name.equals("extractHabitats") && m.desc.equals(HABITATS)).findFirst().orElseThrow();
        int iterators=0,columns=0,validation=0,glints=0;
        for(var instruction:method.instructions)if(instruction instanceof MethodInsnNode call) {
            if(call.owner.equals("java/util/List") && call.name.equals("iterator") && call.desc.equals("()Ljava/util/Iterator;"))iterators++;
            if(call.owner.equals("dev/overhead/environment/BioluminescentSwarm") && call.name.equals("planktonColumnInto")) {
                OceanStageProbe.require(iterators==2,"Column call escaped the second complete loop");columns++;
            }
            if(call.owner.equals("dev/overhead/environment/BioluminescentSwarm") && call.name.equals("verified")
                    && call.desc.startsWith("(Ldev/overhead/render/PlanktonColumn$Scratch;")) {
                OceanStageProbe.require(iterators==2,"Fresh column validation escaped coarse loop");validation++;
            }
            if(call.owner.equals("dev/overhead/environment/BioluminescentSwarm") && call.name.equals("surfaceGlint")) {
                OceanStageProbe.require(iterators==2,"Glint call escaped the second complete loop");glints++;
            }
        }
        OceanStageProbe.require(iterators==3 && columns==1 && validation==1 && glints==1,"Coarse loop callsites changed");
    }
}
