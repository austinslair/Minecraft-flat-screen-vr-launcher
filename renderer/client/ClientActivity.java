package dev.voxyquest.runtime;

import android.os.Message;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.LinearLayout;

/** A live loading preview. The private service exits when this view is closed. */
public final class ClientActivity extends RuntimeSetup implements SurfaceHolder.Callback {
    private SurfaceView output;
    private boolean running,immersive;
    private android.widget.Button vr;
    @Override protected void runtimeStopped(){
        running=false;
        immersive=false;
        vr.setVisibility(android.view.View.GONE);
    }
    private void launchVr(){
        if(!running || immersive) return;
        immersive=true;
        vr.setEnabled(false);
        status.setText("Preparing Vivecraft 1.3.19…");
        requestImmersive();
    }
    @Override protected void progressChanged(String step){
        if("Vivecraft requested OpenXR".equals(step)){
            android.util.Log.i("VoxyWindow","Vivecraft settings requested immersive activity");
            launchVr();
            return;
        }
        if("OpenXR unavailable in this build".equals(step)){
            immersive=false;
            vr.setEnabled(true);
            return;
        }
        if("Ready for OpenXR".equals(step) && immersive){
            try{
                startActivityForResult(new android.content.Intent(this,Immersive.class)
                    .setAction(android.content.Intent.ACTION_MAIN)
                    .addCategory("com.oculus.intent.category.VR"),83);
            }catch(RuntimeException e){
                immersive=false;
                vr.setEnabled(true);
                restoreDisplay(output.getHolder().getSurface());
                status.setText("Could not open VR: "+e.getMessage());
            }
        }
        if("Could not detach preview for VR".equals(step)){
            immersive=false;
            vr.setEnabled(true);
            restoreDisplay(output.getHolder().getSurface());
        }

    }
    // This activity lives with ART's runtime service so its VM and Activity
    // reference can be given directly to the Android OpenXR loader.
    public static final class Immersive extends android.app.Activity {
        private native void enter();
        private native void leave();
        private boolean entered;
        @Override public void onCreate(android.os.Bundle state){
            super.onCreate(state);
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            try{enter();entered=true;}catch(UnsatisfiedLinkError missing){setResult(2);finish();}
        }
        @Override protected void onDestroy(){if(entered) leave();super.onDestroy();}
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request==83 && running){
            immersive=false;
            vr.setEnabled(true);
            status.setText(result==2?"Vivecraft could not load the native OpenXR bridge.":result==1?"OpenXR stopped. Check VoxyStereo in the device log.":"Returned from OpenXR  ·  Minecraft 1.21.11");
            restoreDisplay(output.getHolder().getSurface());
        }
    }
    @Override protected boolean client(){return true;}
    @Override protected String title(){return "VoxyQuest   /   Voxy GLES";}
    @Override protected String description(){return "Minecraft Java 1.21.11 demo in private storage. Tap menus or use a keyboard. First launch downloads game files, Fabric and Vivecraft 1.3.19.";}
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
        // This is an explicit, private activity. A package-manager query or
        // optional headtracking feature is not a reliable OpenXR capability test.
        LinearLayout actions=new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        panel.removeView(start);
        panel.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        actions.addView(start,new LinearLayout.LayoutParams(0,-2,1));
        vr=new android.widget.Button(this);
        vr.setText("Enter Vivecraft");
        vr.setVisibility(android.view.View.GONE);
        vr.setOnClickListener(view->launchVr());
        actions.addView(vr,new LinearLayout.LayoutParams(0,-2,1));
    }
    @Override protected void configure(Message request){
        running=true;
        vr.setVisibility(android.view.View.VISIBLE);
        request.getData().putParcelable("output",output.getHolder().getSurface());
        start.setText("Close preview");
        start.setEnabled(true);
        start.setOnClickListener(view -> finish());
    }
    private final android.util.SparseBooleanArray held=new android.util.SparseBooleanArray();
    private static int key(int code){
        if(code>=29 && code<=54) return 65+code-29; // A-Z
        if(code>=7 && code<=16) return 48+code-7;   // 0-9
        if(code>=131 && code<=142) return 290+code-131;
        switch(code){
            case 62:return 32;  // space
            case 111:return 256;
            case 66:return 257;
            case 61:return 258;
            case 67:return 259;
            case 22:return 262;
            case 21:return 263;
            case 20:return 264;
            case 19:return 265;
            case 59:return 340;
            case 60:return 344;
            case 113:return 341;
            case 114:return 345;
            default:return -1;
        }
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        int code=key(event.getKeyCode());
        int action=event.getAction();
        if(!running || code<0 || action>1) return super.dispatchKeyEvent(event);
        int mods=(event.isShiftPressed()?1:0)|(event.isCtrlPressed()?2:0)|(event.isAltPressed()?4:0);
        if(action==0) held.put(code,true); else held.delete(code);
        pointer(action==1?4:event.getRepeatCount()==0?3:5,code,mods);
        return true;
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused && held!=null){
            for(int i=0;i<held.size();i++) pointer(4,held.keyAt(i),0);
            held.clear();
        }
    }
    @Override public void surfaceCreated(SurfaceHolder holder){if(!running) start.setEnabled(true);else if(!immersive) restoreDisplay(holder.getSurface());}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder holder){if(running && !immersive) finish();}
}
