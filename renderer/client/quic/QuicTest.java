import gg.essential.quic.backend.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Two ends of Essential's world sharing in one game: the host's, which sends everything that it
 * gets from its friend back, and the friend's. What the internet would carry goes from one to the other.
 * Runs alone on a PC, and as a mod in the emulator.
 */
public final class QuicTest implements net.fabricmc.api.ClientModInitializer {
    @Override public void onInitializeClient(){
        var thread=new Thread(()->{
            try{run();}catch(Throwable error){
                var trace=new StringWriter();
                error.printStackTrace(new PrintWriter(trace));
                say("QUIC test failed: "+trace);
            }
        },"QUIC test");
        thread.setDaemon(true);
        thread.start();
    }
    private static void say(String words){org.slf4j.LoggerFactory.getLogger("QUIC test").error(words);}
    public static void main(String[] args) throws Exception {run();System.exit(0);}
    private static final class End implements QuicListener {
        final CountDownLatch open=new CountDownLatch(1);
        final ExecutorService wire=Executors.newSingleThreadExecutor(work->{var t=new Thread(work,"QUIC wire");t.setDaemon(true);return t;});
        final QuicBackend backend;
        End other;
        long packets;
        End(String name){backend=QuicBackendLoader.INSTANCE.createImpl(org.slf4j.LoggerFactory.getLogger(name),this);}
        public void onOpen(){open.countDown();}
        public void onReceivingStreamClosed(){}
        public void onClosed(){}
        public void transportSend(byte[] data){packets++;wire.execute(()->other.backend.transportRecv(data));}
        ByteArrayOutputStream got;
        public synchronized void quicRecv(byte[] data){
            if(got==null) backend.quicSend(data);
            else{got.writeBytes(data);notifyAll();}
        }
        synchronized byte[] receive(int size) throws Exception {
            for(long end=System.nanoTime()+60_000_000_000L;got.size()<size;wait(100))
                if(System.nanoTime()>end) throw new IOException("Only "+got.size()+" bytes after 60 s");
            return got.toByteArray();
        }
    }
    static void run() throws Exception {
        End host=new End("host"),friend=new End("friend");
        host.other=friend;friend.other=host;
        friend.got=new ByteArrayOutputStream();
        host.backend.accept(1); // Where the host has its resource packs, not used here.
        friend.backend.connect();
        if(!friend.open.await(60,TimeUnit.SECONDS)) throw new IOException("No connection after 60 s");
        byte[] sent=new byte[4*1024*1024];
        new Random(5).nextBytes(sent);
        long start=System.nanoTime();
        for(int i=0;i<sent.length;i+=8192) friend.backend.quicSend(Arrays.copyOfRange(sent,i,i+8192));
        if(!Arrays.equals(sent,friend.receive(sent.length))) throw new IOException("Something else came back");
        double time=(System.nanoTime()-start)/1e6;
        String library="?";
        try(var maps=new BufferedReader(new FileReader("/proc/self/maps"))){
            for(String line;(line=maps.readLine())!=null;) if(line.contains("netty_quiche")){library=line.substring(line.indexOf('/'));break;}
        }
        say(String.format("QUIC test passed: 4 MB there and back in %.0f ms, %d and %d packets, with %s",time,host.packets,friend.packets,library));
        friend.backend.close();
        host.backend.close();
    }
}
