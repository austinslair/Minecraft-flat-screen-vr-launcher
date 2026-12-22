package dev.voxyquest.runtime;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;

/** Standalone launcher. The Android UI never owns a game GL context. */
public final class Home extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> pending;
    private int generation;
    private Microsoft auth;
    private Microsoft.Player player;
    private SharedPreferences prefs;
    private String version;
    private boolean vr,busy,opening;
    private AlertDialog prompt;
    private static final String[] VERSIONS={"1.21.11","1.21.10","1.21.8"};
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String title,int sp,int color,boolean bold){
        TextView t=new TextView(this);
        t.setText(title);t.setTextSize(sp);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private FrameLayout canvas;
    private int tab;
    
    private static final int INK=0xff123934, GLASS=0xc51a655a, PINE=0xeb103c39,
        LIME=0xc6c9e999, PAPER=0xe2e4f6b9, WHITE=0xfffffdf2;
    private static final String[] TABS={"Library","Manage","Mods","Settings"};
    private float density;
    private boolean wide;
    private int unit(float n){return Math.round(n*density);}
    private GradientDrawable tile(int color,int radius){
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);shape.setCornerRadius(unit(radius));
        return shape;
    }
    private <T extends View> T place(FrameLayout box,T v,int x,int y,int w,int h){
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(unit(w),unit(h));
        lp.leftMargin=unit(x);lp.topMargin=unit(y);box.addView(v,lp);
        return v;
    }
    private FrameLayout panel(FrameLayout box,int x,int y,int w,int h,int color,int r){
        FrameLayout frame=new FrameLayout(this);
        frame.setBackground(tile(color,r));
        return place(box,frame,x,y,w,h);
    }
    private TextView type(FrameLayout box,String name,int x,int y,int w,int h,int size,int color,boolean serif){
        TextView t=new TextView(this);
        t.setText(name);t.setTextColor(color);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,unit(size));
        t.setTypeface(Typeface.create(serif?"serif":"sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);
        t.setSingleLine();t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return place(box,t,x,y,w,h);
    }
    private void action(View v,String name,int color,int radius,Runnable command){
        if(name!=null)v.setContentDescription(name);
        v.setFocusable(true);
        android.content.res.ColorStateList colors=new android.content.res.ColorStateList(
            new int[][]{new int[]{android.R.attr.state_focused},new int[]{android.R.attr.state_hovered},new int[]{}},
            new int[]{0x88ffdd72,0x44ffffff,0x44ffffff});
        GradientDrawable mask=tile(0xffffffff,radius);
        v.setBackground(new RippleDrawable(colors,tile(color,radius),mask));
        v.setOnClickListener(view->command.run());
    }
    private TextView button(FrameLayout box,String text,int x,int y,int w,int h,int size,int bg,int fg,Runnable click){
        TextView t=type(box,text,x,y,w,h,size,fg,false);
        t.setGravity(Gravity.CENTER);
        action(t,null,bg,Math.min(14,h/2),click);
        return t;
    }
    private void notifyUser(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(0xff154f52);
        getWindow().setNavigationBarColor(0xff15392f);
        auth=new Microsoft(this);
        prefs=getSharedPreferences("home",0);
        version=prefs.getString("version",VERSIONS[0]);
        vr=prefs.getBoolean("vr",false);
        FrameLayout root=new FrameLayout(this);
        ImageView background=new ImageView(this);
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        try(InputStream stream=getAssets().open("meadow.webp")){
            background.setImageBitmap(BitmapFactory.decodeStream(stream));
        }catch(IOException missing){background.setBackgroundColor(0xff468886);}
        root.addView(background,new FrameLayout.LayoutParams(-1,-1));
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        canvas=new FrameLayout(this);
        scroll.addView(canvas,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol || b-t!=ob-ot) v.post(this::update);
        });
        setContentView(root);
        if(auth.remembered())connect(true,false);
    }
    private String title(String v){return prefs.getString("label."+v,"Minecraft "+v);}
    private void update(){
        if(canvas==null || canvas.getWidth()==0)return;
        int height=((View)canvas.getParent()).getHeight(),width=canvas.getWidth();
        if(height<=0)return;
        wide=width>=height*1.22f;
        density=wide?Math.min(width/1040f,height/556f):Math.min(width/360f,height/530f);
        density=Math.max(density,getResources().getDisplayMetrics().density*.78f);
        if(wide && width/density<800){wide=false;density=width/360f;}
        if(!wide)density=Math.min(width/360f,Math.max(density,Math.min(height/610f,width/360f)));
        int w=(int)(width/density),h=Math.max(wide?556:610,(int)(height/density));
        canvas.removeAllViews();
        canvas.setMinimumHeight(unit(h));
        int m=wide?18:12,navW=wide?Math.min(536,w-374):w-2*m;
        int deckY=wide?Math.min(h-318,Math.max(222,(int)(h*.438))):Math.max(218,h-418);
        int deckW=w-2*m,deckH=h-deckY-(wide?20:12);
        TextView main=button(canvas,"MAIN MENU",m,wide?22:14,wide?154:126,wide?52:44,
            wide?20:16,GLASS,WHITE,()->{tab=0;update();});
        main.setTypeface(Typeface.SERIF);
        FrameLayout nav=panel(canvas,(w-navW)/2,wide?27:76,navW,wide?48:44,GLASS,24);
        for(int i=0;i<TABS.length;i++){
            final int index=i;
            int tw=(navW-10)/4;
            TextView t=button(nav,TABS[i].toUpperCase(java.util.Locale.ROOT),5+tw*i,4,tw,wide?40:36,
                wide?17:12,tab==i?PINE:0x00000000,WHITE,()->{tab=index;update();});
            t.setTypeface(Typeface.SERIF);
            t.setSelected(tab==i);
        }
        int aw=wide?165:175,ah=wide?130:56;
        FrameLayout account=panel(canvas,w-m-aw,wide?23:8,aw,ah,GLASS,17);
        place(account,new Mark(this,4),wide?13:9,wide?10:11,34,34);
        String user=player==null?"Guest":"@"+player.name;
        type(account,user,wide?14:51,wide?46:5,aw-(wide?24:56),wide?28:21,wide?18:14,WHITE,false);
        String accountLabel=busy?"Cancel sign-in":player!=null?"Sign out":auth.remembered()?"Reconnect":"Add account";
        TextView acct=button(account,busy||player!=null?accountLabel:"＋ "+accountLabel,wide?9:46,wide?80:26,
            aw-(wide?18:51),wide?39:25,wide?16:13,PINE,WHITE,this::accountAction);
        acct.setTypeface(Typeface.SERIF);
        account.setOnClickListener(v->accountAction());
        int ph=wide?68:56,pw=wide?158:134;
        FrameLayout play=panel(canvas,m,deckY-ph-9,pw,ph,GLASS,14);
        FrameLayout inner=panel(play,8,8,pw-16,ph-16,PINE,10);
        place(inner,new Mark(this,5),wide?11:8,wide?12:8,wide?28:23,wide?28:23);
        type(inner,busy?"WAIT":"PLAY",wide?47:36,0,pw-56,ph-16,wide?26:21,WHITE,true);
        action(play,"Play "+version,GLASS,14,()->play(false));
        play.setEnabled(!busy&&!opening);
        FrameLayout deck=panel(canvas,m,deckY,deckW,deckH,0xb3125849,20);
        int pad=wide?15:10;
        int listW=wide?(int)((deckW-3*pad)*.59f):deckW-2*pad;
        int listH=wide?deckH-2*pad:200;
        int rightW=wide?deckW-3*pad-listW:listW;
        int rightH=wide?listH:deckH-listH-3*pad;
        FrameLayout rows=panel(deck,pad,pad,listW,listH,0,0);
        FrameLayout info=panel(deck,wide?listW+2*pad:pad,wide?pad:listH+2*pad,rightW,rightH,LIME,14);
        if(tab==0 || tab==1){
            int gap=wide?9:6,rh=(listH-gap*3)/4;
            for(int i=0;i<3;i++){
                final String v=VERSIONS[i];
                boolean selected=version.equals(v);
                row(rows,i*(rh+gap),listW,rh,title(v),wide?"Fabric  ·  "+v:"Fabric",i,selected,()->{
                    version=v;prefs.edit().putString("version",v).apply();update();
                });
            }
            if(tab==0){
                row(rows,3*(rh+gap),listW,rh,"Play demo","Trial world",3,false,()->play(true));
            }else{
                button(rows,"Rename selected profile",0,3*(rh+gap),listW,rh,wide?18:15,PINE,WHITE,this::rename);
            }
        }else if(tab==2)mods(rows,listW,listH);
        else settings(rows,listW,listH);
        details(info,rightW,rightH);
    }
    private void row(FrameLayout rows,int y,int w,int h,String name,String tag,int icon,boolean selected,Runnable click){
        FrameLayout item=panel(rows,0,y,w,h,0,12);
        action(item,null,selected?PAPER:0xb3c3e591,12,click);
        item.setSelected(selected);
        int s=wide?40:31;
        place(item,new Mark(this,icon),wide?16:9,(h-s)/2,s,s);
        int lead=wide?70:50,tagW=wide?149:106;
        type(item,name,lead,0,w-lead-tagW,h,wide?20:14,INK,true);
        TextView meta=type(item,tag,w-tagW,0,tagW-27,h,wide?14:11,0xff295746,false);
        meta.setGravity(Gravity.CENTER);
        type(item,selected?"●":"›",w-28,0,25,h,selected?16:23,INK,false);
    }
    private void details(FrameLayout box,int w,int h){
        
        int pad=wide?22:14;
        int bh=wide?46:36;
        int base=h-pad-bh;
        int bar=base-bh-(wide?12:7);
        int avail=w-2*pad;
        if(wide){
            type(box,"VOXYQUEST    /    JAVA EDITION",pad,10,avail,34,13,0xff285645,false).setLetterSpacing(.12f);
            type(box,title(version),pad,44,avail,45,28,INK,true);
            type(box,"Fabric "+version+"   ·   Vivecraft 1.3.19",pad,88,avail,30,16,INK,false);
            type(box,tab==1?worldCount()+" saved worlds":tab==2?"Installed components":"Voxy GLES   /   Alpha",
                 pad,116,avail,24,14,0xff305749,false);
        }else{
            type(box,title(version),pad,5,avail,29,19,INK,true);
            type(box,"Fabric "+version+"   ·   Vivecraft 1.3.19",pad,34,avail,20,13,INK,false);
        }
        int half=(avail-6)/2;
        button(box,"Desktop",pad,bar,half,bh,wide?16:14,!vr?PINE:0x88f2ffce,!vr?WHITE:INK,()->selectMode(false));
        button(box,"Vivecraft VR",pad+half+6,bar,avail-half-6,bh,wide?16:14,vr?PINE:0x88f2ffce,vr?WHITE:INK,()->selectMode(true));
        String text=busy?"Cancel sign-in":player==null?"Sign in with Microsoft":tab==1?"Rename profile":"Account  ·  "+player.name;
        button(box,text,pad,base,avail,bh,wide?17:14,PINE,WHITE,()->{
            if(tab==1 && player!=null && !busy)rename();else accountAction();
        });
    }
    private void selectMode(boolean enabled){
        vr=enabled;prefs.edit().putBoolean("vr",enabled).apply();update();
    }
    private File game(){return new File(getFilesDir(),"instances/"+version);}
    private int worldCount(){
        File[] worlds=new File(game(),"saves").listFiles(f->new File(f,"level.dat").isFile());
        return worlds==null?0:worlds.length;
    }
    private void rename(){
        EditText input=new EditText(this);
        input.setSingleLine();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(28)});
        input.setText(title(version));input.selectAll();
        new AlertDialog.Builder(this).setTitle("Rename Fabric "+version).setView(input)
            .setPositiveButton("Save",(d,i)->{
                String name=input.getText().toString().trim();
                prefs.edit().putString("label."+version,name.isEmpty()?null:name).apply();update();
            }).setNegativeButton("Cancel",null).show();
    }
    private void mods(FrameLayout box,int w,int h){
        ScrollView scroll=place(box,new ScrollView(this),0,0,w,h);
        LinearLayout list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
        component(list,"Vivecraft  1.3.19","Official Fabric VR mod for Minecraft "+version+".");
        component(list,"Voxy XR","Connects Vivecraft to the Quest headset and Touch controllers.");
        component(list,"Fabric Loader  0.18.1","Loads compatible mods for this profile.");
        File[] jars=new File(game(),"mods").listFiles(f->f.isFile() && !f.getName().startsWith(".") &&
            f.getName().endsWith(".jar") && !f.getName().equalsIgnoreCase("Vivecraft.jar"));
        if(jars!=null){
            java.util.Arrays.sort(jars);
            for(File jar:jars)component(list,jar.getName(),"Local mod in Fabric "+version+"  ·  "+(jar.length()/1024)+" KB");
        }
    }
    private void component(LinearLayout list,String name,String detail){
        TextView item=label(name,wide?17:14,INK,true);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(unit(15),0,unit(15),0);
        item.setSingleLine();item.setEllipsize(android.text.TextUtils.TruncateAt.END);
        action(item,null,PAPER,12,()->new AlertDialog.Builder(this).setTitle(name).setMessage(detail)
            .setPositiveButton("Done",null).show());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,unit(wide?58:44));
        lp.bottomMargin=unit(6);list.addView(item,lp);
    }
    private void settings(FrameLayout box,int w,int h){
        int gap=wide?9:6,rh=(h-3*gap)/4,size=wide?18:15;
        button(box,"Play mode   ·   "+(vr?"Vivecraft VR":"Desktop"),0,0,w,rh,size,PAPER,INK,()->selectMode(!vr));
        button(box,"Microsoft account",0,rh+gap,w,rh,size,LIME,INK,this::accountAction);
        button(box,"Export log",0,2*(rh+gap),w,rh,size,LIME,INK,this::export);
        button(box,"About VoxyQuest",0,3*(rh+gap),w,rh,size,LIME,INK,()->new AlertDialog.Builder(this)
            .setTitle("VoxyQuest Meadow").setMessage("Voxy GLES  ·  OpenXR  ·  Java 21\n\nUse Menu or Back during desktop play to access VR controls. Each Fabric version has its own worlds and mods.")
            .setPositiveButton("Done",null).show());
    }
    @Override public void onBackPressed(){
        if(tab!=0){tab=0;update();}else super.onBackPressed();
    }
    private static final class Mark extends View {
        final int icon;
        Mark(Context c,int icon){super(c);this.icon=icon;}
        private void polygon(Canvas c,Paint p,int color,float...xy){
            p.setColor(color);
            Path path=new Path();path.moveTo(xy[0],xy[1]);
            for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
            path.close();c.drawPath(path,p);
        }
        @Override protected void onDraw(Canvas c){
            c.scale(getWidth()/32f,getHeight()/32f);
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            if(icon==5){
                polygon(c,p,0xffd5a233,16,0,21,11,32,16,21,21,16,32,11,21,0,16,11,11);
                polygon(c,p,0xffffe189,16,5,19,13,27,16,19,19,16,27,13,19,5,16,13,13);
                p.setColor(0xff6b5222);c.drawCircle(16,16,2,p);return;
            }
            if(icon==4){
                p.setColor(0xffc7dfb4);c.drawCircle(16,16,16,p);
                p.setColor(0xff34594c);c.drawCircle(16,11,6,p);
                c.drawRoundRect(6,19,26,28,5,5,p);return;
            }
            int[] tops={0xff86bf51,0xffefbe62,0xff9cced5,0xffd7c1ed};
            int[] sides={0xff528b47,0xffb98344,0xff5d9da6,0xff9877ae};
            polygon(c,p,0xff785533,2,9,16,16,16,31,2,24);
            polygon(c,p,0xff503e32,16,16,30,9,30,24,16,31);
            polygon(c,p,tops[icon],2,9,16,2,30,9,16,16);
            polygon(c,p,sides[icon],2,9,16,16,16,22,2,15);
            polygon(c,p,sides[icon],16,16,30,9,30,15,16,22);
            polygon(c,p,0x50002831,16,16,30,9,30,15,16,22);
            p.setColor(0x88ffefbf);c.drawRect(7,20,10,23,p);c.drawRect(18,7,21,9,p);
        }
    }
    private void accountAction(){
        if(busy){cancel();return;}
        if(player==null&&!auth.remembered()){connect(false,false);return;}
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(player==null?"Saved account":player.name)
            .setPositiveButton("Sign out",(d,i)->{
                auth.forget();player=null;update();notifyUser("Signed out on this device.");
            }).setNegativeButton("Cancel",null);
        if(player==null)b.setNeutralButton("Reconnect",(d,i)->connect(true,false));
        b.show();
    }
    private void cancel(){
        generation++;
        if(pending!=null)pending.cancel(true);
        busy=false;
        if(prompt!=null)prompt.dismiss();
        update();notifyUser("Sign-in canceled.");
    }
    private void connect(boolean restore,boolean resumePlay){
        if(busy)return;
        int ticket=++generation;
        busy=true;update();
        notifyUser(restore?"Checking your Minecraft account…":"Requesting a Microsoft code…");
        pending=worker.submit(()->{
            try{
                Microsoft.Player result=restore?auth.restore():auth.login((code,address)->runOnUiThread(()->{
                    if(ticket==generation) showCode(code,address);
                }));
                runOnUiThread(()->{
                    if(ticket!=generation)return;
                    if(prompt!=null)prompt.dismiss();
                    player=result;busy=false;update();
                    notifyUser("Signed in as "+player.name+". Game files download on first play.");
                    if(resumePlay)play(false);
                });
            }catch(Exception failure){
                runOnUiThread(()->{
                    if(ticket!=generation)return;
                    if(prompt!=null)prompt.dismiss();
                    busy=false;player=null;update();
                    notifyUser(failure instanceof Microsoft.Problem?failure.getMessage():
                        "Could not connect to the account service. Check your connection and retry.");
                });
            }
        });
    }
    private void showCode(String code,String address){
        TextView t=label("Go to "+address+" and enter\n\n"+code+"\n\nReturn here after signing in.",18,0xfff3fffc,true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20),dp(18),dp(20),dp(18));
        t.setBackgroundColor(0xff154b43);
        prompt=new AlertDialog.Builder(this).setTitle("Microsoft sign-in").setView(t)
            .setNegativeButton("Cancel",(d,i)->cancel()).setNeutralButton("Copy code",null)
            .setPositiveButton("Open browser",null).setOnCancelListener(d->cancel()).show();
        prompt.getButton(-3).setOnClickListener(v->{
            ClipData data=ClipData.newPlainText("Microsoft code",code);
            android.os.PersistableBundle extras=new android.os.PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
            data.getDescription().setExtras(extras);
            getSystemService(ClipboardManager.class).setPrimaryClip(data);
        });
        prompt.getButton(-1).setOnClickListener(v->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));}
            catch(ActivityNotFoundException missing){Toast.makeText(this,"Use "+address+" on another device.",Toast.LENGTH_LONG).show();}
        });
    }
    private void play(boolean demo){
        if(opening)return;
        if(busy){if(demo)cancel();else return;}
        if(!demo && (player==null||!player.active())){
            connect(auth.remembered(),true);return;
        }
        if(demo){opening=true;update();ClientActivity.demo(this,version,vr);return;}
        File dir=new File(getFilesDir(),"instances/"+version);
        File mods=new File(dir,"mods");
        if(!mods.isDirectory()&&!mods.mkdirs()){notifyUser("Cannot create game folder. Check free space.");return;}
        opening=true;update();
        ClientActivity.play(this,new String[]{dir.getPath(),version,player.name,player.id,player.token,"false"},vr);
    }
    @Override protected void onResume(){super.onResume();opening=false;update();}
    @Override protected void onDestroy(){
        generation++;
        if(prompt!=null)prompt.dismiss();
        worker.shutdownNow();super.onDestroy();
    }
    private void export(){
        if(!new File(getFilesDir(),"voxy-gles.txt").isFile()){notifyUser("Launch Minecraft once to capture a report.");return;}
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"VoxyQuest-session.txt"),7);}
        catch(ActivityNotFoundException e){notifyUser("No document picker available.");}
    }
    private static void append(OutputStream out,File file,String title) throws IOException {
        try(RandomAccessFile log=new RandomAccessFile(file,"r")){
            out.write(("\n"+title+"\n").getBytes("UTF-8"));
            log.seek(Math.max(0,log.length()-65536));
            byte[] buf=new byte[4096];int n;
            while((n=log.read(buf))!=-1)out.write(buf,0,n);
        }
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=7||result!=RESULT_OK||data==null||data.getData()==null)return;
        worker.submit(()->{
            try(InputStream in=openFileInput("voxy-gles.txt");OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new IOException();
                byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1)out.write(buf,0,n);
                // Frame timing and headset hints only. The VR session writes no game text.
                File session=null;
                for(String v:VERSIONS){
                    File f=new File(getDir(v.equals("1.21.11")?"voxyclient":"voxyclient-"+v,0),"valley.log");
                    if(f.isFile() && (session==null || f.lastModified()>session.lastModified()))session=f;
                }
                if(session!=null)append(out,session,"Last VR session");
                File probe=null;
                for(String v:VERSIONS){
                    File f=new File(getDir(v.equals("1.21.11")?"voxyclient":"voxyclient-"+v,0),"openxr.log");
                    if(f.isFile() && (probe==null || f.lastModified()>probe.lastModified()))probe=f;
                }
                if(probe!=null)append(out,probe,"Headset OpenXR check");
                runOnUiThread(()->notifyUser("Session report saved."));
            }catch(Exception e){runOnUiThread(()->notifyUser("Could not save the report."));}
        });
    }

}
