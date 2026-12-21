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
    private TextView message;
    private Button account,launch,mode,profile;
    private AlertDialog prompt;
    private static final String[] VERSIONS={"1.21.11","1.21.10","1.21.8"};
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column;
    private void add(View view,int top,int height){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,height<0?-2:dp(height));
        p.topMargin=dp(top);
        column.addView(view,p);
    }
    private TextView label(String title,int sp,int color,boolean bold){
        TextView t=new TextView(this);
        t.setText(title);t.setTextSize(sp);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private Button button(String title,boolean main,View.OnClickListener click){
        Button b=new Button(this);
        b.setText(title);b.setTextSize(main?18:15);b.setAllCaps(false);
        b.setTextColor(main?0xff06251e:0xffeffbf9);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8),0,dp(8),0);
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(main?0xff8ff7ce:0xff1c3540);
        bg.setCornerRadius(dp(10));
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x44000000),bg,null));
        b.setOnClickListener(click);
        return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(0xff0b1b27);
        getWindow().setNavigationBarColor(0xff0b1b27);
        auth=new Microsoft(this);
        prefs=getSharedPreferences("home",0);
        version=prefs.getString("version",VERSIONS[0]);
        vr=prefs.getBoolean("vr",false);
        FrameLayout root=new FrameLayout(this);
        root.addView(new Horizon(this));
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        column=new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_VERTICAL);
        int pad=dp(24);
        column.setPadding(pad,pad,pad,pad);
        column.setBackgroundColor(0xf20b1b27);
        scroll.addView(column);
        root.addView(scroll,new FrameLayout.LayoutParams(Math.min(dp(412),getResources().getDisplayMetrics().widthPixels),-1));
        TextView brand=label("VoxyQuest",36,0xffffffff,true);
        add(brand,0,-1);
        TextView subtitle=label("JAVA EDITION    /    ALPHA",12,0xff8ff7ce,true);
        subtitle.setLetterSpacing(.14f);
        add(subtitle,3,-1);
        account=button("Sign in with Microsoft",false,v->accountAction());
        add(account,22,50);
        profile=button("",false,v->chooseVersion());
        add(profile,12,48);
        mode=button("",false,v->{
            vr=!vr;
            prefs.edit().putBoolean("vr",vr).apply();
            update();
        });
        add(mode,8,48);
        launch=button("",true,v->play(false));
        add(launch,16,56);
        message=label("",14,0xffbfd2dc,false);
        message.setMinLines(2);
        add(message,12,-1);
        LinearLayout links=new LinearLayout(this);
        links.addView(button("Play demo",false,v->play(true)),new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
        lp.leftMargin=dp(8);
        links.addView(button("Export log",false,v->export()),lp);
        add(links,10,46);
        setContentView(root);
        update();
        if(auth.remembered()) connect(true,false);
        else message.setText("Use the Microsoft account that owns Minecraft Java Edition.");
    }
    private void update(){
        account.setVisibility(busy || player!=null || auth.remembered()?View.VISIBLE:View.GONE);
        account.setText(busy?"Cancel sign-in":player!=null?player.name+"   ·   Sign out":"Reconnect or switch account");
        profile.setText("Fabric   "+version+"     ▾");
        mode.setText(vr?"Mode    /    Vivecraft VR   ↔":"Mode    /    Desktop   ↔");
        launch.setText(busy?"Connecting…":player==null?"Sign in with Microsoft":vr?"Play in VR":"Play Minecraft");
        launch.setEnabled(!busy&&!opening);
    }
    private void chooseVersion(){
        new AlertDialog.Builder(this).setTitle("Minecraft version")
            .setItems(VERSIONS,(d,i)->{
                version=VERSIONS[i];
                prefs.edit().putString("version",version).apply();
                update();message.setText("Each version has its own worlds and mods.");
            }).show();
    }
    private void accountAction(){
        if(busy){cancel();return;}
        if(player==null&&!auth.remembered()){connect(false,false);return;}
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(player==null?"Saved account":player.name)
            .setPositiveButton("Sign out",(d,i)->{
                auth.forget();player=null;update();message.setText("Signed out on this device.");
            }).setNegativeButton("Cancel",null);
        if(player==null)b.setNeutralButton("Reconnect",(d,i)->connect(true,false));
        b.show();
    }
    private void cancel(){
        generation++;
        if(pending!=null)pending.cancel(true);
        busy=false;
        if(prompt!=null)prompt.dismiss();
        update();message.setText("Sign-in canceled.");
    }
    private void connect(boolean restore,boolean resumePlay){
        if(busy)return;
        int ticket=++generation;
        busy=true;update();
        message.setText(restore?"Checking your Minecraft account…":"Requesting a Microsoft code…");
        pending=worker.submit(()->{
            try{
                Microsoft.Player result=restore?auth.restore():auth.login((code,address)->runOnUiThread(()->{
                    if(ticket==generation) showCode(code,address);
                }));
                runOnUiThread(()->{
                    if(ticket!=generation)return;
                    if(prompt!=null)prompt.dismiss();
                    player=result;busy=false;update();
                    message.setText("Signed in as "+player.name+". Game files download on first play.");
                    if(resumePlay)play(false);
                });
            }catch(Exception failure){
                runOnUiThread(()->{
                    if(ticket!=generation)return;
                    if(prompt!=null)prompt.dismiss();
                    busy=false;player=null;update();
                    message.setText(failure instanceof Microsoft.Problem?failure.getMessage():
                        "Could not connect to the account service. Check your connection and retry.");
                });
            }
        });
    }
    private void showCode(String code,String address){
        TextView t=label("Go to "+address+" and enter\n\n"+code+"\n\nReturn here after signing in.",18,0xfff3fffc,true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20),dp(18),dp(20),dp(18));
        t.setBackgroundColor(0xff132c38);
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
        if(!mods.isDirectory()&&!mods.mkdirs()){message.setText("Cannot create game folder. Check free space.");return;}
        opening=true;update();
        ClientActivity.play(this,new String[]{dir.getPath(),version,player.name,player.id,player.token,"false"},vr);
    }
    @Override protected void onResume(){super.onResume();opening=false;if(launch!=null)update();}
    @Override protected void onDestroy(){
        generation++;
        if(prompt!=null)prompt.dismiss();
        worker.shutdownNow();super.onDestroy();
    }
    private void export(){
        if(!new File(getFilesDir(),"voxy-gles.txt").isFile()){message.setText("Launch Minecraft once to capture a report.");return;}
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"VoxyQuest-session.txt"),7);}
        catch(ActivityNotFoundException e){message.setText("No document picker available.");}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=7||result!=RESULT_OK||data==null||data.getData()==null)return;
        worker.submit(()->{
            try(InputStream in=openFileInput("voxy-gles.txt");OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new IOException();
                byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1)out.write(buf,0,n);
                runOnUiThread(()->message.setText("Session report saved."));
            }catch(Exception e){runOnUiThread(()->message.setText("Could not save the report."));}
        });
    }

    /** A fixed, stepped mountain skyline. Nothing animates behind the game. */
    private static final class Horizon extends View {
        Horizon(Context context){super(context);}
        @Override protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight();
            Paint p=new Paint();
            p.setShader(new LinearGradient(0,0,0,h,new int[]{0xff183756,0xff67bcb9,0xffffc28c},
                new float[]{0,.42f,.72f},Shader.TileMode.CLAMP));
            c.drawPaint(p);p.setShader(null);
            p.setColor(0xffffebbf);c.drawCircle(w*.76f,h*.37f,h*.11f,p);
            int s=Math.max(3,w/165);
            for(int j=0;j<3;j++){
                p.setColor(new int[]{0xff487989,0xff235363,0xff102d3c}[j]);
                for(int x=0;x<w;x+=s){
                    double t=(double)x/w;
                    int y=s*(int)(h*(.54+j*.14+.075*Math.sin(17*t+4*j)+.038*Math.sin(43*t+2*j))/s);
                    c.drawRect(x,y,x+s,h,p);
                    if(j==2 && x/s%6==0){
                        int tall=5+(x/s*17)%9;
                        for(int k=0;k<tall;k++){
                            int r=(k%4+k/4)*s/2;
                            c.drawRect(x-r,y-(tall-k)*s,x+s+r,y-(tall-k-1)*s,p);
                        }
                    }
                }
            }
        }
    }
}
