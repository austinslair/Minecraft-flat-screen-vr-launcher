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
        super.onCreate(state);
        if(id!=null && session==null) finish();
    }
    private SurfaceView output;
    private String version="1.21.11";
    private android.widget.Button versions;
    @Override protected String storage(){
        return "1.21.11".equals(version)?"voxyclient":"voxyclient-"+version;
    }
    private void addProfiles(LinearLayout actions){
        java.util.List<String> profiles=new java.util.ArrayList<>();
        profiles.add("1.21.11");
        for(String candidate:new String[]{"1.21.10","1.21.8"}){
            try(java.io.InputStream stream=getAssets().open("voxyclient/"+candidate+"/bootstrap.jar")){
                profiles.add(candidate);
            }catch(java.io.IOException missing){ /* Only packaged versions are selectable. */ }
        }
        if(profiles.size()==1) return;
        String requested=getIntent().getStringExtra("voxyVersion");
        if(profiles.contains(requested)) version=requested;
        versions=new android.widget.Button(this);
        versions.setText("Fabric "+version);
        status.setText(description());
        versions.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
            .setTitle("Voxy GLES • Fabric demo • Separate saves")
            .setSingleChoiceItems(profiles.toArray(new String[0]),profiles.indexOf(version),(dialog,index)->{
                if(!running){
                    version=profiles.get(index);
                    versions.setText("Fabric "+version);
                    status.setText(description());
                }
                dialog.dismiss();
            }).show());
        actions.addView(versions,new LinearLayout.LayoutParams(0,-2,1));
    }
    private boolean running,immersive;
    private android.widget.ScrollView overlay;
    private android.widget.TextView loading;

    @Override protected void showPanel(LinearLayout panel){
        // Keep a single surface attached throughout startup, play and OpenXR return.
        android.widget.FrameLayout root=new android.widget.FrameLayout(this);
        root.setBackgroundColor(android.graphics.Color.BLACK);
        root.addView(output,new android.widget.FrameLayout.LayoutParams(-1,-1,android.view.Gravity.CENTER));
        loading=new android.widget.TextView(this);
        loading.setGravity(android.view.Gravity.CENTER);
        loading.setTextColor(android.graphics.Color.WHITE);
        loading.setTextSize(17);
        loading.setText("Starting Minecraft…");
        root.addView(loading,new android.widget.FrameLayout.LayoutParams(-1,-2,android.view.Gravity.CENTER));
        overlay=new android.widget.ScrollView(this);
        overlay.addView(panel);
        overlay.setVisibility(autoPlay?android.view.View.GONE:android.view.View.VISIBLE);
        loading.setVisibility(autoPlay?android.view.View.VISIBLE:android.view.View.GONE);
        root.addView(overlay,new android.widget.FrameLayout.LayoutParams(-1,-2,android.view.Gravity.CENTER));
        setContentView(root);
    }

    @Override public void onBackPressed(){
        if(!running || immersive){super.onBackPressed();return;}
        new android.app.AlertDialog.Builder(this)
            .setItems(new String[]{"Resume","Enter Vivecraft","VR Controls","Close Minecraft"},
                (dialog,which)->{
                    if(which==1) launchVr();
                    else if(which==2) showControls();
                    else if(which==3) finish();
                }).show();
    }

    private void showFailure(){
        loading.setVisibility(android.view.View.GONE);
        overlay.setVisibility(android.view.View.VISIBLE);
    }

    private android.widget.Button vr;
    @Override protected void runtimeStopped(){
        running=false;
        immersive=false;
        showFailure();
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
        if(loading.getVisibility()==android.view.View.VISIBLE){
            if(step.startsWith("Setup ") || step.startsWith("Loading Minecraft resources") ||
               step.contains("Terrain rendering started")) loading.setVisibility(android.view.View.GONE);
            else loading.setText(step);
        }
        if("OpenXR unavailable in this build".equals(step) || "Could not detach preview for VR".equals(step))
            android.widget.Toast.makeText(this,step,android.widget.Toast.LENGTH_LONG).show();
        if(step.startsWith("Setup ") || step.contains("Terrain rendering started") || step.equals("Ready for OpenXR"))
            reportStage(step);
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
                android.widget.Toast.makeText(this,status.getText(),android.widget.Toast.LENGTH_LONG).show();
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
            reportStage("OpenXR returned with result "+result);
            immersive=false;
            vr.setEnabled(true);
            status.setText(result==2?"Vivecraft could not load the native OpenXR bridge.":result==1?"OpenXR stopped. Check VoxyStereo in the device log.":"Returned from OpenXR  ·  Minecraft "+version);
            if(result==1 || result==2) android.widget.Toast.makeText(this,status.getText(),android.widget.Toast.LENGTH_LONG).show();
            restoreDisplay(output.getHolder().getSurface());
        }
    }
    @Override protected boolean client(){return true;}
    @Override protected String title(){return "VoxyQuest   /   Voxy GLES";}
    @Override protected String description(){return session!=null?"Fabric "+version+" · Preparing your instance":"Minecraft Java "+version+" demo in private storage. Tap menus or use a keyboard. First launch downloads game files, Fabric and Vivecraft 1.3.19.";}
    @Override protected void preview(){}
    @Override protected void preparePanel(LinearLayout panel){
        output=new SurfaceView(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int width=Math.min(MeasureSpec.getSize(widthSpec),MeasureSpec.getSize(heightSpec)*854/480);
                setMeasuredDimension(Math.max(1,width),Math.max(1,width*480/854));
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
        output.setContentDescription("Minecraft desktop");
        output.getHolder().addCallback(this);
        output.getHolder().setFixedSize(854,480);
        start.setEnabled(false);
        // This is an explicit, private activity. A package-manager query or
        // optional headtracking feature is not a reliable OpenXR capability test.
        LinearLayout actions=new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        panel.removeView(start);
        panel.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        actions.addView(start,new LinearLayout.LayoutParams(0,-2,1));
        if(session==null) addProfiles(actions); else start.setText("Starting Minecraft…");
        vr=new android.widget.Button(this);
        vr.setText("Enter Vivecraft");
        vr.setVisibility(android.view.View.GONE);
        vr.setOnClickListener(view->launchVr());
        actions.addView(vr,new LinearLayout.LayoutParams(0,-2,1));
        android.widget.Button controls=new android.widget.Button(this);
        controls.setText("VR Controls");
        controls.setOnClickListener(view->showControls());
        actions.addView(controls,new LinearLayout.LayoutParams(0,-2,1));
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
        overlay.setVisibility(android.view.View.GONE);
        loading.setVisibility(android.view.View.VISIBLE);
        request.getData().putString("voxyVersion",version);
        if(session!=null){
            request.getData().putStringArray("instanceSession",session);
            session=null;
        }
        if(versions!=null) versions.setVisibility(android.view.View.GONE);
        vr.setVisibility(android.view.View.VISIBLE);
        request.getData().putParcelable("output",output.getHolder().getSurface());
        start.setText(getIntent().hasExtra("launchId")?"Close Minecraft":"Close preview");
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
        if(running && !immersive && event.getKeyCode()==android.view.KeyEvent.KEYCODE_MENU){
            if(event.getAction()==android.view.KeyEvent.ACTION_UP && !event.isCanceled()) onBackPressed();
            return true;
        }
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
    @Override public void surfaceCreated(SurfaceHolder holder){if(!running){
        start.setEnabled(true);
        if(autoPlay){autoPlay=false;start.performClick();}
    }else if(!immersive) restoreDisplay(holder.getSurface());}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder holder){if(running && !immersive && !isFinishing()) suspendDisplay();}
}
