import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.concurrent.*;
import tel.schich.libdatachannel.*;

/**
 * Two ends of a Bedrock player's connection in one game, over the library that Geyser uses. Then the
 * world that is played is opened, as the button of Open to Bedrock does. Runs as a mod beside Geyser.
 */
public final class BedrockTest implements net.fabricmc.api.ClientModInitializer {
    private static void say(String words){org.slf4j.LoggerFactory.getLogger("Bedrock test").error(words);}
    @Override public void onInitializeClient(){
        var thread=new Thread(()->{
            try{
                connect();
                open();
            }catch(Throwable error){
                var trace=new java.io.StringWriter();
                error.printStackTrace(new java.io.PrintWriter(trace));
                say("Bedrock test failed: "+trace);
            }
        },"Bedrock test");
        thread.setDaemon(true);
        thread.start();
    }
    private static void connect() throws Exception {
        LibDataChannel.initialize();
        try(var maps=Files.lines(Path.of("/proc/self/maps"))){
            say("Library: "+maps.filter(line->line.contains("datachannel-java")).map(line->line.substring(line.indexOf('/'))).findFirst().orElse("none"));
        }
        var back=new CompletableFuture<byte[]>();
        var sent=new byte[100_000];
        new java.util.Random(7).nextBytes(sent);
        try(var host=PeerConnection.createPeer(PeerConnectionConfiguration.DEFAULT);
            var friend=PeerConnection.createPeer(PeerConnectionConfiguration.DEFAULT)){
            host.onLocalDescription.register((peer,text,type)->friend.setRemoteDescription(text,type));
            friend.onLocalDescription.register((peer,text,type)->host.setRemoteDescription(text,type));
            host.onLocalCandidate.register((peer,candidate,id)->friend.addRemoteCandidate(candidate,id));
            friend.onLocalCandidate.register((peer,candidate,id)->host.addRemoteCandidate(candidate,id));
            // The host sends everything that it gets back.
            host.onDataChannel.register((peer,channel)->channel.onMessage.register(DataChannelCallback.Message.handleBinary((from,data)->{
                var copy=ByteBuffer.allocateDirect(data.remaining()).put(data).flip();
                from.sendMessage(copy);
            })));
            var channel=friend.createDataChannel("world");
            channel.onMessage.register(DataChannelCallback.Message.handleBinary((from,data)->{
                var copy=new byte[data.remaining()];
                data.get(copy);
                back.complete(copy);
            }));
            channel.onOpen.register(from->from.sendMessage(ByteBuffer.allocateDirect(sent.length).put(sent).flip()));
            var got=back.get(30,TimeUnit.SECONDS);
            say("Sent "+sent.length+" bytes there and back: "+(java.util.Arrays.equals(got,sent)?"the same":"DIFFERENT"));
        }
    }
    private static void open() throws Exception {
        var type=Class.forName("net.minecraft.client.Minecraft");
        var game=type.getMethod("getInstance").invoke(null);
        Object server=null;
        while(server==null || type.getField("player").get(game)==null){
            Thread.sleep(500);
            if(game==null) game=type.getMethod("getInstance").invoke(null);
            else server=type.getMethod("getSingleplayerServer").invoke(game);
        }
        // The other checks of the same game come first.
        var folder=((java.io.File)type.getField("gameDirectory").get(game)).toPath();
        while(!Files.exists(folder.resolve("bedrock-go"))) Thread.sleep(500);
        Object world=server;
        ((Executor)game).execute(()->{
            try{
                var scope=Class.forName("net.minecraft.server.MinecraftServer$MultiplayerScope");
                long begin=System.nanoTime();
                var opened=world.getClass().getMethod("publishServer",scope,boolean.class,int.class)
                    .invoke(world,scope.getField("LAN").get(null),false,25599);
                say("World opened: "+opened+", "+(System.nanoTime()-begin)/1_000_000+" ms");
            }catch(ReflectiveOperationException error){say("Bedrock test failed: "+error+" "+error.getCause());}
        });
    }
}
