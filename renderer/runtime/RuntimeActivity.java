package dev.voxyquest.runtime;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import java.io.*;
import java.nio.file.*;
import android.os.*;
import android.content.*;
import android.widget.*;

public final class RuntimeActivity extends Activity implements ServiceConnection {
    private TextView status;
    private RuntimeTerrain terrain;
    private Button start;
    private boolean bound;
    private long startedAt;
    private final Messenger progress = new Messenger(new Handler(Looper.getMainLooper(), message -> {
        status.append("\n"+message.getData().getString("step"));
        if (message.what == 1) {
            release();
            if (message.getData().getString("step").startsWith("PASS ")) {
                try { preview(); }
                catch (Exception error) { status.setText("Preview failed: "+error); }
            }
        }
        return true;
    }));

    private void preview() throws IOException {
        terrain = new RuntimeTerrain(this);
        FrameLayout panel = new FrameLayout(this);
        panel.addView(terrain);
        TextView label = new TextView(this);
        label.setText("Overworld   ·   Seed "+terrain.seed+"   ·   X "+terrain.x0+"   Z "+terrain.z0+"\nBase terrain   /   Drag to rotate");
        label.setTextColor(0xffffefcf);
        label.setBackgroundColor(0xe0062421);
        label.setPadding(20,12,20,12);
        panel.addView(label,new FrameLayout.LayoutParams(-2,-2,android.view.Gravity.TOP|android.view.Gravity.START));
        LinearLayout controls=new LinearLayout(this);
        for (String action : new String[]{"−","+","Close"}) {
            Button button=new Button(this);
            button.setText(action);
            button.setOnClickListener(v -> {
                if(action.equals("Close")) finish();
                else terrain.zoom(action.equals("+")?1.25f:.8f);
            });
            controls.addView(button);
        }
        panel.addView(controls,new FrameLayout.LayoutParams(-2,-2,android.view.Gravity.BOTTOM|android.view.Gravity.END));
        setContentView(panel);
    }

    @Override protected void onPause() {
        if(terrain!=null) terrain.onPause();
        super.onPause();
    }
    @Override protected void onResume() {
        super.onResume();
        if(terrain!=null) terrain.onResume();
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(24*getResources().getDisplayMetrics().density);
        panel.setPadding(pad,pad,pad,pad);
        panel.setBackgroundColor(0xff062421);
        TextView title = new TextView(this);
        title.setText("VoxyQuest   /   Java 21   ·   0.4");
        title.setTextSize(26);
        title.setTextColor(0xffffedc3);
        panel.addView(title);
        status = new TextView(this);
        status.setTextSize(17);
        status.setTextColor(0xffcce7dc);
        status.setPadding(0,pad,0,pad);
        status.setText("Preview Minecraft 1.21.11 Overworld terrain. First use downloads the client and libraries from Mojang. Your saves and mods stay untouched.");
        panel.addView(status);
        start = new Button(this);
        start.setText("Generate terrain");
        start.setOnClickListener(view -> {
            startedAt = System.currentTimeMillis();
            start.setEnabled(false);
            status.setText("Starting isolated runtime…");
            bound = bindService(new Intent(this,RuntimeService.class),this,BIND_AUTO_CREATE);
            if (!bound) status.append("\nCould not start the Android service.");
        });
        panel.addView(start);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (!bound) return;
        Message request = Message.obtain();
        request.replyTo = progress;
        try { new Messenger(binder).send(request); }
        catch (RemoteException failure) { onServiceDisconnected(name); }
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        if (!bound) return;
        release();
        status.setText("Runtime stopped. Reading the last step…");
        new Thread(() -> {
            String details = failureDetails();
            runOnUiThread(() -> status.setText(details));
        },"runtime-report").start();
    }

    private String failureDetails() {
        Path root = getFilesDir().toPath();
        String step = "Android host startup";
        try (BufferedReader input = Files.newBufferedReader(root.resolve("stage"))) {
            step = input.readLine();
        } catch (IOException ignored) {}
        StringBuilder result = new StringBuilder("Stopped during ").append(step);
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
        start.setText("Close");
        start.setEnabled(true);
        start.setOnClickListener(view -> finish());
    }

    @Override public void onDestroy() {
        release();
        super.onDestroy();
    }
}
