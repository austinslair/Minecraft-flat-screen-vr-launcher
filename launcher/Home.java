package dev.voxyquest.runtime;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** The launcher. The Android UI never owns a game GL context. */
public final class Home extends Activity {
    // Every version that has a Vivecraft 1.3.19 release and runs on Java 21.
    static final String[] VERSIONS={"1.21.11","1.21.10","1.21.8","1.21.5","1.21.4","1.21.3","1.21.1",
        "1.20.6","1.20.4","1.20.1","1.19.4","1.19.2","1.18.2"};
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService web=Executors.newFixedThreadPool(4);
    private Future<?> pending;
    private int generation;
    private Microsoft auth;
    private Microsoft.Player player;
    private SharedPreferences prefs;
    private String version;
    private boolean vr,busy,opening;
    private Dialog prompt;

    private String page="library",tab="mods";
    private FrameLayout root;
    private Bitmap art;
    private boolean wide,roomy;
    private int width;

    private int dp(float n){return Ui.dp(this,n);}
    private void notifyUser(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(Ui.SIDE);
        getWindow().setNavigationBarColor(Ui.SIDE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        auth=new Microsoft(this);
        prefs=getSharedPreferences("home",0);
        version=prefs.getString("version",VERSIONS[0]);
        if(!Arrays.asList(VERSIONS).contains(version)) version=VERSIONS[0];
        vr=prefs.getBoolean("vr",false);
        try(InputStream stream=getAssets().open("meadow.webp")){art=BitmapFactory.decodeStream(stream);}
        catch(IOException missing){}
        root=new FrameLayout(this);
        root.setBackgroundColor(Ui.BASE);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol) v.post(this::update);});
        setContentView(root);
        if(auth.remembered()) connect(true,false);
    }

    // ---- Page frame
    private ScrollView scroll;
    private String drawn="";
    private void update(){
        if(root==null || root.getWidth()==0 || isDestroyed()) return;
        width=(int)(root.getWidth()/getResources().getDisplayMetrics().density);
        wide=width>=600;roomy=width>=860;
        String now=page+version+tab;
        int keep=scroll!=null && now.equals(drawn)?scroll.getScrollY():0;
        drawn=now;
        LinearLayout frame=wide?Ui.row(this):Ui.column(this);
        if(wide) frame.setGravity(Gravity.TOP);
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body=Ui.column(this);
        Ui.pad(body,wide?26:14,wide?22:14);
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        if(page.equals("browse")) browse(body);
        else if(page.equals("settings")) settings(body);
        else if(page.equals("instance")) instance(body);
        else library(body);
        if(wide){
            Ui.add(frame,sidebar(),roomy?210:68,Ui.FILL,0,0,0,0,0);
            Ui.add(frame,scroll,0,Ui.FILL,1,0,0,0,0);
        }else{
            Ui.add(frame,scroll,Ui.FILL,0,1,0,0,0,0);
            Ui.add(frame,bottomBar(),Ui.FILL,62,0,0,0,0,0);
        }
        root.removeAllViews();
        root.addView(frame,new FrameLayout.LayoutParams(-1,-1));
        final ScrollView view=scroll;
        if(keep>0) view.post(()->view.scrollTo(0,keep));
    }
    private void go(String where){page=where;update();}

    private static final String[][] NAV={{"library","Library"},{"browse","Browse mods"},{"settings","Settings"}};
    private LinearLayout sidebar(){
        LinearLayout side=Ui.column(this);
        side.setBackgroundColor(Ui.SIDE);
        Ui.pad(side,10,16);
        LinearLayout brand=Ui.row(this);
        brand.setGravity(roomy?Gravity.CENTER_VERTICAL:Gravity.CENTER);
        Ui.add(brand,new Ui.Block(this,0),34,34,0,roomy?6:0,0,0,0);
        if(roomy) Ui.add(brand,Ui.text(this,"VoxyQuest",19,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,10,0,0,0);
        Ui.add(side,brand,Ui.FILL,40,0,0,0,0,18);
        for(String[] item:NAV) Ui.add(side,nav(item,roomy),Ui.FILL,46,0,0,0,0,4);
        if(roomy){
            Ui.add(side,Ui.text(this,"INSTANCES",11.5f,Ui.DIM,true),Ui.WRAP,Ui.WRAP,0,10,18,0,8);
            // The versions this player uses. The library has the rest.
            List<String> recent=new ArrayList<>(Arrays.asList(VERSIONS));
            recent.removeIf(v->!prefs.contains("played."+v) && !v.equals(version) && !v.equals(VERSIONS[0]));
            recent.sort((a,b)->Long.compare(prefs.getLong("played."+b,0),prefs.getLong("played."+a,0)));
            for(final String v:recent.subList(0,Math.min(5,recent.size()))){
                boolean on=page.equals("instance") && version.equals(v);
                LinearLayout r=Ui.row(this);
                r.setBackground(Ui.pressable(this,on?Ui.CARD:0,10));
                Ui.pad(r,10,0);
                Ui.add(r,new Ui.Block(this,kind(v)),24,24,0,0,0,10,0);
                Ui.add(r,Ui.line(this,title(v),14,on?Ui.BRIGHT:Ui.TEXT,on),0,Ui.WRAP,1,0,0,0,0);
                Ui.click(r,()->openInstance(v));
                Ui.add(side,r,Ui.FILL,42,0,0,0,0,2);
            }
        }
        Ui.add(side,new View(this),Ui.FILL,0,1,0,0,0,0);
        Ui.add(side,account(roomy),Ui.FILL,52,0,0,0,0,0);
        return side;
    }
    private LinearLayout nav(String[] item,boolean label){
        boolean on=page.equals(item[0]) || (item[0].equals("library") && page.equals("instance") && !roomy);
        LinearLayout r=Ui.row(this);
        r.setGravity(label?Gravity.CENTER_VERTICAL:Gravity.CENTER);
        r.setBackground(Ui.pressable(this,on?Ui.GREEN_SOFT:0,12));
        if(label) Ui.pad(r,12,0);
        Ui.add(r,new Ui.Icon(this,item[0],on?Ui.GREEN:Ui.TEXT),22,22,0,0,0,0,0);
        if(label) Ui.add(r,Ui.line(this,item[1],15,on?Ui.GREEN:Ui.TEXT,true),Ui.WRAP,Ui.WRAP,0,12,0,0,0);
        r.setContentDescription(item[1]);
        r.setSelected(on);
        Ui.click(r,()->go(item[0]));
        return r;
    }
    private LinearLayout bottomBar(){
        LinearLayout bar=Ui.row(this);
        bar.setBackgroundColor(Ui.SIDE);
        Ui.pad(bar,8,7);
        for(String[] item:NAV) Ui.add(bar,nav(item,false),0,Ui.FILL,1,4,0,4,0);
        Ui.add(bar,account(false),0,Ui.FILL,1,4,0,4,0);
        return bar;
    }
    private String accountState(){
        return busy?"Signing in…":player!=null?player.name:auth.remembered()?"Reconnect":"Sign in";
    }
    private LinearLayout account(boolean label){
        LinearLayout r=Ui.row(this);
        r.setGravity(label?Gravity.CENTER_VERTICAL:Gravity.CENTER);
        r.setBackground(Ui.pressable(this,label?Ui.CARD:0,12));
        if(label) Ui.pad(r,10,0);
        TextView face=Ui.text(this,player==null?"":player.name.substring(0,1).toUpperCase(Locale.ROOT),16,Ui.GREEN_INK,true);
        face.setGravity(Gravity.CENTER);
        if(player!=null){
            face.setBackground(Ui.shape(this,Ui.GREEN,8));
            Ui.add(r,face,32,32,0,0,0,0,0);
        }else Ui.add(r,new Ui.Icon(this,"user",Ui.TEXT),24,24,0,0,0,0,0);
        if(label){
            LinearLayout t=Ui.column(this);
            Ui.add(t,Ui.line(this,accountState(),14,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,0);
            Ui.add(t,Ui.line(this,player!=null?"Microsoft account":"Needed to play",11.5f,Ui.DIM,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
            Ui.add(r,t,0,Ui.WRAP,1,10,0,0,0);
        }
        r.setContentDescription("Account, "+accountState());
        Ui.click(r,this::accountAction);
        return r;
    }

    // ---- Library
    private String title(String v){return prefs.getString("label."+v,"Minecraft "+v);}
    private File game(String v){return new File(getFilesDir(),"instances/"+v);}
    private File modFolder(){return new File(game(version),"mods");}
    private File[] worlds(String v){
        File[] found=new File(game(v),"saves").listFiles(f->new File(f,"level.dat").isFile());
        if(found==null) return new File[0];
        Arrays.sort(found,(a,b)->Long.compare(new File(b,"level.dat").lastModified(),new File(a,"level.dat").lastModified()));
        return found;
    }
    private String played(String v){
        long at=prefs.getLong("played."+v,0);
        return at==0?"Never played":"Played "+ago(at);
    }
    private static String ago(long at){
        return android.text.format.DateUtils.getRelativeTimeSpanString(at,System.currentTimeMillis(),
            android.text.format.DateUtils.MINUTE_IN_MILLIS).toString().toLowerCase(Locale.ROOT);
    }
    static int kind(String v){return Arrays.asList(VERSIONS).indexOf(v);}
    private void openInstance(String v){
        version=v;prefs.edit().putString("version",v).apply();
        page="instance";update();
    }
    private LinearLayout playButton(boolean large){
        LinearLayout b=Ui.button(this,"play",opening?"Starting…":busy?"Signing in…":"Play",Ui.GREEN,Ui.GREEN_INK,()->play(false));
        if(large) Ui.pad(b,28,0);
        b.setContentDescription("Play "+version);
        return b;
    }
    private LinearLayout modeChoice(){
        return Ui.choice(this,new String[]{"Window","VR"},vr?1:0,i->{
            vr=i==1;prefs.edit().putBoolean("vr",vr).apply();update();
        });
    }
    private void library(LinearLayout body){
        FrameLayout hero=new FrameLayout(this);
        hero.addView(new Ui.Banner(this,art),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout front=roomy?Ui.row(this):Ui.column(this);
        front.setGravity(roomy?Gravity.BOTTOM:Gravity.BOTTOM|Gravity.START);
        Ui.pad(front,wide?24:16,wide?22:16);
        LinearLayout name=Ui.column(this);
        Ui.add(name,Ui.text(this,prefs.contains("played."+version)?"Jump back in":"Ready to play",13,0xffd5dde4,true),Ui.WRAP,Ui.WRAP,0,0,0,0,2);
        Ui.add(name,Ui.line(this,title(version),wide?30:24,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,2);
        Ui.add(name,Ui.line(this,"Fabric  ·  Vivecraft  ·  "+played(version),13.5f,0xffd5dde4,false),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        if(roomy) Ui.add(front,name,0,Ui.WRAP,1,0,0,16,0);
        else Ui.add(front,name,Ui.FILL,Ui.WRAP,0,0,0,0,12);
        LinearLayout act=Ui.row(this);
        Ui.add(act,modeChoice(),Ui.WRAP,Ui.WRAP,0,0,0,10,0);
        Ui.add(act,playButton(true),Ui.WRAP,46,0,0,0,0,0);
        Ui.add(front,act,Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        hero.addView(front,new FrameLayout.LayoutParams(-1,-1));
        Ui.add(body,hero,Ui.FILL,wide?236:220,0,0,0,0,24);

        Ui.add(body,Ui.text(this,"Instances",19,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,2,0,0,12);
        List<View> cards=new ArrayList<>();
        for(String v:VERSIONS) cards.add(card(v));
        cards.add(demoCard());
        int room=width-(wide?(roomy?210:68)+52:28);
        int columns=Math.max(1,Math.min(4,room/(wide?190:300)));
        if(columns==3) columns=2;
        for(int i=0;i<cards.size();i+=columns){
            LinearLayout r=Ui.row(this);
            for(int j=0;j<columns;j++){
                View c=i+j<cards.size()?cards.get(i+j):new View(this);
                Ui.add(r,c,0,Ui.WRAP,1,j==0?0:7,0,j==columns-1?0:7,0);
            }
            Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        }
    }
    private LinearLayout tile(int kind,String name,String detail,String more){
        LinearLayout c=Ui.row(this);
        c.setBackground(Ui.pressable(this,Ui.CARD,14));
        Ui.pad(c,14,14);
        FrameLayout back=new FrameLayout(this);
        back.setBackground(Ui.shape(this,Ui.SIDE,12));
        int inset=dp(8);
        back.setPadding(inset,inset,inset,inset);
        back.addView(new Ui.Block(this,kind));
        Ui.add(c,back,58,58,0,0,0,12,0);
        LinearLayout t=Ui.column(this);
        Ui.add(t,Ui.line(this,name,15.5f,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,2);
        Ui.add(t,Ui.line(this,detail,12.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,1);
        Ui.add(t,Ui.line(this,more,12.5f,Ui.DIM,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(c,t,0,Ui.WRAP,1,0,0,0,0);
        return c;
    }
    private View card(String v){
        int count=worlds(v).length;
        LinearLayout c=tile(kind(v),title(v),"Fabric "+v,count==0?played(v):count+(count==1?" world":" worlds")+"  ·  "+played(v));
        c.setContentDescription("Open "+title(v));
        Ui.click(c,()->openInstance(v));
        return c;
    }
    private View demoCard(){
        LinearLayout c=tile(VERSIONS.length,"Play demo","Trial world  ·  "+version,"No account needed");
        Ui.click(c,()->play(true));
        return c;
    }

    // ---- One instance
    private void instance(LinearLayout body){
        LinearLayout top=Ui.row(this);
        LinearLayout back=Ui.button(this,"back",null,0,Ui.TEXT,()->go("library"));
        back.setContentDescription("Back");
        Ui.pad(back,10,0);
        Ui.add(top,back,Ui.WRAP,40,0,-6,0,6,0);
        FrameLayout icon=new FrameLayout(this);
        icon.setBackground(Ui.shape(this,Ui.CARD,16));
        int inset=dp(10);
        icon.setPadding(inset,inset,inset,inset);
        icon.addView(new Ui.Block(this,kind(version)));
        int size=wide?76:56;
        Ui.add(top,icon,size,size,0,0,0,14,0);
        LinearLayout name=Ui.column(this);
        Ui.add(name,Ui.line(this,title(version),wide?24:19,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,3);
        Ui.add(name,Ui.line(this,"Fabric "+version+"  ·  "+played(version),13,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(top,name,0,Ui.WRAP,1,0,0,8,0);
        LinearLayout edit=Ui.button(this,"edit",null,Ui.CARD,Ui.TEXT,this::rename);
        edit.setContentDescription("Rename");
        Ui.pad(edit,11,0);
        Ui.add(top,edit,Ui.WRAP,42,0,0,0,wide?10:0,0);
        LinearLayout act=Ui.row(this);
        Ui.add(act,modeChoice(),Ui.WRAP,Ui.WRAP,0,0,0,10,0);
        Ui.add(act,playButton(wide),wide?Ui.WRAP:0,44,wide?0:1,0,0,0,0);
        if(roomy) Ui.add(top,act,Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,top,Ui.FILL,Ui.WRAP,0,0,0,0,16);
        if(!roomy) Ui.add(body,act,wide?Ui.WRAP:Ui.FILL,Ui.WRAP,0,0,0,0,16);
        LinearLayout bar=Ui.row(this);
        Ui.add(bar,Ui.choice(this,new String[]{"Mods","Worlds"},tab.equals("worlds")?1:0,i->{
            tab=i==1?"worlds":"mods";update();
        }),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        Ui.add(bar,new View(this),0,1,1,0,0,0,0);
        if(tab.equals("mods")) Ui.add(bar,Ui.button(this,"plus","Add mods",Ui.RAISED,Ui.BRIGHT,()->go("browse")),Ui.WRAP,40,0,0,0,0,0);
        Ui.add(body,bar,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        if(tab.equals("worlds")) worldList(body);else modList(body);
    }
    private LinearLayout item(LinearLayout list,View icon,String name,String detail){
        LinearLayout r=Ui.row(this);
        r.setBackground(Ui.shape(this,Ui.CARD,12));
        Ui.pad(r,12,10);
        Ui.add(r,icon,40,40,0,0,0,12,0);
        LinearLayout t=Ui.column(this);
        Ui.add(t,Ui.line(this,name,15,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,1);
        Ui.add(t,Ui.line(this,detail,12.5f,Ui.DIM,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(r,t,0,Ui.WRAP,1,0,0,10,0);
        Ui.add(list,r,Ui.FILL,Ui.WRAP,0,0,0,0,8);
        return r;
    }
    private View letter(String name){
        TextView t=Ui.text(this,name.isEmpty()?"?":name.substring(0,1).toUpperCase(Locale.ROOT),18,Ui.BRIGHT,true);
        t.setGravity(Gravity.CENTER);
        int[] tones={0xff3b5d8a,0xff6a4a86,0xff2f6f5b,0xff8a5a3b,0xff7a3f52};
        t.setBackground(Ui.shape(this,tones[(name.hashCode()&0x7fffffff)%tones.length],10));
        return t;
    }
    private void modList(LinearLayout body){
        View vive=letter("Vivecraft");
        Ui.add(item(body,vive,"Vivecraft","1.3.19  ·  VR support, always on"),new Ui.Icon(this,"check",Ui.GREEN),22,22,0,0,0,8,0);
        List<Mods.Installed> mods=Mods.list(modFolder());
        for(Mods.Installed m:mods){
            LinearLayout r=item(body,letter(m.name),m.name,(m.version.isEmpty()?"":m.version+"  ·  ")+(m.enabled?"On":"Off"));
            if(!m.enabled) r.setAlpha(.6f);
            LinearLayout flip=Ui.button(this,null,m.enabled?"Turn off":"Turn on",Ui.RAISED,Ui.BRIGHT,()->{
                if(!Mods.toggle(m)) notifyUser("Could not change this mod.");
                update();
            });
            Ui.add(r,flip,Ui.WRAP,38,0,0,0,6,0);
            LinearLayout trash=Ui.button(this,"trash",null,0,Ui.RED,()->remove(m));
            trash.setContentDescription("Remove "+m.name);
            Ui.pad(trash,10,0);
            Ui.add(r,trash,Ui.WRAP,38,0,0,0,0,0);
        }
        if(mods.isEmpty()) empty(body,"mods","No extra mods yet","Find mods that work with Minecraft "+version+".","Browse mods",()->go("browse"));
    }
    private void remove(Mods.Installed m){
        Ui.sheet(this,"Remove "+m.name+"?",(box,d)->{
            Ui.add(box,Ui.text(this,"The mod file is deleted from "+title(version)+".",14.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",Ui.RAISED,Ui.BRIGHT,d::dismiss),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Remove",Ui.RED,0xff26040b,()->{
                d.dismiss();
                if(!m.file.delete()) notifyUser("Could not remove this mod.");
                update();
            }),Ui.WRAP,42,0,0,0,0,0);
        });
    }
    private void worldList(LinearLayout body){
        File[] found=worlds(version);
        for(File w:found) item(body,new Ui.Block(this,(w.getName().hashCode()&0x7fffffff)%3),w.getName(),
            "Played "+ago(new File(w,"level.dat").lastModified()));
        if(found.length==0) empty(body,"world","No worlds yet","Worlds you create in Minecraft "+version+" show up here.",null,null);
    }
    private void empty(LinearLayout body,String icon,String title,String detail,String action,Runnable run){
        LinearLayout box=Ui.card(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.pad(box,20,30);
        Ui.add(box,new Ui.Icon(this,icon,Ui.DIM),40,40,0,0,0,0,12);
        Ui.add(box,Ui.text(this,title,16.5f,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,4);
        TextView t=Ui.add(box,Ui.text(this,detail,13.5f,Ui.TEXT,false),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        t.setGravity(Gravity.CENTER);
        if(action!=null) Ui.add(box,Ui.button(this,null,action,Ui.GREEN,Ui.GREEN_INK,run),Ui.WRAP,42,0,0,16,0,0);
        Ui.add(body,box,Ui.FILL,Ui.WRAP,0,0,4,0,0);
    }
    private void rename(){
        Ui.sheet(this,"Rename "+title(version),(box,d)->{
            EditText input=field("Minecraft "+version);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(28)});
            input.setText(title(version));input.selectAll();
            Ui.add(box,input,Ui.FILL,48,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",Ui.RAISED,Ui.BRIGHT,d::dismiss),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Save",Ui.GREEN,Ui.GREEN_INK,()->{
                String name=input.getText().toString().trim();
                prefs.edit().putString("label."+version,name.isEmpty()?null:name).apply();
                d.dismiss();update();
            }),Ui.WRAP,42,0,0,0,0,0);
        });
    }
    private EditText field(String hint){
        EditText e=new EditText(this);
        e.setSingleLine();e.setHint(hint);e.setHintTextColor(Ui.DIM);e.setTextColor(Ui.BRIGHT);e.setTextSize(15);
        e.setBackground(Ui.shape(this,Ui.SIDE,10));
        Ui.pad(e,14,0);
        return e;
    }

    // ---- Browse Modrinth
    private String query="",found,problem;
    private boolean searching;
    private int searchTicket;
    private List<Mods.Project> results=new ArrayList<>();
    private final Set<String> installing=new HashSet<>(),added=new HashSet<>();
    private final Map<String,Bitmap> icons=new ConcurrentHashMap<>();
    private void search(){
        final int ticket=++searchTicket;
        final String words=query,on=version;
        searching=true;problem=null;found=words+"/"+on;
        web.submit(()->{
            List<Mods.Project> list=null;String error=null;
            try{list=Mods.search(words,on);}
            catch(Exception e){error="Could not reach Modrinth. Check your connection.";}
            final List<Mods.Project> hits=list;final String failed=error;
            runOnUiThread(()->{
                if(ticket!=searchTicket) return;
                searching=false;problem=failed;
                results=hits==null?new ArrayList<>():hits;
                if(page.equals("browse")) update();
            });
        });
    }
    private void browse(LinearLayout body){
        if(!(query+"/"+version).equals(found)) search();
        Ui.add(body,Ui.text(this,"Browse mods",wide?26:22,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,2);
        Ui.add(body,Ui.text(this,"From Modrinth. Installs into "+title(version)+".",13.5f,Ui.TEXT,false),Ui.WRAP,Ui.WRAP,0,0,0,0,14);
        LinearLayout bar=Ui.row(this);
        EditText input=field("Search mods");
        input.setText(query);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        Runnable run=()->{
            query=input.getText().toString().trim();
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
            update();
        };
        input.setOnEditorActionListener((v,id,key)->{
            if(id!=EditorInfo.IME_ACTION_SEARCH && (key==null || key.getAction()!=KeyEvent.ACTION_DOWN)) return false;
            run.run();return true;
        });
        Ui.add(bar,input,0,46,1,0,0,10,0);
        LinearLayout find=Ui.button(this,"search",null,Ui.GREEN,Ui.GREEN_INK,run);
        find.setContentDescription("Search");
        Ui.add(bar,find,Ui.WRAP,46,0,0,0,0,0);
        Ui.add(body,bar,Ui.FILL,Ui.WRAP,0,0,0,0,10);
        LinearLayout versions=Ui.choice(this,VERSIONS,kind(version),i->{
            version=VERSIONS[i];prefs.edit().putString("version",version).apply();update();
        });
        HorizontalScrollView strip=new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(versions);
        View picked=versions.getChildAt(kind(version));
        strip.post(()->strip.scrollTo(Math.max(0,picked.getLeft()-(strip.getWidth()-picked.getWidth())/2),0));
        Ui.add(body,strip,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        if(searching){
            ProgressBar wait=new ProgressBar(this);
            wait.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.GREEN));
            LinearLayout center=Ui.row(this);
            center.setGravity(Gravity.CENTER);
            Ui.add(center,wait,44,44,0,0,40,0,0);
            Ui.add(body,center,Ui.FILL,Ui.WRAP,0,0,0,0,0);
            return;
        }
        if(problem!=null){empty(body,"browse","No connection",problem,"Try again",()->{found=null;update();});return;}
        if(results.isEmpty()){empty(body,"search","No mods found","Try another name.",null,null);return;}
        for(Mods.Project p:results) project(body,p);
    }
    private void project(LinearLayout body,Mods.Project p){
        LinearLayout r=Ui.row(this);
        r.setBackground(Ui.shape(this,Ui.CARD,14));
        Ui.pad(r,14,12);
        FrameLayout holder=new FrameLayout(this);
        holder.addView(letter(p.title));
        Ui.add(r,holder,wide?60:46,wide?60:46,0,0,0,14,0);
        picture(p,holder);
        LinearLayout t=Ui.column(this);
        Ui.add(t,Ui.line(this,p.title,16,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,2);
        TextView about=Ui.text(this,p.summary,13,Ui.TEXT,false);
        about.setMaxLines(2);about.setEllipsize(android.text.TextUtils.TruncateAt.END);
        Ui.add(t,about,Ui.FILL,Ui.WRAP,0,0,0,0,3);
        Ui.add(t,Ui.line(this,count(p.downloads)+" downloads",12,Ui.DIM,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(r,t,0,Ui.WRAP,1,0,0,12,0);
        String blocked=Mods.blocked(p.slug,version),key=p.id+"/"+version;
        if(blocked!=null) Ui.add(r,Ui.text(this,blocked,12.5f,Ui.DIM,true),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        else if(installing.contains(key)) Ui.add(r,Ui.text(this,"Installing…",13.5f,Ui.TEXT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        else if(added.contains(key)) Ui.add(r,Ui.text(this,"Installed",13.5f,Ui.GREEN,true),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        else{
            LinearLayout b=Ui.button(this,"download",wide?"Install":null,Ui.GREEN,Ui.GREEN_INK,()->install(p,key));
            b.setContentDescription("Install "+p.title);
            Ui.add(r,b,Ui.WRAP,40,0,0,0,0,0);
        }
        Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,10);
    }
    private static String count(int n){
        return n>=1000000?String.format(Locale.ROOT,"%.1fM",n/1e6):n>=1000?n/1000+"k":Integer.toString(n);
    }
    private void picture(Mods.Project p,FrameLayout holder){
        if(!p.icon.startsWith("https://cdn.modrinth.com/")) return;
        Bitmap ready=icons.get(p.icon);
        if(ready!=null){show(holder,ready);return;}
        web.submit(()->{
            Bitmap image=Mods.icon(p.icon);
            if(image==null) return;
            if(icons.size()>150) icons.clear();
            icons.put(p.icon,image);
            runOnUiThread(()->show(holder,image));
        });
    }
    private void show(FrameLayout holder,Bitmap image){
        ImageView v=new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setImageBitmap(image);
        v.setBackground(Ui.shape(this,Ui.SIDE,10));
        v.setClipToOutline(true);
        holder.removeAllViews();
        holder.addView(v);
    }
    private void install(Mods.Project p,String key){
        installing.add(key);update();
        final String on=version;
        final File folder=modFolder();
        // One at a time, so two installs never write the same dependency.
        worker.submit(()->{
            String message;boolean done=false;
            try{
                int files=Mods.install(p.id,on,folder);
                done=true;
                message=p.title+" installed"+(files>1?" with "+(files-1)+" more it needs.":".");
            }catch(Exception e){message=p.title+": "+(e instanceof IOException && e.getMessage()!=null?e.getMessage():"could not be installed")+".";}
            final String text=message;final boolean ok=done;
            runOnUiThread(()->{
                installing.remove(key);
                if(ok) added.add(key);
                notifyUser(text);update();
            });
        });
    }

    // ---- Settings
    private void setting(LinearLayout body,String title,String detail,View control){
        LinearLayout r=wide?Ui.row(this):Ui.column(this);
        r.setBackground(Ui.shape(this,Ui.CARD,14));
        Ui.pad(r,16,14);
        LinearLayout t=Ui.column(this);
        Ui.add(t,Ui.text(this,title,15.5f,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,2);
        Ui.add(t,Ui.text(this,detail,13,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        if(wide) Ui.add(r,t,0,Ui.WRAP,1,0,0,16,0);else Ui.add(r,t,Ui.FILL,Ui.WRAP,0,0,0,0,12);
        Ui.add(r,control,Ui.WRAP,control instanceof LinearLayout && control.isClickable()?42:Ui.WRAP,0,0,0,0,0);
        Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,10);
    }
    private void heading(LinearLayout body,String name){
        Ui.add(body,Ui.text(this,name,13,Ui.DIM,true),Ui.WRAP,Ui.WRAP,0,2,10,0,8);
    }
    private void settings(LinearLayout body){
        Ui.add(body,Ui.text(this,"Settings",wide?26:22,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,6);
        heading(body,"Game");
        setting(body,"Start in","VR opens once Minecraft has loaded. You can switch in the game too.",modeChoice());
        int[] lines={480,720,0};
        int saved=prefs.getInt("lines",480),on=saved==0?2:saved==720?1:0;
        setting(body,"Window sharpness","Fast gives the most FPS. Sharp draws every pixel of the window. VR is not affected.",
            Ui.choice(this,new String[]{"Fast","Balanced","Sharp"},on,i->{prefs.edit().putInt("lines",lines[i]).apply();update();}));
        heading(body,"Account");
        setting(body,player!=null?player.name:"Microsoft account",busy?"Signing in…":player!=null?"Signed in. You stay signed in when the app updates.":
            "Sign in with the account that owns Minecraft: Java Edition.",
            Ui.button(this,null,busy?"Cancel":player!=null?"Sign out":auth.remembered()?"Reconnect":"Sign in",
                player==null&&!busy?Ui.GREEN:Ui.RAISED,player==null&&!busy?Ui.GREEN_INK:Ui.BRIGHT,this::accountAction));
        heading(body,"Help");
        setting(body,"Session log","Loading times, VR frame rate and errors from the last game.",
            Ui.button(this,"log","Export log",Ui.RAISED,Ui.BRIGHT,this::export));
        String build="";
        try{build=new java.text.SimpleDateFormat("d MMM yyyy, HH:mm",Locale.getDefault()).format(new Date(getPackageManager().getPackageInfo(getPackageName(),0).lastUpdateTime));}
        catch(android.content.pm.PackageManager.NameNotFoundException self){}
        Ui.add(body,Ui.text(this,"VoxyQuest, updated "+build+". Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.",12,Ui.DIM,false),Ui.FILL,Ui.WRAP,0,2,8,0,0);
    }
    @Override public void onBackPressed(){
        if(page.equals("library")) super.onBackPressed();else go("library");
    }

    // ---- Account
    private void accountAction(){
        if(busy){cancel();return;}
        if(player==null && !auth.remembered()){connect(false,false);return;}
        if(player==null){
            Ui.sheet(this,"Saved account",(box,d)->{
                Ui.add(box,Ui.text(this,"Reconnect the account saved on this headset, or use a different one.",14.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
                LinearLayout b=Ui.buttons(box);
                Ui.add(b,Ui.button(this,null,"Use another",Ui.RAISED,Ui.BRIGHT,()->{d.dismiss();auth.forget();connect(false,false);}),Ui.WRAP,42,0,0,0,10,0);
                Ui.add(b,Ui.button(this,null,"Reconnect",Ui.GREEN,Ui.GREEN_INK,()->{d.dismiss();connect(true,false);}),Ui.WRAP,42,0,0,0,0,0);
            });
            return;
        }
        Ui.sheet(this,player.name,(box,d)->{
            Ui.add(box,Ui.text(this,"Sign out of this Microsoft account? Your worlds stay on the headset.",14.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",Ui.RAISED,Ui.BRIGHT,d::dismiss),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Sign out",Ui.RED,0xff26040b,()->{
                d.dismiss();auth.forget();player=null;update();notifyUser("Signed out.");
            }),Ui.WRAP,42,0,0,0,0,0);
        });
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
        prompt=Ui.sheet(this,"Sign in with Microsoft",(box,d)->{
            Ui.add(box,Ui.text(this,"Open "+address+" and enter this code:",14.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,12);
            TextView big=Ui.text(this,code,30,Ui.BRIGHT,true);
            big.setGravity(Gravity.CENTER);big.setLetterSpacing(.12f);big.setTextIsSelectable(true);
            big.setBackground(Ui.shape(this,Ui.SIDE,12));
            Ui.add(box,big,Ui.FILL,72,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",0,Ui.TEXT,this::cancel),Ui.WRAP,42,0,0,0,4,0);
            Ui.add(b,Ui.button(this,null,"Copy",Ui.RAISED,Ui.BRIGHT,()->{
                ClipData data=ClipData.newPlainText("Microsoft code",code);
                android.os.PersistableBundle extras=new android.os.PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
                data.getDescription().setExtras(extras);
                getSystemService(ClipboardManager.class).setPrimaryClip(data);
            }),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Open browser",Ui.GREEN,Ui.GREEN_INK,()->{
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));}
                catch(ActivityNotFoundException missing){notifyUser("Open "+address+" on another device.");}
            }),Ui.WRAP,42,0,0,0,0,0);
        });
        prompt.setCanceledOnTouchOutside(false);
        prompt.setOnCancelListener(d->cancel());
    }

    // ---- Launch
    private void play(boolean demo){
        if(opening)return;
        if(busy){if(demo)cancel();else return;}
        if(!demo && (player==null||!player.active())){
            connect(auth.remembered(),true);return;
        }
        if(demo){opening=true;update();ClientActivity.demo(this,version,vr);return;}
        File dir=game(version),mods=modFolder();
        if(!mods.isDirectory()&&!mods.mkdirs()){notifyUser("Cannot create the game folder. Check free space.");return;}
        opening=true;
        prefs.edit().putLong("played."+version,System.currentTimeMillis()).apply();
        update();
        ClientActivity.play(this,new String[]{dir.getPath(),version,player.name,player.id,player.token,"false"},vr);
    }
    @Override protected void onResume(){super.onResume();opening=false;update();}
    @Override protected void onDestroy(){
        generation++;
        if(prompt!=null)prompt.dismiss();
        worker.shutdownNow();web.shutdownNow();super.onDestroy();
    }
    private void export(){
        if(!new File(getFilesDir(),"voxy-gles.txt").isFile()){notifyUser("Launch Minecraft once to capture a report.");return;}
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"VoxyQuest-session.txt"),7);}
        catch(ActivityNotFoundException e){notifyUser("No document picker available.");}
    }
    private void append(OutputStream out,String name,String title) throws IOException {
        File file=null;
        for(String v:VERSIONS){
            File f=new File(getDir(v.equals("1.21.11")?"voxyclient":"voxyclient-"+v,0),name);
            if(f.isFile() && (file==null || f.lastModified()>file.lastModified()))file=f;
        }
        if(file==null)return;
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
                append(out,"client-timing","Startup, seconds since Java started");
                append(out,"valley.log","Last VR session");
                append(out,"openxr.log","Headset OpenXR check");
                runOnUiThread(()->notifyUser("Session report saved."));
            }catch(Exception e){runOnUiThread(()->notifyUser("Could not save the report."));}
        });
    }

}
