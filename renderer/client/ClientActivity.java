package dev.voxyquest.runtime;

import android.os.Message;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.LinearLayout;

/** Desktop Minecraft window and Vivecraft handoff. The private service exits when this view is closed. */
public final class ClientActivity extends RuntimeSetup implements SurfaceHolder.Callback {
    // The launcher and this non-exported Activity share a process. Only a
    // single-use opaque ID crosses ActivityManager. Never persist credentials.
    private static String ticket;
    private static String[] pending;
    private String[] session;
    private boolean autoVr,autoPlay;
    public static synchronized void play(android.app.Activity host,String[] data,boolean vr){
        String id=java.util.UUID.randomUUID().toString();
        ticket=id;
        pending=data;
        try{
            host.startActivity(new android.content.Intent(host,ClientActivity.class)
                .putExtra("launchId",id).putExtra("immersive",vr));
            new android.os.Handler(host.getMainLooper()).postDelayed(()->consume(id),30000);
        }catch(RuntimeException failure){consume(id);throw failure;}
    }
    static void demo(android.app.Activity host,String version,boolean vr){
        host.startActivity(new android.content.Intent(host,ClientActivity.class)
            .putExtra("demoVersion",version).putExtra("immersive",vr));
    }
    private static synchronized String[] consume(String id){
        if(!id.equals(ticket)) return null;
        String[] data=pending;
        pending=null;ticket=null;
        return data;
    }
    @Override public void onCreate(android.os.Bundle state){
        String id=getIntent().getStringExtra("launchId");
        if(id!=null){
            session=consume(id);
            if(session!=null){
                instanceDirectory=new java.io.File(session[0]).toPath();
                version=session[1];
                autoPlay=true;
                autoVr=getIntent().getBooleanExtra("immersive",false);
            }
        }
        if(id==null && getIntent().hasExtra("demoVersion")){
            version=getIntent().getStringExtra("demoVersion");
            autoPlay=true;
            autoVr=getIntent().getBooleanExtra("immersive",false);
        }
        autoVr&=Mods.flies(version);
        super.onCreate(state);
        if(id!=null && session==null) finish();
    }
    // How long this instance was played. Time asleep does not count.
    private long since;
    private final android.os.Handler clock=new android.os.Handler(android.os.Looper.getMainLooper());
    private void count(){
        long now=android.os.SystemClock.uptimeMillis();
        if(since>0 && running && instanceDirectory!=null){
            String key="time."+instanceDirectory.getFileName();
            android.content.SharedPreferences prefs=getSharedPreferences("home",0);
            prefs.edit().putLong(key,prefs.getLong(key,0)+now-since).apply();
        }
        since=now;
        clock.removeCallbacksAndMessages(null);
        clock.postDelayed(this::count,60000);
    }
    @Override public void onDestroy(){
        count();
        clock.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
    private SurfaceView output;
    private String version="1.21.11";
    @Override protected String storage(){
        return storage(version);
    }
    /** The folder with the files of a Minecraft version and loader. See Mods.LOADERS. */
    static String storage(String target){return target.equals("1.21.11")?"voxyclient":"voxyclient-"+target;}
    private String title(){return "Minecraft "+Mods.minecraft(version)+(Mods.loader(version).equals("fabric")?"":" with "+Mods.loaderName(version));}
    private boolean running,immersive;
    private android.widget.ScrollView overlay;
    private android.widget.TextView loading;
    private LinearLayout cover;

    @Override protected void showPanel(LinearLayout panel){
        // Keep a single surface attached throughout startup, play and OpenXR return.
        android.widget.FrameLayout root=new android.widget.FrameLayout(this);
        root.setBackgroundColor(android.graphics.Color.BLACK);
        root.addView(output,new android.widget.FrameLayout.LayoutParams(-1,-1));
        arrow=new Arrow(this);
        arrow.setVisibility(android.view.View.GONE);
        int size=(int)(30*getResources().getDisplayMetrics().density);
        root.addView(arrow,new android.widget.FrameLayout.LayoutParams(size,size));
        cover=Ui.column(this);
        cover.setGravity(android.view.Gravity.CENTER);
        cover.setBackgroundColor(Ui.BASE);
        Ui.add(cover,new Ui.Block(this,Home.block(Mods.minecraft(version))),88,88,0,0,0,0,18);
        Ui.add(cover,Ui.text(this,title(),22,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,6);
        loading=Ui.add(cover,Ui.text(this,"Starting…",14.5f,Ui.TEXT,false),Ui.WRAP,Ui.WRAP,0,16,0,16,18);
        loading.setGravity(android.view.Gravity.CENTER);
        android.widget.ProgressBar bar=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        Ui.add(cover,bar,240,8,0,0,0,0,0);
        root.addView(cover,new android.widget.FrameLayout.LayoutParams(-1,-1));
        overlay=new android.widget.ScrollView(this);
        overlay.addView(panel);
        overlay.setVisibility(autoPlay?android.view.View.GONE:android.view.View.VISIBLE);
        cover.setVisibility(autoPlay?android.view.View.VISIBLE:android.view.View.GONE);
        root.addView(overlay,new android.widget.FrameLayout.LayoutParams(-1,-2,android.view.Gravity.CENTER));
        setContentView(root);
    }

    @Override public void onBackPressed(){
        if(!running || immersive){super.onBackPressed();return;}
        output.releasePointerCapture();
        Ui.sheet(this,title(),(box,d)->{
            Ui.add(box,Ui.button(this,"play","Resume",Ui.ACCENT,Ui.ACCENT_INK,d::dismiss),Ui.FILL,46,0,0,0,0,10);
            if(Mods.flies(version)) Ui.add(box,Ui.button(this,"vr","Switch to VR",Ui.RAISED,Ui.BRIGHT,()->{d.dismiss();launchVr();}),Ui.FILL,46,0,0,0,0,10);
            if(Mods.flies(version)) Ui.add(box,Ui.button(this,"settings","VR controls",Ui.RAISED,Ui.BRIGHT,()->{d.dismiss();showControls();}),Ui.FILL,46,0,0,0,0,10);
            Ui.add(box,Ui.button(this,null,"Close Minecraft",0,Ui.RED,()->{d.dismiss();finish();}),Ui.FILL,46,0,0,0,0,0);
        });
    }

    private void showFailure(){
        cover.setVisibility(android.view.View.GONE);
        overlay.setVisibility(android.view.View.VISIBLE);
    }

    @Override protected void runtimeStopped(){
        count();
        running=false;
        immersive=false;
        showFailure();
    }
    private void launchVr(){
        if(!running || immersive || !Mods.flies(version)) return;
        immersive=true;
        status.setText("Preparing Vivecraft 1.3.19…");
        requestImmersive();
    }
    @Override protected void progressChanged(String step){
        if(step.startsWith("Loading Minecraft resources") || step.startsWith("Setup ")) sendSize();
        if(cover.getVisibility()==android.view.View.VISIBLE){
            if(step.startsWith("Setup ") || step.startsWith("Loading Minecraft resources") ||
               step.contains("Terrain rendering started")) cover.setVisibility(android.view.View.GONE);
            else loading.setText(step);
        }
        if("OpenXR unavailable in this build".equals(step) || "Could not switch to VR".equals(step))
            android.widget.Toast.makeText(this,step,android.widget.Toast.LENGTH_LONG).show();
        if(step.startsWith("Setup ") || step.contains("Terrain rendering started") || step.equals("Ready for OpenXR"))
            reportStage(step);
        if(step.contains("Terrain rendering started")){ // No window can show more frames than this.
            android.view.Display display=getWindowManager().getDefaultDisplay();
            StringBuilder rates=new StringBuilder("Display shows "+Math.round(display.getRefreshRate())+" frames a second. It can do");
            for(android.view.Display.Mode mode:display.getSupportedModes()) rates.append(' ').append(Math.round(mode.getRefreshRate()));
            reportStage(rates.toString());
        }
        if(autoVr && step.startsWith("Setup ")){
            autoVr=false;
            launchVr();
            return;
        }
        if("Vivecraft requested OpenXR".equals(step)){
            android.util.Log.i("VoxyWindow","Vivecraft settings requested immersive activity");
            launchVr();
            return;
        }
        if("OpenXR unavailable in this build".equals(step)){
            immersive=false;
            return;
        }
        if("Ready for OpenXR".equals(step) && immersive){
            try{
                startActivityForResult(new android.content.Intent(this,Immersive.class)
                    .setAction(android.content.Intent.ACTION_MAIN)
                    .addCategory("com.oculus.intent.category.VR"),83);
            }catch(RuntimeException e){
                immersive=false;
                restoreDisplay(output.getHolder().getSurface());
                status.setText("Could not open VR: "+e.getMessage());
                android.widget.Toast.makeText(this,status.getText(),android.widget.Toast.LENGTH_LONG).show();
            }
        }
        if("Could not switch to VR".equals(step)){
            immersive=false;
            restoreDisplay(output.getHolder().getSurface());
        }

    }
    // This activity lives with ART's runtime service so its VM and Activity
    // reference can be given directly to the Android OpenXR loader.
    public static final class Immersive extends android.app.Activity {
        private native void enter();
        private native void leave();
        private boolean entered;
        /** While VR is on. A window that opens from here is seen in front of it. */
        static volatile Immersive shown;
        @Override public void onCreate(android.os.Bundle state){
            super.onCreate(state);
            shown=this;
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            // Loads the headset runtime again on this Android thread if an earlier VR
            // session unloaded it. The game thread may not be able to.
            try{ // The player's choice, see session.h. This is not the launcher's process.
                android.system.Os.setenv("VOXY_VR_LINES",String.valueOf(getSharedPreferences("home",MODE_MULTI_PROCESS).getInt("vrLines",0)),true);
                android.system.Os.setenv("VOXY_VR_RATE",String.valueOf(getSharedPreferences("home",MODE_MULTI_PROCESS).getInt("rate",120)),true);
            }catch(android.system.ErrnoException | RuntimeException usual){}
            try{XrProbe.startLoader(getApplicationContext());enter();entered=true;}catch(UnsatisfiedLinkError missing){setResult(2);finish();}
        }
        @Override public void onWindowFocusChanged(boolean focused){
            super.onWindowFocusChanged(focused);
            if(focused) RuntimeService.remember(RuntimeService.clipboard(this));
        }
        @Override protected void onDestroy(){
            if(shown==this) shown=null;
            if(entered) leave();
            super.onDestroy();
            new Thread(()->XrProbe.capture("Loader messages after leaving VR"),"openxr-log").start();
        }
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request==83 && running){
            reportStage("OpenXR returned with result "+result);
            immersive=false;
            status.setText(result==2?"Vivecraft could not load the native OpenXR bridge.":result==1?"OpenXR stopped. Check VoxyStereo in the device log.":"Returned from OpenXR  ·  Minecraft "+version);
            if(result==1 || result==2) android.widget.Toast.makeText(this,status.getText(),android.widget.Toast.LENGTH_LONG).show();
            restoreDisplay(output.getHolder().getSurface());
            fitWindow(output.getWidth(),output.getHeight());
        }
    }
    @Override protected String description(){return "Preparing "+title();}
    @Override protected void preparePanel(LinearLayout panel){
        output=new SurfaceView(this){
            private int scaled(float at,int size,int limit){
                return Math.max(0,Math.min(limit-1,(int)(limit*at/Math.max(1,size))));
            }
            private void send(int action,android.view.MotionEvent event){
                pointer(action,scaled(event.getX(),getWidth(),gameWidth),scaled(event.getY(),getHeight(),gameHeight));
            }
            @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
                super.onSizeChanged(w,h,oldW,oldH);
                // Changing the surface inside a layout pass is not allowed.
                post(()->fitWindow(w,h));
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event){
                if(!running) return false;
                int action=event.getActionMasked();
                if(action==android.view.MotionEvent.ACTION_DOWN && locked) lockPointer();
                if(action==android.view.MotionEvent.ACTION_CANCEL) action=android.view.MotionEvent.ACTION_UP;
                if(action>2) return true;
                getParent().requestDisallowInterceptTouchEvent(action!=android.view.MotionEvent.ACTION_UP);
                if(event.isFromSource(android.view.InputDevice.SOURCE_MOUSE) || hovering){
                    send(2,event);
                    int state=action==android.view.MotionEvent.ACTION_UP?0:event.getButtonState()&MOUSE;
                    // Some pointers report a press without naming a button.
                    if(state==0 && action==android.view.MotionEvent.ACTION_DOWN) state=1;
                    if(state==0 && action==android.view.MotionEvent.ACTION_MOVE) state=mouseButtons;
                    mouse(state);
                }else send(action,event);
                return true;
            }
            // Controller rays hover too, without calling themselves a mouse.
            @Override public boolean onHoverEvent(android.view.MotionEvent event){
                if(!running) return super.onHoverEvent(event);
                int action=event.getActionMasked();
                // Android also ends hovering just before a press.
                boolean inside=action!=android.view.MotionEvent.ACTION_HOVER_EXIT ||
                    (event.getX()>0 && event.getY()>0 && event.getX()<getWidth()-1 && event.getY()<getHeight()-1);
                if(inside!=hovering){hovering=inside;pointerState();}
                // While the game has the mouse, a hand or controller resting on the window must not pull the cursor away.
                if(inside && !output.hasPointerCapture()) send(2,event);
                return true;
            }
            @Override public boolean onCapturedPointerEvent(android.view.MotionEvent event){
                if(!running) return false;
                int action=event.getActionMasked();
                if(action==android.view.MotionEvent.ACTION_SCROLL) return onGenericMotionEvent(event);
                // Android repeats the last movement in the events about a button, next to the one that
                // moves. Counted again, a click pushed the cursor off what it was meant for.
                if(action==android.view.MotionEvent.ACTION_BUTTON_PRESS || action==android.view.MotionEvent.ACTION_BUTTON_RELEASE){
                    if(output.hasPointerCapture()) mouse(event.getButtonState()&MOUSE);
                    return true;
                }
                float dx=event.getX(),dy=event.getY();
                for(int i=0;i<event.getHistorySize();i++){dx+=event.getHistoricalX(i);dy+=event.getHistoricalY(i);}
                if(event.isFromSource(android.view.InputDevice.SOURCE_TOUCHPAD)){
                    // Touchpads report positions, not movement.
                    float x=event.getX(),y=event.getY();
                    boolean moving=action==android.view.MotionEvent.ACTION_MOVE;
                    dx=moving?x-padX:0;dy=moving?y-padY:0;
                    padX=x;padY=y;
                }
                // Keep the fraction so slow movement is not lost.
                restX+=dx;restY+=dy;
                int mx=Math.max(-2047,Math.min(2047,(int)restX)),my=Math.max(-2047,Math.min(2047,(int)restY));
                restX-=mx;restY-=my;
                if(free) moveFree(dx,dy);
                else if(mx!=0 || my!=0) pointer(11,mx+2048,my+2048);
                if(output.hasPointerCapture()) mouse(event.getButtonState()&MOUSE);
                return true;
            }
            @Override public void onPointerCaptureChange(boolean captured){
                super.onPointerCaptureChange(captured);
                // A menu may have opened before Android was done with handing over the mouse.
                free(captured && !locked);
                pointerState();
                if(!captured) mouse(0);
            }
            @Override public boolean onGenericMotionEvent(android.view.MotionEvent event){
                if(!running || event.getActionMasked()!=android.view.MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(event);
                pointer(9,wheel(event.getAxisValue(android.view.MotionEvent.AXIS_HSCROLL)),
                          wheel(event.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)));
                return true;
            }
        };
        output.setContentDescription("Minecraft desktop");
        output.setFocusable(true);
        output.setFocusableInTouchMode(true);
        output.setDefaultFocusHighlightEnabled(false);
        output.getHolder().addCallback(this);
        output.getHolder().setFixedSize(gameWidth,gameHeight);
        start.setEnabled(false);
        fastDisplay();
    }
    // A window otherwise stays at the display's usual rate, and VSync holds the game to it.
    private void fastDisplay(){
        android.view.Display display=getWindowManager().getDefaultDisplay();
        android.view.Display.Mode now=display.getMode(),best=now;
        for(android.view.Display.Mode mode:display.getSupportedModes()){
            if(mode.getPhysicalWidth()==now.getPhysicalWidth() && mode.getPhysicalHeight()==now.getPhysicalHeight()
                && mode.getRefreshRate()>best.getRefreshRate() && mode.getRefreshRate()<121) best=mode;
        }
        android.util.Log.i("VoxyWindow","Display "+now.getRefreshRate()+" Hz, best "+best.getRefreshRate()+" Hz");
        if(best==now) return;
        android.view.WindowManager.LayoutParams wanted=getWindow().getAttributes();
        wanted.preferredDisplayModeId=best.getModeId();
        getWindow().setAttributes(wanted);
    }
    // The game always has the shape of the window, so there are no borders.
    // Minecraft doubles its interface at 640x480, so no shape goes below that. The graphics chip
    // draws two pictures of 1374x1440 for VR, so a single one of 1200 lines is easy for it.
    // Its menus grow in steps of 240 lines, so every choice is a multiple of that.
    private int gameWidth=854,gameHeight=480;
    private void fitWindow(int w,int h){
        if(w<1 || h<1 || immersive) return;
        int lines=getSharedPreferences("home",MODE_PRIVATE).getInt("lines",1200);
        if(lines<720) lines=lines==0?1200:720; // From before there were more.
        double scale=Math.max(lines/(double)h,lines*4/3.0/w);
        scale=Math.min(scale,Math.sqrt(4.2e6/w/h)); // As much as VR, for a window of an odd shape.
        scale=Math.min(scale,Math.min(4095.0/w,4095.0/h)); // An event holds 12 bits.
        // Round up. One missing line would halve the size of every menu.
        gameWidth=Math.min(4095,(int)Math.ceil(w*scale-1e-6));
        gameHeight=Math.min(4095,(int)Math.ceil(h*scale-1e-6));
        output.getHolder().setFixedSize(gameWidth,gameHeight);
        sendSize();
    }
    private void sendSize(){if(running && !immersive) pointer(10,gameWidth,gameHeight);}
    private boolean locked,hovering;
    private float padX,padY,restX,restY;
    private void pointerState(){
        pointer(12,(output.hasPointerCapture()?1:0)|(hovering?2:0),0);
    }
    private void lockPointer(){
        if(!locked || immersive || !hasWindowFocus()) return;
        output.requestFocus();
        if(!output.hasPointerCapture()) output.requestPointerCapture();
    }
    @Override protected void mouseLocked(boolean lock){
        locked=lock;
        android.util.Log.i("VoxyWindow","Mouse lock "+lock);
        free(!lock && output.hasPointerCapture());
        if(!lock) return;
        if(output.hasPointerCapture()) pointerState();else lockPointer();
    }
    // Android cannot move its own pointer, so after looking around it came back wherever it had
    // been. Menus keep the mouse instead and move this cursor, which starts in the middle.
    private boolean free;
    private float freeX,freeY,pushed;
    private android.view.View arrow;
    private void free(boolean on){
        free=on;
        if(arrow!=null) arrow.setVisibility(on?android.view.View.VISIBLE:android.view.View.GONE);
        if(!on) return;
        freeX=output.getWidth()/2f;freeY=output.getHeight()/2f;pushed=0;
        moveFree(0,0);
        android.util.Log.i("VoxyWindow","Menu cursor in the middle");
    }
    private void moveFree(float dx,float dy){
        float speed=getResources().getDisplayMetrics().density;
        float x=freeX+dx*speed,y=freeY+dy*speed;
        freeX=Math.max(0,Math.min(output.getWidth()-1,x));
        freeY=Math.max(0,Math.min(output.getHeight()-1,y));
        // Pushing on against the border hands the mouse back, for other windows.
        float over=Math.abs(x-freeX)+Math.abs(y-freeY);
        if(over>0) pushed+=over;else if(dx!=0 || dy!=0) pushed=0;
        if(pushed>500*speed){output.releasePointerCapture();return;}
        // Its tip is a little inside of its picture.
        arrow.setTranslationX(output.getX()+freeX-Arrow.TIP*speed);
        arrow.setTranslationY(output.getY()+freeY-Arrow.TIP*speed);
        pointer(2,(int)(gameWidth*freeX/Math.max(1,output.getWidth())),(int)(gameHeight*freeY/Math.max(1,output.getHeight())));
    }
    private static final class Arrow extends android.view.View {
        static final float TIP=1.3f;
        private final android.graphics.Path shape=new android.graphics.Path();
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        Arrow(android.content.Context context){
            super(context);
            float s=context.getResources().getDisplayMetrics().density*TIP;
            float[] at={0,0, 0,16, 4,12.5f, 6.5f,18, 9,17, 6.5f,11.5f, 11.5f,11.5f};
            shape.moveTo(s,s);
            for(int i=2;i<at.length;i+=2) shape.lineTo(s+at[i]*s,s+at[i+1]*s);
            shape.close();
            paint.setStrokeWidth(1.4f*s);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        @Override protected void onDraw(android.graphics.Canvas canvas){
            paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setColor(0xff000000);
            canvas.drawPath(shape,paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(0xffffffff);
            canvas.drawPath(shape,paint);
        }
    }
    // Android and GLFW share the order left, right, middle.
    private int mouseButtons;
    private static final int MOUSE=31; // And back and forward.
    private void mouse(int state){
        for(int i=0;i<5;i++){
            int bit=1<<i;
            if((state&bit)!=(mouseButtons&bit)) pointer((state&bit)!=0?7:8,i,0);
        }
        mouseButtons=state;
    }
    private static int wheel(float steps){
        return 2048+Math.max(-2047,Math.min(2047,Math.round(steps*120)));
    }
    // Wire IDs match TouchInput and LiveSession. Save one complete permutation
    // so moving a binding never loses the action on its previous button.
    private static final int[] DEFAULTS={15,5,8,6,1,2,9,10,7,4,3};
    private static final String[] KEYS={
        "vivecraft.key.ingameMenuButton",
        "key.jump",
        "key.inventory",
        "vivecraft.key.radialMenu",
        "key.attack",
        "key.use",
        "key.sneak",
        "key.sprint",
        "vivecraft.key.teleport",
        "vivecraft.key.hotbarPrev",
        "vivecraft.key.hotbarNext"};
    private static final String[] LABELS={
        "Pause / back",
        "Jump",
        "Inventory",
        "Radial menu",
        "Attack / mine",
        "Use / place",
        "Toggle sneak",
        "Sprint",
        "Teleport",
        "Previous slot",
        "Next slot"};
    private static final String[] BUTTONS={"","Right trigger","Left trigger","Right grip","Left grip",
        "A","B","X","Y","Right stick click","Left stick click","","","","","☰  Menu"};
    private void showControls(){
        android.util.AtomicFile file=new android.util.AtomicFile(
            new java.io.File(getDir(storage(),MODE_PRIVATE),"touch.properties"));
        java.util.Properties saved=new java.util.Properties();
        int[] assigned=DEFAULTS.clone();
        try(java.io.InputStream input=file.openRead()){
            saved.load(input);
            boolean[] taken=new boolean[BUTTONS.length];
            for(int i=0;i<assigned.length;i++){
                int id=Integer.parseInt(saved.getProperty(KEYS[i],String.valueOf(DEFAULTS[i])));
                if(id<1 || id>=taken.length || BUTTONS[id].isEmpty() || taken[id])
                    throw new IllegalArgumentException();
                taken[id]=true;
                assigned[i]=id;
            }
        }catch(java.io.IOException | IllegalArgumentException invalid){
            System.arraycopy(DEFAULTS,0,assigned,0,DEFAULTS.length);
            saved.clear();
        }
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(18*getResources().getDisplayMetrics().density);
        list.setPadding(pad,0,pad,pad);
        scroll.addView(list);
        android.widget.TextView tip=new android.widget.TextView(this);
        tip.setText("Tap an action to swap buttons. Changes apply the next time you enter VR. Menu clicks and climbing use Vivecraft’s bindings.");
        list.addView(tip);
        android.widget.CheckBox original=new android.widget.CheckBox(this);
        original.setText("Use original PC Vivecraft bindings");
        original.setChecked(Boolean.parseBoolean(saved.getProperty("original")));
        list.addView(original);
        LinearLayout editor=new LinearLayout(this);
        editor.setOrientation(LinearLayout.VERTICAL);
        list.addView(editor);
        android.widget.CheckBox sticks=new android.widget.CheckBox(this);
        sticks.setChecked(Boolean.parseBoolean(saved.getProperty("swapSticks")));
        editor.addView(sticks);
        android.widget.Button[] rows=new android.widget.Button[assigned.length];
        Runnable refresh=()->{
            editor.setVisibility(original.isChecked()?android.view.View.GONE:android.view.View.VISIBLE);
            sticks.setText(sticks.isChecked()?"Swap sticks · Move right, turn left":"Swap sticks · Move left, turn right");
            for(int i=0;i<rows.length;i++) rows[i].setText(LABELS[i]+"   ·   "+BUTTONS[assigned[i]]);
        };
        for(int i=0;i<rows.length;i++){
            final int row=i;
            rows[i]=new android.widget.Button(this);
            rows[i].setAllCaps(false);
            editor.addView(rows[i]);
            rows[i].setOnClickListener(view->{
                String[] options=new String[assigned.length];
                for(int j=0;j<options.length;j++) options[j]=BUTTONS[assigned[j]]+"   ·   "+LABELS[j];
                new android.app.AlertDialog.Builder(this).setTitle("Swap "+LABELS[row])
                    .setItems(options,(dialog,other)->{
                        int old=assigned[row];assigned[row]=assigned[other];assigned[other]=old;
                        refresh.run();
                    }).setNegativeButton("Cancel",null).show();
            });
        }
        original.setOnCheckedChangeListener((view,on)->refresh.run());
        sticks.setOnCheckedChangeListener((view,on)->refresh.run());
        refresh.run();
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
            .setTitle("VR Controls").setView(scroll).setNegativeButton("Cancel",null)
            .setNeutralButton("Reset",null).setPositiveButton("Save",null).show();
        dialog.getButton(-3).setOnClickListener(view->{
            System.arraycopy(DEFAULTS,0,assigned,0,DEFAULTS.length);
            sticks.setChecked(false);original.setChecked(false);refresh.run();
        });
        dialog.getButton(-1).setOnClickListener(view->{
            java.util.Properties config=new java.util.Properties();
            for(int i=0;i<assigned.length;i++) config.setProperty(KEYS[i],String.valueOf(assigned[i]));
            config.setProperty("original",String.valueOf(original.isChecked()));
            config.setProperty("swapSticks",String.valueOf(sticks.isChecked()));
            java.io.FileOutputStream stream=null;
            try{
                stream=file.startWrite();
                config.store(stream,"VoxyQuest Touch controls");
                file.finishWrite(stream);
                dialog.dismiss();
            }catch(java.io.IOException error){
                if(stream!=null) file.failWrite(stream);
                android.widget.Toast.makeText(this,"Could not save VR controls",android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }
    @Override protected void configure(Message request){
        beginReport(version,autoVr);
        running=true;
        since=0;
        count();
        overlay.setVisibility(android.view.View.GONE);
        cover.setVisibility(android.view.View.VISIBLE);
        request.getData().putString("voxyVersion",version);
        request.getData().putBoolean("window",!autoVr); // See host.cpp.
        if(session!=null){
            request.getData().putStringArray("instanceSession",session);
            session=null;
        }
        request.getData().putParcelable("output",output.getHolder().getSurface());
        start.setText("Close Minecraft");
        start.setEnabled(true);
        start.setOnClickListener(view -> finish());
    }
    private int accent;
    private final android.util.SparseBooleanArray held=new android.util.SparseBooleanArray();
    private static int key(int code){
        if(code>=29 && code<=54) return 65+code-29; // A-Z
        if(code>=7 && code<=16) return 48+code-7;   // 0-9
        if(code>=131 && code<=142) return 290+code-131;
        if(code>=144 && code<=153) return 320+code-144; // number pad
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
            case 57:return 342;  // alt
            case 58:return 346;
            case 68:return 96;   // ` - = [ ] \ ; ' , . /
            case 69:return 45;
            case 70:return 61;
            case 71:return 91;
            case 72:return 93;
            case 73:return 92;
            case 74:return 59;
            case 75:return 39;
            case 55:return 44;
            case 56:return 46;
            case 76:return 47;
            case 124:return 260; // insert, delete, home, end, page keys
            case 112:return 261;
            case 122:return 268;
            case 123:return 269;
            case 92:return 266;
            case 93:return 267;
            case 115:return 280; // locks, print and pause
            case 116:return 281;
            case 143:return 282;
            case 120:return 283;
            case 121:return 284;
            case 158:return 330; // number pad . / * - + enter =
            case 154:return 331;
            case 155:return 332;
            case 156:return 333;
            case 157:return 334;
            case 160:return 335;
            case 161:return 336;
            case 117:return 343;
            case 118:return 347;
            default:return -1;
        }
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        if(running && !immersive && event.getKeyCode()==android.view.KeyEvent.KEYCODE_MENU){
            if(event.getAction()==android.view.KeyEvent.ACTION_UP && !event.isCanceled()) onBackPressed();
            return true;
        }
        int code=key(event.getKeyCode());
        int action=event.getAction();
        if(!running || action>1) return super.dispatchKeyEvent(event);
        if(event.getKeyCode()==android.view.KeyEvent.KEYCODE_BACK || event.getKeyCode()==android.view.KeyEvent.KEYCODE_FORWARD){
            // Android adds these keys to the side buttons of a mouse, and sometimes to the right one.
            if(event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) return true;
            // Some keyboards send Back for Escape. Controllers keep their own Back.
            android.view.InputDevice from=event.getDevice();
            if(event.getKeyCode()==android.view.KeyEvent.KEYCODE_BACK && from!=null && !from.isVirtual()
                && from.getKeyboardType()==android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC) code=256;
        }
        // Some keyboards and tools send V without saying that Ctrl is down.
        boolean ctrl=event.isCtrlPressed() || held.get(341) || held.get(345);
        boolean shift=event.isShiftPressed() || held.get(340) || held.get(344);
        // GLFW reports text separately from keys. Accents awaiting a letter are negative.
        int character=action==0 && !ctrl?event.getUnicodeChar():0;
        if(accent!=0 && character>=32){ // Join it to the accent typed before.
            int joined=android.view.KeyCharacterMap.getDeadChar(accent,character);
            if(joined!=0) character=joined;
            accent=0;
        }
        if(character<0){accent=character&android.view.KeyCharacterMap.COMBINING_ACCENT_MASK;character=0;}
        boolean printable=character>=32 && character!=127;
        if(code<0 && !printable) return super.dispatchKeyEvent(event);
        if(code<0){pointer(6,character>>>12,character&4095);return true;}
        int mods=(shift?1:0)|(ctrl?2:0)|(event.isAltPressed()?4:0);
        if(action==0) held.put(code,true); else held.delete(code);
        pointer(action==1?4:event.getRepeatCount()==0?3:5,code,mods);
        if(printable) pointer(6,character>>>12,character&4095);
        return true;
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused && held!=null){
            for(int i=0;i<held.size();i++) pointer(4,held.keyAt(i),0);
            held.clear();
            mouse(0);
        }else if(focused) lockPointer();
    }
    @Override public void surfaceCreated(SurfaceHolder holder){if(!running){
        start.setEnabled(true);
        if(autoPlay){autoPlay=false;start.performClick();}
    }else if(!immersive) restoreDisplay(holder.getSurface());}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder holder){if(running && !immersive && !isFinishing()) suspendDisplay();}
}
