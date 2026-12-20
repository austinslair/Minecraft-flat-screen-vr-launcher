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
    @Override protected String description(){return "Live startup preview for Minecraft Java 1.21.11. Uses the demo in private storage. Tap to navigate menus. VR gameplay is unavailable.";}
    @Override protected void preview(){}
    @Override protected void preparePanel(LinearLayout panel){
        output=new SurfaceView(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int width=Math.min(MeasureSpec.getSize(widthSpec),getResources().getDisplayMetrics().heightPixels*3/4*854/480);
                setMeasuredDimension(width,Math.max(1,width*480/854));
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event){
                if(!running) return false;
                int action=event.getActionMasked();
                if(action==android.view.MotionEvent.ACTION_CANCEL) action=android.view.MotionEvent.ACTION_UP;
                if(action>2) return true;
                getParent().requestDisallowInterceptTouchEvent(action!=android.view.MotionEvent.ACTION_UP);
                pointer(action,Math.max(0,Math.min(853,(int)(854*event.getX()/getWidth()))),
                               Math.max(0,Math.min(479,(int)(480*event.getY()/getHeight()))));
                return true;
            }
        };
        output.getHolder().addCallback(this);
        output.getHolder().setFixedSize(854,480);
        start.setEnabled(false);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
        size.gravity=android.view.Gravity.CENTER_HORIZONTAL;
        panel.addView(output,1,size);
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
