package dev.voxyquest.runtime;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import java.io.*;
import java.nio.file.*;
import android.os.*;
import android.content.*;
import android.widget.*;

public abstract class RuntimeSetup extends Activity implements ServiceConnection {
    protected TextView status;
    protected Button start;
    private boolean bound;
    private Messenger service;
    // 0 touch, 1 lift, 2 move, 3 key down, 4 key up, 5 key repeat, 6 character,
    // 7 button down, 8 button up, 9 scroll, 10 window size, 11 locked mouse movement,
    // 12 pointer state. IDs 16 to 18 are display requests.
    protected void pointer(int action,int x,int y){
        if(service==null || !bound) return;
        try{service.send(Message.obtain(null,(action<6?10:24)+action,x,y));}
        catch(RemoteException ignored){onServiceDisconnected(null);}
    }
    protected void progressChanged(String step){}
    protected void mouseLocked(boolean locked){}
    protected void requestImmersive(){
        if(!bound || service==null) return;
        Message request=Message.obtain(null,17);
        request.replyTo=progress;
        request.getData().putString("clipboard",RuntimeService.clipboard(this));
        try{service.send(request);}catch(RemoteException failure){onServiceDisconnected(null);}
    }
    protected void suspendDisplay(){
        if(!bound || service==null) return;
        try{service.send(Message.obtain(null,18));}catch(RemoteException failure){onServiceDisconnected(null);}
    }
    protected void restoreDisplay(android.view.Surface surface){
        if(!bound || service==null || !surface.isValid()) return;
        Message request=Message.obtain(null,16);
        request.getData().putParcelable("output",surface);
        try{service.send(request);}catch(RemoteException failure){onServiceDisconnected(null);}
    }
    protected Path instanceDirectory;
    private File reportFile;
    private long startedAt;
    protected void beginReport(String version,boolean immersive){
        reportFile=new File(getFilesDir(),"voxy-gles.txt");
        try(FileWriter writer=new FileWriter(reportFile,false)){
            writer.write("Voxy GLES / "+Mods.loaderName(version)+" "+Mods.minecraft(version)+" / "+(instanceDirectory==null?"demo":"installed")
                +" / "+(immersive?"VR":"desktop")+"\n");
        }catch(IOException ignored){reportFile=null;}
    }
    // Only fixed milestones, exception types and method names. Never export
    // game arguments, account fields, chat, file paths or arbitrary log lines.
    protected void reportStage(String stage){
        if(reportFile==null) return;
        try(FileWriter writer=new FileWriter(reportFile,true)){
            writer.write(stage+"\n");
        }catch(IOException ignored){}
    }
    private void recordStop(String detail){
        if(reportFile==null) return;
        StringBuilder safe=new StringBuilder("Client stopped");
        for(String line:detail.split("\n")){
            String symbol=line.trim().split("[:( ]",2)[0];
            if(line.matches("Android exit reason [0-9]+ +status -?[0-9]+")) safe.append("\n").append(line);
            else if(line.matches("Mod: [\\w .+()\\[\\]!-]{1,100}")) safe.append("\n").append(line);
            else if(symbol.matches("[a-zA-Z0-9_.$/]+(Error|Exception|Throwable)")) safe.append("\n").append(symbol);
            else if(line.startsWith("at ") && line.contains("(")){
                String frame=line.substring(3,line.indexOf('('));
                if(frame.matches("[a-zA-Z0-9_.$/<>]+")) safe.append("\n  at ").append(frame);
            }
        }
        reportStage(safe.toString());
    }
    private final Messenger progress = new Messenger(new Handler(Looper.getMainLooper(), message -> {
        if(message.what==2){mouseLocked(message.arg1!=0);return true;}
        if(message.what==4){
            String link=message.getData().getString("link");
            if(FilePick.asks(this,link)){
                startActivity(new Intent(this,FilePick.class).putExtra("ask",link.substring(FilePick.SCHEME.length())));
                return true;
            }
            try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(link)));}
            catch(RuntimeException nothing){android.widget.Toast.makeText(this,"No browser can open this link",android.widget.Toast.LENGTH_LONG).show();}
            return true;
        }
        String step=message.getData().getString("step","Minecraft stopped");
        status.setText(step);
        progressChanged(step);
        if (message.what == 1) {
            recordStop(String.valueOf(status.getText()));
            release();
            runtimeStopped();
        }
        return true;
    }));

    protected void preparePanel(LinearLayout panel){}
    protected void configure(Message request){}
    protected String storage(){return "voxyclient";}
    protected abstract String description();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(24*getResources().getDisplayMetrics().density);
        panel.setPadding(pad,pad,pad,pad);
        panel.setBackground(Ui.shape(this,Ui.CARD,18));
        TextView title = new TextView(this);
        title.setText("VoxyQuest");
        title.setTextSize(26);
        title.setTextColor(Ui.BRIGHT);
        panel.addView(title);
        status = new TextView(this);
        status.setTextSize(17);
        status.setTextColor(Ui.TEXT);
        status.setPadding(0,pad,0,pad);
        status.setText(description());
        panel.addView(status);
        start = new Button(this);
        start.setText("Starting Minecraft…");
        start.setOnClickListener(view -> {
            startedAt = System.currentTimeMillis();
            start.setEnabled(false);
            status.setText("Starting isolated runtime…");
            bound = bindService(new Intent(this,RuntimeService.class),this,BIND_AUTO_CREATE|BIND_IMPORTANT);
            if (!bound) {
                status.append("\nCould not start the Android service.");
                release();
                runtimeStopped();
            }
        });
        panel.addView(start);
        preparePanel(panel);
        showPanel(panel);
    }

    protected void showPanel(LinearLayout panel) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (!bound) return;
        Message request = Message.obtain();
        request.what=2;
        request.replyTo = progress;
        configure(request);
        service=new Messenger(binder);
        try { service.send(request); }
        catch (RemoteException failure) { onServiceDisconnected(name); }
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        if (!bound) return;
        release();
        runtimeStopped();
        status.setText("Runtime stopped. Reading the last step…");
        new Thread(() -> {
            String details = failureDetails();
            runOnUiThread(() -> {recordStop(details);status.setText(details);});
        },"runtime-report").start();
    }

    protected void runtimeStopped(){}

    // Read only this run's crash header or log tail. Never display the system
    // details, launch command or unrelated log messages on the capture screen.
    private String minecraftFailure(Path root){
        File newest=null;
        Path game=instanceDirectory!=null?instanceDirectory:root.resolve("demo");
        for(Path dir:new Path[]{game.resolve("crash-reports"),root.resolve("crash-reports")}){
            File[] files=dir.toFile().listFiles();
            if(files==null) continue;
            for(File f:files) if(f.getName().startsWith("crash-") && f.getName().endsWith(".txt")
                    && f.lastModified()>=startedAt && (newest==null || f.lastModified()>newest.lastModified())) newest=f;
        }
        for(File f:new File[]{newest,game.resolve("logs/latest.log").toFile(),root.resolve("logs/latest.log").toFile()}){
            if(f==null || f.lastModified()<startedAt) continue;
            try(RandomAccessFile in=new RandomAccessFile(f,"r")){
                byte[] chunk=new byte[(int)Math.min(98304L,in.length())];
                if(f!=newest) in.seek(in.length()-chunk.length);
                in.readFully(chunk);
                String error="",frames="";
                boolean active=f==newest;
                int count=0;
                java.util.List<String> trace=new java.util.ArrayList<>();
                for(String raw:new String(chunk,java.nio.charset.StandardCharsets.UTF_8).split("\n")){
                    String line=raw.trim();
                    if(f==newest && (line.startsWith("-- ") || line.startsWith("A detailed walkthrough"))) break;
                    if(line.contains("Unreported exception thrown") || line.contains("Reported exception thrown")
                            || line.contains("Encountered an unexpected exception")) active=true;
                    if(!active || line.length()>2048) continue;
                    trace.add(line);
                    if(line.startsWith("Caused by: ") || (error.isEmpty() && line.matches("[\\w.$/]+(?:Exception|Error|Throwable)(?::.*)?"))){
                        if(line.matches("(?i).*(token|authorization|bearer|password|https?://).*")) line=line.split(": ",2)[0];
                        error=line.substring(0,Math.min(180,line.length()));
                        frames="";
                        count=0;
                    }else if(!error.isEmpty() && line.startsWith("at ") && count++<8){
                        frames+="\n"+line.substring(0,Math.min(125,line.length()));
                    }else if(!error.isEmpty() && line.startsWith("[")) break;
                }
                if(!error.isEmpty()){
                    String mod=Blame.mod(trace,game.resolve("mods").toFile());
                    return (mod.isEmpty()?"":"Mod: "+mod+"\n")+error+frames;
                }
            }catch(IOException ignored){}
        }
        return "";
    }

    private String failureDetails() {
        Path root = getDir(storage(),MODE_PRIVATE).toPath();
        String step = "Android host startup";
        try (BufferedReader input = Files.newBufferedReader(root.resolve("stage"))) {
            step = input.readLine();
        } catch (IOException ignored) {}
        StringBuilder result = new StringBuilder("Stopped during ").append(step);
        String failure=minecraftFailure(root);
        if(!failure.isEmpty()) result=new StringBuilder("Minecraft stopped\n").append(failure);
        try(BufferedReader latest=Files.newBufferedReader(root.resolve("client-stage"))){
            String last=latest.readLine();
            if(last!=null) result.append("\nLast step ").append(last,0,Math.min(200,last.length()));
        }catch(IOException ignored){}
        if(failure.isEmpty()) try(BufferedReader history=Files.newBufferedReader(root.resolve("client-history"))){
            String line;
            while((line=history.readLine())!=null){
                if(line.startsWith("Minecraft texture verified ") || line.startsWith("GLES linked ") ||
                   line.startsWith("GLES presented ") || line.startsWith("GLES draw ") || line.startsWith("Pipeline ") || line.startsWith("Render pass: "))
                    result.append("\n").append(line,0,Math.min(line.length(),160));
                if(result.length()>540) break;
            }
        }catch(IOException ignored){}
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                ActivityManager manager = getSystemService(ActivityManager.class);
                for (ApplicationExitInfo info : manager.getHistoricalProcessExitReasons(null,0,8)) {
                    if (!info.getProcessName().equals(getPackageName()+":openjdk") ||
                            info.getTimestamp() < startedAt) continue;
                    result.append("\nAndroid exit reason ").append(info.getReason())
                          .append("   status ").append(info.getStatus());
                    break;
                }
            } catch (RuntimeException ignored) {}
        }
        // Report just the VM signal and failing frame, never paths or command lines.
        try (BufferedReader input = Files.newBufferedReader(root.resolve("hotspot.log"))) {
            for (int i=0;i<20;i++) {
                String line = input.readLine();
                if (line == null) break;
                if (line.contains("SIG") || line.contains(".so+"))
                    result.append("\n").append(line,0,Math.min(line.length(),100));
            }
        } catch (IOException ignored) {}
        return result.append("\nPlease capture this screen.").toString();
    }

    private void release() {
        if (bound) unbindService(this);
        bound = false;
        service=null;
        start.setText("Close");
        start.setEnabled(true);
        start.setOnClickListener(view -> finish());
    }

    @Override public void onDestroy() {
        release();
        super.onDestroy();
    }
}
