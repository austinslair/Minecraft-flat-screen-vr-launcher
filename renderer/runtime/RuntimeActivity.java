package dev.voxyquest.runtime;

import android.app.Activity;
import android.os.*;
import android.content.*;
import android.widget.*;

public final class RuntimeActivity extends Activity implements ServiceConnection {
    private TextView status;
    private Button start;
    private boolean bound;
    private final Messenger progress = new Messenger(new Handler(Looper.getMainLooper(), message -> {
        status.append("\n"+message.getData().getString("step"));
        if (message.what == 1) release();
        return true;
    }));

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(24*getResources().getDisplayMetrics().density);
        panel.setPadding(pad,pad,pad,pad);
        panel.setBackgroundColor(0xff062421);
        TextView title = new TextView(this);
        title.setText("VoxyQuest   /   Java 21");
        title.setTextSize(26);
        title.setTextColor(0xffffedc3);
        panel.addView(title);
        status = new TextView(this);
        status.setTextSize(17);
        status.setTextColor(0xffcce7dc);
        status.setPadding(0,pad,0,pad);
        status.setText("This check downloads the official Minecraft 1.21.11 client from Mojang. It tests Java and graphics in isolation. It does not start a game or access your instances.");
        panel.addView(status);
        start = new Button(this);
        start.setText("Run check");
        start.setOnClickListener(view -> {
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
        if (bound) status.append("\nRuntime process exited during the last step. Take a screenshot of this screen.");
        release();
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
