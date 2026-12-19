package dev.voxyquest.runtime;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import java.io.*;
import java.nio.file.*;
import android.os.*;
import android.content.*;
import android.widget.*;

public final class RuntimeActivity extends RuntimeSetup {
    private RuntimeTerrain terrain;
    @Override protected void preview() throws IOException {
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

}
