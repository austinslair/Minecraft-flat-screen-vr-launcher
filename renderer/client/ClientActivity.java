package dev.voxyquest.runtime;

import android.os.Message;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.LinearLayout;

/** A live loading preview. The private service exits when this view is closed. */
public final class ClientActivity extends RuntimeSetup implements SurfaceHolder.Callback {
    private SurfaceView output;
    private boolean running;
    @Override protected boolean client(){return true;}
    @Override protected String title(){return "VoxyQuest   /   Voxy GLES";}
    @Override protected String description(){return "Live startup preview for Minecraft Java 1.21.11. Uses the demo in private storage. No VR gameplay or controls yet.";}
    @Override protected void preview(){}
    @Override protected void preparePanel(LinearLayout panel){
        output=new SurfaceView(this);
        output.getHolder().addCallback(this);
        output.getHolder().setFixedSize(854,480);
        start.setEnabled(false);
        panel.addView(output,1,new LinearLayout.LayoutParams(-1,Math.max(1,getResources().getDisplayMetrics().heightPixels*2/5)));
    }
    @Override protected void configure(Message request){
        running=true;
        request.getData().putParcelable("output",output.getHolder().getSurface());
        start.setText("Close preview");
        start.setEnabled(true);
        start.setOnClickListener(view -> finish());
    }
    @Override public void surfaceCreated(SurfaceHolder holder){if(!running) start.setEnabled(true);}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder holder){if(running) finish();}
}
