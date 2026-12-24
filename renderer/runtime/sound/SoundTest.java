import java.nio.file.*;
import javax.sound.sampled.*;

/**
 * Plays a tone through Java's own sound, as mods for music do, and an MP3 file with the player that
 * most of them share, when one of those mods is there. Runs alone on a PC, and as a mod in the emulator.
 */
public final class SoundTest implements net.fabricmc.api.ClientModInitializer {
    @Override public void onInitializeClient(){
        var thread=new Thread(SoundTest::run,"Sound test");
        thread.setDaemon(true);
        thread.start();
    }
    private static void say(String words){org.slf4j.LoggerFactory.getLogger("Sound test").error(words);}
    private static void run(){
        try{
            for(var mixer:AudioSystem.getMixerInfo()) say("Found "+mixer.getName()+" with "+AudioSystem.getMixer(mixer).getSourceLineInfo().length+" lines");
            var format=new AudioFormat(44100,16,2,true,true); // The order of bytes that these mods use.
            byte[] tone=new byte[44100*4];
            for(int i=0;i<44100;i++) for(int c=0;c<2;c++){
                int value=(int)(Math.sin(i*2*Math.PI*440/44100)*8000);
                tone[i*4+c*2]=(byte)(value>>8);tone[i*4+c*2+1]=(byte)value;
            }
            try(var line=AudioSystem.getSourceDataLine(format)){
                line.open(format);line.start();
                long start=System.nanoTime();
                line.write(tone,0,tone.length);line.drain();
                double took=(System.nanoTime()-start)/1e9,heard=line.getMicrosecondPosition()/1e6;
                say(String.format(java.util.Locale.ROOT,"Tone %s: %.2f s, heard %.2f s",took>.7 && took<3 && heard>.95?"played":"WRONG",took,heard));
            }
            try{Class.forName("com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager");}
            catch(ClassNotFoundException none){say("No music mod here");return;}
            Mp3.play(format);
        }catch(Throwable error){
            var trace=new java.io.StringWriter();
            error.printStackTrace(new java.io.PrintWriter(trace));
            say("Sound test failed: "+trace);
        }
    }
    private static final class Mp3 {
        static void play(AudioFormat format) throws Exception {
            var file=Files.createTempFile("tone",".mp3");
            try(var in=SoundTest.class.getResourceAsStream("/tone.mp3")){Files.copy(in,file,StandardCopyOption.REPLACE_EXISTING);}
            var manager=new com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager();
            manager.getConfiguration().setOutputFormat(com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats.COMMON_PCM_S16_BE);
            manager.registerSourceManager(new com.sedmelluq.discord.lavaplayer.source.local.LocalAudioSourceManager());
            var player=manager.createPlayer();
            manager.loadItem(file.toString(),new com.sedmelluq.discord.lavaplayer.player.FunctionalResultHandler(player::playTrack,null,()->say("The MP3 was not found"),error->say("The MP3 did not load: "+error))).get();
            var from=com.sedmelluq.discord.lavaplayer.format.AudioPlayerInputStream.createStream(player,com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats.COMMON_PCM_S16_BE,10_000,true);
            var heard=from.getFormat();
            byte[] all=new byte[(int)(heard.getSampleRate()*heard.getFrameSize()*3/2)]; // One and a half seconds.
            long start=System.nanoTime();
            try(var line=AudioSystem.getSourceDataLine(heard)){
                line.open(heard);line.start();
                byte[] piece=new byte[3840]; // It only reads right to the start of an array.
                for(int at=0,n;at<all.length && (n=from.read(piece))>0;at+=n){
                    line.write(piece,0,n);
                    System.arraycopy(piece,0,all,at,Math.min(n,all.length-at));
                }
                line.drain();
            }
            int waves=0,loudest=0;
            short last=0;
            for(int i=0;i+3<all.length;i+=4){
                short now=(short)(all[i]<<8|all[i+1]&255);
                if(last<=0 && now>0) waves++;
                last=now;loudest=Math.max(loudest,Math.abs(now));
            }
            say(String.format(java.util.Locale.ROOT,"MP3 %s: tone of %.0f Hz, loudest %d, %.2f s",
                Math.abs(waves/1.5-440)<15 && loudest>3000?"played":"WRONG",waves/1.5,loudest,(System.nanoTime()-start)/1e9));
            player.destroy();manager.shutdown();
            Files.deleteIfExists(file);
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length>0) System.load(Path.of(args[0]).toAbsolutePath().toString());
        run();System.exit(0);
    }
}
