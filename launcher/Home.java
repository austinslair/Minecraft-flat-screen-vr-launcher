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
    /** The one that the launcher picks by itself. Its files are at the top of the app's folder. */
    static final String BASE="1.21.11";
    // Newest first. All but those in Mods.WINDOW_ONLY have a Vivecraft 1.3.19 release.
    static final String[] VERSIONS={"26.4.1","26.3","26.2","26.1.2","1.21.11","1.21.10","1.21.8","1.21.5","1.21.4","1.21.3","1.21.1",
        "1.20.6","1.20.4","1.20.1","1.19.4","1.19.2","1.18.2"};
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService web=Executors.newFixedThreadPool(4);
    private Future<?> pending;
    private int generation;
    private Microsoft auth;
    private Microsoft.Player player;
    private SharedPreferences prefs;
    private String id,version,target; // The chosen instance, its Minecraft version, and that with the mod loader. See Mods.LOADERS.
    private boolean vr,busy,opening;
    private Dialog prompt;

    private String page="library",tab="mods";
    private FrameLayout root;
    private Bitmap art;
    private boolean wide,roomy;
    private int width,aside; // In dp, the second one for the menu.

    private int dp(float n){return Ui.dp(this,n);}
    private void notifyUser(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        // Android puts a second library on top of the running game when the icon is pressed, if the
        // first one was not started by the icon. Without it the game is in front again.
        if(state==null && !isTaskRoot() && Intent.ACTION_MAIN.equals(getIntent().getAction())){finish();return;}
        prefs=getSharedPreferences("home",0);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        auth=new Microsoft(this);
        select(prefs.getString("version",BASE));
        fallBack();
        vr=prefs.getBoolean("vr",false);
        if(state==null) clearLeftovers();
        look();
        root=new FrameLayout(this);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol) v.post(this::update);});
        setContentView(root);
        if(prefs.getBoolean("reopen",false)){page="look";prefs.edit().remove("reopen").apply();}
        if(auth.remembered()) connect(true,false);
    }

    // ---- Page frame
    private ScrollView scroll;
    private String drawn="";
    private final Map<String,Integer> spots=new HashMap<>(); // How far every page was scrolled.
    private boolean returning;
    private void update(){
        if(root==null || root.getWidth()==0 || isDestroyed()) return;
        int behind=prefs.getInt("backdrop",0),menu=prefs.getInt("menu",0);
        if(behind==1) root.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            new int[]{Ui.blend(Ui.BASE,Ui.ACCENT,.3f),Ui.BASE,Ui.blend(Ui.BASE,Ui.ACCENT,.12f)}));
        else if(behind==2 && art!=null) root.setBackground(Ui.backdrop(art));
        else root.setBackgroundColor(Ui.BASE);
        width=(int)(root.getWidth()/getResources().getDisplayMetrics().density);
        wide=width>=600;roomy=width>=860;
        boolean beside=wide && menu!=2;
        aside=beside?roomy?210:68:0;
        String now=page+id+tab+type+(page.equals("project")?shown.id:"");
        if(scroll!=null) spots.put(drawn,scroll.getScrollY());
        Integer spot=now.equals(drawn) || returning?spots.get(now):null;
        int keep=spot==null?0:spot;
        drawn=now;returning=false;
        LinearLayout frame=beside?Ui.row(this):Ui.column(this);
        if(beside) frame.setGravity(Gravity.TOP);
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body=Ui.column(this);
        Ui.pad(body,wide?26:14,wide?22:14);
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        if(job!=null) working(body);
        if(page.equals("browse")) browse(body);
        else if(page.equals("project")) details(body);
        else if(page.equals("settings")) settings(body);
        else if(page.equals("look")) appearance(body);
        else if(page.equals("instance")) instance(body);
        else library(body);
        if(beside){
            if(menu==0) Ui.add(frame,sidebar(),aside,Ui.FILL,0,0,0,0,0);
            Ui.add(frame,scroll,0,Ui.FILL,1,0,0,0,0);
            if(menu==1) Ui.add(frame,sidebar(),aside,Ui.FILL,0,0,0,0,0);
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

    private static final String[][] NAV={{"library","Library"},{"browse","Discover"},{"look","Customize"},{"settings","Settings"}};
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
        Ui.add(side,new View(this),Ui.FILL,0,1,0,0,0,0);
        Ui.add(side,account(roomy),Ui.FILL,52,0,0,0,0,0);
        return side;
    }
    private LinearLayout nav(String[] item,boolean label){
        boolean on=page.equals(item[0]) || (item[0].equals("browse") && page.equals("project")) || (item[0].equals("library") && page.equals("instance") && !roomy);
        LinearLayout r=Ui.row(this);
        r.setGravity(label?Gravity.CENTER_VERTICAL:Gravity.CENTER);
        r.setBackground(Ui.pressable(this,on?Ui.ACCENT_SOFT:0,12));
        if(label) Ui.pad(r,12,0);
        Ui.add(r,new Ui.Icon(this,item[0],on?Ui.ACCENT:Ui.TEXT),22,22,0,0,0,0,0);
        if(label) Ui.add(r,Ui.line(this,item[1],15,on?Ui.ACCENT:Ui.TEXT,true),Ui.WRAP,Ui.WRAP,0,12,0,0,0);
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
        TextView face=Ui.text(this,player==null?"":player.name.substring(0,1).toUpperCase(Locale.ROOT),16,Ui.ACCENT_INK,true);
        face.setGravity(Gravity.CENTER);
        if(player!=null){
            face.setBackground(Ui.shape(this,Ui.ACCENT,8));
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
    static final String CUSTOM="instances";
    /** Instances the player made or imported. The ids start with the time, so they sort by age. */
    private List<String> custom(){return new ArrayList<>(new TreeSet<>(prefs.getStringSet(CUSTOM,Collections.emptySet())));}
    /** The library: what the player made, and every version in use. Nothing that they did not ask for. */
    private List<String> shown(){
        List<String> all=custom();
        for(String v:VERSIONS) if(used(v)) all.add(v);
        // The very first start has one to begin with.
        if(all.isEmpty() && !prefs.getBoolean("bare",false)) all.add(BASE);
        all.sort((a,b)->Long.compare(seen(b),seen(a)));
        return all;
    }
    /** When it was played last, or made. Its id says that, see register. */
    private long seen(String v){
        long made=0;
        if(kind(v)<0) try{made=Long.parseLong(v.substring(1),36);}catch(NumberFormatException other){}
        return Math.max(made,prefs.getLong("played."+v,0));
    }
    /** Its name, and the loader when the name does not say. */
    private String full(String v){
        String name=title(v),loader=Mods.loaderName(target(v));
        return loader.equals("Fabric") || name.contains(loader)?name:name+" · "+loader;
    }
    private boolean used(String v){return prefs.contains("played."+v) || prefs.contains("label."+v) || holds(game(v),3);}
    /** Anything of the player's, also a mod that is turned off. Empty folders are made along the way. */
    private static boolean holds(File folder,int deep){
        File[] inside=folder.listFiles();
        if(inside!=null) for(File f:inside) if(f.isFile() || deep>0 && holds(f,deep-1)) return true;
        return false;
    }
    /** The chosen one is always one that is there. */
    private void fallBack(){
        List<String> all=shown();
        if(!all.contains(id)) select(all.isEmpty()?BASE:all.get(0));
    }
    private String[] titles(List<String> ids){
        String[] names=new String[ids.size()];
        for(int i=0;i<names.length;i++) names[i]=full(ids.get(i));
        return names;
    }
    private void select(String v){
        if(kind(v)<0 && !custom().contains(v)) v=BASE;
        id=v;version=minecraft(v);target=target(v);
        prefs.edit().putString("version",v).apply();
    }
    private String target(String v){return Mods.target(minecraft(v),Mods.loaderOf(game(v)));}
    private String minecraft(String v){return kind(v)>=0?v:prefs.getString("mc."+v,BASE);}
    private String register(String name,String minecraft,File ready) throws IOException {
        String made="i"+Long.toString(System.currentTimeMillis(),36);
        File to=game(made);
        if(ready==null?!new File(to,"mods").mkdirs():!ready.renameTo(to)) throw new IOException("Could not create the game folder");
        Set<String> list=new HashSet<>(prefs.getStringSet(CUSTOM,Collections.emptySet()));
        list.add(made);
        prefs.edit().putStringSet(CUSTOM,list).putString("mc."+made,minecraft).putString("label."+made,name).commit();
        return made;
    }
    private static final String PART=".new";
    /** An import or a deletion that the headset or the player stopped half way. */
    private void clearLeftovers(){
        final File part=game(PART),file=new File(getCacheDir(),"import");
        store.submit(()->{
            Packs.delete(part);Packs.delete(file);
            File[] gone=part.getParentFile().listFiles((folder,name)->name.startsWith(".gone")); // See discard.
            if(gone!=null) for(File one:gone) Packs.delete(one);
        });
    }
    private String title(String v){return prefs.getString("label."+v,"Minecraft "+minecraft(v));}
    /** The instance's picture: the pack's icon or a block. */
    private View face(String v){
        File icon=new File(game(v),"icon.png");
        if(!prefs.contains("icon."+v) && icon.isFile()){
            Bitmap image=icons.get(icon.getPath());
            if(image==null && (image=BitmapFactory.decodeFile(icon.getPath()))!=null) icons.put(icon.getPath(),image);
            if(image!=null){
                FrameLayout holder=new FrameLayout(this);
                show(holder,image);
                return holder;
            }
        }
        return new Ui.Block(this,prefs.getInt("icon."+v,kind(v)>=0?block(v):(v.hashCode()&0x7fffffff)%14));
    }
    /** The instances, for choosing where something goes. */
    private LinearLayout picker(){
        List<String> ids=shown();
        return Ui.dropdown(this,"Choose instance",titles(ids),ids.indexOf(id),Ui.CARD,i->{select(ids.get(i));update();});
    }
    private File game(String v){return new File(getFilesDir(),"instances/"+v);}
    private File modFolder(){return new File(game(id),"mods");}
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
    /** Behind the last visit, once there is something to tell. */
    private String total(String v){
        long minutes=prefs.getLong("time."+v,0)/60000;
        return minutes<1?"":"  ·  "+(minutes<60?minutes+" min":minutes<600?minutes/60+" h "+minutes%60+" min":minutes/60+" h")+" in total";
    }
    private static String ago(long at){
        long now=System.currentTimeMillis();
        String said=android.text.format.DateUtils.getRelativeTimeSpanString(at,now,android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
        return now-at<android.text.format.DateUtils.WEEK_IN_MILLIS?said.toLowerCase(Locale.ROOT):said; // A month keeps its capital.
    }
    static int kind(String v){return Arrays.asList(VERSIONS).indexOf(v);}
    /** The picture of a version. Players know the old ones, so newer versions get the next free ones. */
    static int block(String v){int age=kind(v)-kind(BASE);return age<0?13-age:age;}
    private void openInstance(String v){
        select(v);
        page="instance";update();
    }
    private LinearLayout playButton(boolean large){
        LinearLayout b=Ui.button(this,"play",opening?"Starting…":busy?"Signing in…":"Play",Ui.ACCENT,Ui.ACCENT_INK,()->play(false,null));
        if(large) Ui.pad(b,28,0);
        b.setContentDescription("Play "+title(id));
        return b;
    }
    private LinearLayout modeChoice(){
        if(!Mods.flies(version)) return Ui.choice(this,new String[]{"Window"},0,i->notifyUser("VR comes to Minecraft "+version+" when Vivecraft does. Until then use 26.3."));
        return Ui.choice(this,new String[]{"Window","VR"},vr?1:0,i->{
            vr=i==1;prefs.edit().putBoolean("vr",vr).apply();update();
        });
    }
    private void library(LinearLayout body){
        fallBack();
        FrameLayout hero=new FrameLayout(this);
        hero.addView(new Ui.Banner(this,art),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout front=roomy?Ui.row(this):Ui.column(this);
        front.setGravity(roomy?Gravity.BOTTOM:Gravity.BOTTOM|Gravity.START);
        Ui.pad(front,wide?24:16,wide?22:16);
        LinearLayout name=Ui.column(this);
        List<String> all=shown();
        boolean none=all.isEmpty();
        Ui.add(name,Ui.text(this,none?"Your library is empty":prefs.contains("played."+id)?"Jump back in":"Ready to play",13,0xffd5dde4,true),Ui.WRAP,Ui.WRAP,0,0,0,0,2);
        Ui.add(name,Ui.line(this,none?"Add a version to play":title(id),wide?30:24,0xffffffff,true),Ui.WRAP,Ui.WRAP,0,0,0,0,2);
        Ui.add(name,Ui.line(this,none?"Pick a Minecraft version and a mod loader.":Mods.loaderName(target)+" "+version+(Mods.flies(version)?"  ·  ":"  ·  No VR yet  ·  ")+played(id)+total(id),13.5f,0xffd5dde4,false),Ui.WRAP,Ui.WRAP,0,0,0,0,none?0:12);
        if(!none && several(version)) Ui.add(name,loaderChoice(),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        if(roomy) Ui.add(front,name,0,Ui.WRAP,1,0,0,16,0);
        else Ui.add(front,name,Ui.FILL,Ui.WRAP,0,0,0,0,12);
        LinearLayout act=Ui.row(this);
        if(none) Ui.add(act,Ui.button(this,"plus","Add version",Ui.ACCENT,Ui.ACCENT_INK,this::createSheet),Ui.WRAP,46,0,0,0,0,0);
        else{
            Ui.add(act,modeChoice(),Ui.WRAP,Ui.WRAP,0,0,0,10,0);
            Ui.add(act,playButton(true),Ui.WRAP,46,0,0,0,0,0);
        }
        Ui.add(front,act,Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        hero.addView(front,new FrameLayout.LayoutParams(-1,-1));
        Ui.add(body,hero,Ui.FILL,wide?(roomy?250:298):288,0,0,0,0,24);

        trouble(body);
        int room=width-aside-(wide?52:28);
        recent(body,room);
        LinearLayout head=Ui.row(this);
        Ui.add(head,Ui.line(this,"Instances",19,Ui.BRIGHT,true),0,Ui.WRAP,1,2,0,8,0);
        Ui.add(head,Ui.button(this,"import","Import",Ui.RAISED,Ui.BRIGHT,this::importSheet),Ui.WRAP,40,0,0,0,8,0);
        Ui.add(head,Ui.button(this,"plus","Add version",Ui.ACCENT,Ui.ACCENT_INK,this::createSheet),Ui.WRAP,40,0,0,0,0,0);
        Ui.add(body,head,Ui.FILL,Ui.WRAP,0,0,0,0,12);
        List<View> cards=new ArrayList<>();
        for(String v:all) cards.add(card(v));
        if(player==null && !auth.remembered()) cards.add(demoCard()); // For those without an account.
        grid(body,cards,prefs.getInt("list",0)==1?1:Math.max(1,Math.min(3,room/(wide?270:300))));
    }
    private void grid(LinearLayout body,List<View> cards,int columns){
        for(int i=0;i<cards.size();i+=columns){
            LinearLayout r=Ui.row(this);
            for(int j=0;j<columns;j++){
                View c=i+j<cards.size()?cards.get(i+j):new Space(this); // A plain View would fill the page.
                Ui.add(r,c,0,Ui.WRAP,1,j==0?0:7,0,j==columns-1?0:7,0);
            }
            Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        }
    }
    /** Minecraft can open a world by itself since 1.20. */
    private static boolean opens(String minecraft){return !minecraft.startsWith("1.18") && !minecraft.startsWith("1.19");}
    /** The worlds played last, one tap away. */
    private void recent(LinearLayout body,int room){
        List<File> worlds=new ArrayList<>();
        final Map<File,String> from=new HashMap<>();
        for(String v:shown()) if(opens(minecraft(v))) for(File w:worlds(v)){worlds.add(w);from.put(w,v);}
        if(worlds.isEmpty()) return;
        worlds.sort((a,b)->Long.compare(new File(b,"level.dat").lastModified(),new File(a,"level.dat").lastModified()));
        Ui.add(body,Ui.line(this,"Continue playing",19,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,2,0,0,12);
        int columns=room>=700?3:room>=460?2:1;
        List<View> cards=new ArrayList<>();
        for(File w:worlds.subList(0,Math.min(columns==1?2:columns,worlds.size()))){
            final String v=from.get(w);
            LinearLayout c=tile(scene(w),worldName(w),title(v),"Played "+ago(new File(w,"level.dat").lastModified()));
            Ui.add(c,new Ui.Icon(this,"play",Ui.ACCENT),24,24,0,8,0,0,0);
            c.setContentDescription("Play world "+w.getName());
            Ui.click(c,()->{select(v);play(false,"world:"+w.getName());});
            cards.add(c);
        }
        grid(body,cards,columns);
        Ui.add(body,new View(this),Ui.FILL,10,0,0,0,0,0);
    }
    /** The picture Minecraft takes of a world, or a block. */
    private View scene(File world){
        File picture=new File(world,"icon.png");
        String key=picture.getPath()+picture.lastModified();
        Bitmap image=icons.get(key);
        if(image==null && picture.isFile() && (image=BitmapFactory.decodeFile(picture.getPath()))!=null) icons.put(key,image);
        if(image==null) return new Ui.Block(this,(world.getName().hashCode()&0x7fffffff)%3);
        FrameLayout holder=new FrameLayout(this);
        show(holder,image);
        return holder;
    }
    private LinearLayout tile(View icon,String name,String detail,String more){
        LinearLayout c=Ui.row(this);
        c.setBackground(Ui.pressable(this,Ui.CARD,14));
        Ui.pad(c,14,14);
        FrameLayout back=new FrameLayout(this);
        back.setBackground(Ui.shape(this,Ui.SIDE,12));
        int inset=dp(8);
        back.setPadding(inset,inset,inset,inset);
        back.addView(icon);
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
        LinearLayout c=tile(face(v),title(v),Mods.loaderName(target(v))+" "+minecraft(v),count==0?played(v):count+(count==1?" world":" worlds")+"  ·  "+played(v));
        c.setContentDescription("Open "+title(v));
        Ui.click(c,()->openInstance(v));
        LinearLayout start=Ui.button(this,"play",null,0,Ui.ACCENT,()->{select(v);play(false,null);});
        start.setContentDescription("Start "+title(v));
        Ui.pad(start,9,0);
        Ui.add(c,start,Ui.WRAP,42,0,4,0,0,0);
        LinearLayout more=Ui.button(this,"more",null,0,Ui.DIM,()->{select(v);optionSheet();});
        more.setContentDescription("Options for "+title(v));
        Ui.pad(more,7,0);
        Ui.add(c,more,Ui.WRAP,42,0,0,0,-6,0);
        return c;
    }
    private View demoCard(){
        LinearLayout c=tile(new Ui.Block(this,13),"Play demo","Trial world  ·  "+version,"No account needed");
        Ui.click(c,()->play(true,null));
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
        icon.addView(face(id));
        int size=wide?76:56;
        Ui.add(top,icon,size,size,0,0,0,14,0);
        LinearLayout name=Ui.column(this);
        Ui.add(name,Ui.line(this,title(id),wide?24:19,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,3);
        Ui.add(name,Ui.line(this,Mods.loaderName(target)+" "+version+"  ·  "+played(id)+total(id),13,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(top,name,0,Ui.WRAP,1,0,0,8,0);
        LinearLayout more=Ui.button(this,"more",null,Ui.CARD,Ui.TEXT,this::optionSheet);
        more.setContentDescription("Instance options");
        Ui.pad(more,11,0);
        Ui.add(top,more,Ui.WRAP,42,0,0,0,roomy?10:0,0);
        LinearLayout act=Ui.row(this);
        Ui.add(act,modeChoice(),Ui.WRAP,Ui.WRAP,0,0,0,10,0);
        Ui.add(act,playButton(wide),wide?Ui.WRAP:0,44,wide?0:1,0,0,0,0);
        if(roomy) Ui.add(top,act,Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,top,Ui.FILL,Ui.WRAP,0,0,0,0,16);
        if(!roomy) Ui.add(body,act,wide?Ui.WRAP:Ui.FILL,Ui.WRAP,0,0,0,0,16);
        trouble(body);
        boolean flat=width-aside>=780;
        LinearLayout bar=flat?Ui.row(this):Ui.column(this);
        String[] tabs={"mods","packs","worlds","servers","shots"};
        HorizontalScrollView strip=new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout choice=Ui.choice(this,new String[]{"Mods","Resource packs","Worlds","Servers","Screenshots"},Arrays.asList(tabs).indexOf(tab),i->{
            tab=tabs[i];update();
        });
        strip.addView(choice);
        final View chosen=choice.getChildAt(Arrays.asList(tabs).indexOf(tab));
        strip.post(()->strip.scrollTo(Math.max(0,chosen.getRight()-strip.getWidth()+dp(60)),0));
        Ui.add(bar,strip,flat?0:Ui.FILL,Ui.WRAP,flat?1:0,0,0,flat?10:0,flat?0:10);
        LinearLayout add=Ui.row(this);
        boolean files=tab.equals("mods") || tab.equals("packs");
        if(files){
            Ui.add(add,Ui.button(this,"import","From file",Ui.RAISED,Ui.BRIGHT,()->pick(tab.equals("mods")?MOD:PACK)),Ui.WRAP,40,0,0,0,8,0);
            Ui.add(add,Ui.button(this,"plus","Add",Ui.RAISED,Ui.BRIGHT,()->discover(tab.equals("mods")?0:2)),Ui.WRAP,40,0,0,0,0,0);
        }
        else if(tab.equals("worlds")) Ui.add(add,Ui.button(this,"import","Import world",Ui.RAISED,Ui.BRIGHT,this::worldSheet),Ui.WRAP,40,0,0,0,0,0);
        else if(tab.equals("servers")) Ui.add(add,Ui.button(this,"plus","Add server",Ui.RAISED,Ui.BRIGHT,()->serverSheet(null)),Ui.WRAP,40,0,0,0,0,0);
        if(add.getChildCount()>0) Ui.add(bar,add,Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,bar,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        if(tab.equals("worlds")) worldList(body);
        else if(tab.equals("servers")) serverList(body);
        else if(tab.equals("shots")) shotList(body);
        else if(tab.equals("packs")) packList(body);
        else modList(body);
    }
    private void optionSheet(){
        Ui.sheet(this,title(id),(box,d)->{
            option(box,d,"edit","Edit","Name and picture",this::rename);
            option(box,d,"copy","Duplicate","A second instance with the same mods, settings and worlds",this::duplicate);
            option(box,d,"export","Export","A zip that also opens in Prism Launcher",()->save(game(id),clean(title(id))+".zip"));
            option(box,d,"trash","Delete","Removes it with its mods, settings, worlds and game files",this::discard);
        });
    }
    /** Files of a running game change while they are read, and it writes deleted ones again. */
    private boolean playing(){
        List<ActivityManager.RunningAppProcessInfo> running=getSystemService(ActivityManager.class).getRunningAppProcesses();
        if(running!=null) for(ActivityManager.RunningAppProcessInfo p:running) if(p.processName.endsWith(":openjdk")){
            notifyUser("Close Minecraft first.");
            return true;
        }
        return false;
    }
    private void duplicate(){
        if(playing()) return;
        final File from=game(id),part=game(PART);
        final String minecraft=version,name=title(id)+" copy",old=id;
        start("Copying "+title(id),progress->{
            try{
                Packs.delete(part);
                new File(from,"mods").mkdirs();
                Packs.copy(from,part,progress);
                final String made=register(name,minecraft,part);
                if(prefs.contains("icon."+old) || kind(old)>=0) prefs.edit().putInt("icon."+made,prefs.getInt("icon."+old,block(old))).apply();
                runOnUiThread(()->{if(!isDestroyed()){select(made);page="instance";}});
                return name+" is ready.";
            }finally{Packs.delete(part);}
        });
    }
    private static String clean(String name){return Packs.clean(name);}
    /** Ask where a zip of this world or game folder goes. */
    private void save(File what,String name){
        if(playing()) return;
        prefs.edit().putString("saving",what.getPath()).putString("saving.name",title(id)).putString("saving.version",target).apply();
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);}
        catch(ActivityNotFoundException e){notifyUser("No file picker available.");}
    }
    private void saved(Uri to){
        final File from=new File(prefs.getString("saving",""));
        final String name=prefs.getString("saving.name",""),minecraft=prefs.getString("saving.version",BASE);
        final boolean world=new File(from,"level.dat").isFile();
        start("Saving "+(world?from.getName():name),progress->{
            boolean done=false;
            try(OutputStream out=getContentResolver().openOutputStream(to,"wt")){
                if(out==null) throw new IOException("Could not write there");
                if(world) Packs.saveWorld(from,out,progress);else Packs.saveInstance(from,name,minecraft,out,progress);
                done=true;
            }finally{
                // Half a zip looks like a backup and is none.
                if(!done) try{android.provider.DocumentsContract.deleteDocument(getContentResolver(),to);}catch(Exception kept){}
            }
            return (world?from.getName():name)+" is saved.";
        });
    }
    private void discover(int what){type=what;topic=0;page="browse";update();}
    private void packList(LinearLayout body){
        File folder=new File(game(id),"resourcepacks");
        File[] found=folder.listFiles(f->!f.getName().startsWith(".") && (f.isDirectory() || f.getName().endsWith(".zip")));
        if(found==null || found.length==0){
            empty(body,"image","No resource packs yet","Find textures, fonts and sounds for Minecraft "+version+".","Browse resource packs",()->discover(2));
            return;
        }
        Arrays.sort(found);
        Set<String> active=Mods.packsOn(game(id));
        for(File f:found){
            String name=f.getName().replaceAll("\\.zip$","");
            boolean on=active.contains("file/"+f.getName());
            LinearLayout r=item(body,f.isFile()?cover(f,()->Mods.icon(f),letter(name)):letter(name),name,on?"On":"Off");
            Ui.add(r,Ui.toggle(this,name,on,()->{
                if(playing()) return;
                if(!Mods.started(game(id))){notifyUser("Start this instance once first. Minecraft makes its options then.");return;}
                try{Mods.pack(game(id),f.getName(),!on);}catch(IOException e){notifyUser("Could not change Minecraft's options.");}
                update();
            }),52,38,0,0,0,2,0);
            LinearLayout trash=Ui.button(this,"trash",null,0,Ui.RED,()->confirm("Remove "+name+"?","The resource pack is deleted from "+title(id)+".","Remove",()->{Packs.delete(f);update();}));
            trash.setContentDescription("Remove "+name);
            Ui.pad(trash,10,0);
            Ui.add(r,trash,Ui.WRAP,38,0,0,0,0,0);
        }
    }
    private void confirm(String title,String detail,String action,Runnable run){
        Ui.sheet(this,title,(box,d)->{
            Ui.add(box,Ui.text(this,detail,14.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",Ui.RAISED,Ui.BRIGHT,d::dismiss),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,action,Ui.RED,0xff26040b,()->{d.dismiss();run.run();}),Ui.WRAP,42,0,0,0,0,0);
        });
    }
    private void discard(){
        if(playing()) return;
        if(!installing.isEmpty() || job!=null){notifyUser("Wait until the downloads are done.");return;}
        final String gone=id,files=target;
        int count=worlds(gone).length;
        // Another instance may play with the same game files.
        boolean shared=false;
        for(String v:shown()) shared|=!v.equals(gone) && target(v).equals(files);
        final boolean alone=!shared;
        store.submit(()->{
            long room=alone?Storage.size(this,files):0;
            runOnUiThread(()->{
                if(isDestroyed()) return;
                confirm("Delete "+title(gone)+"?","Its mods, settings and "+(count==0?"files":count==1?"1 world":count+" worlds")+" are deleted from this headset. This cannot be undone."
                    +(room>5_000_000?" The downloaded game files go as well, which frees "+Storage.words(room)+".":""),"Delete",()->{
                    Set<String> list=new HashSet<>(prefs.getStringSet(CUSTOM,Collections.emptySet()));
                    list.remove(gone);
                    prefs.edit().putBoolean("bare",true).putStringSet(CUSTOM,list).remove("mc."+gone).remove("label."+gone).remove("icon."+gone).remove("played."+gone).remove("time."+gone).commit();
                    // Out of the way at once, as the library looks at what is there.
                    final File folder=game(gone),away=game(".gone"+System.nanoTime());
                    final boolean moved=folder.renameTo(away);
                    store.submit(()->{
                        Packs.delete(moved?away:folder);
                        if(alone) Packs.delete(Storage.folder(this,files));
                        runOnUiThread(()->{if(!isDestroyed()){measured=null;fallBack();update();}});
                    });
                    fallBack();
                    go("library");
                });
            });
        });
    }
    private void createSheet(){
        final String[] pick={shown().isEmpty()?BASE:version,Mods.loader(target)};
        Ui.sheet(this,"Add version",(box,d)->{
            LinearLayout choice=Ui.column(this);
            versions(choice,pick);
            Ui.add(box,choice,Ui.FILL,Ui.WRAP,0,0,0,0,14);
            EditText input=field("Name, if you like");
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
            Ui.add(box,input,Ui.FILL,46,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",Ui.RAISED,Ui.BRIGHT,d::dismiss),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Add",Ui.ACCENT,Ui.ACCENT_INK,()->{
                String name=input.getText().toString().trim();
                try{
                    String made=register(name.isEmpty()?(pick[1].equals("fabric")?"Minecraft":Mods.LOADER_NAMES[Arrays.asList(Mods.LOADERS).indexOf(pick[1])])+" "+pick[0]:name,pick[0],null);
                    Mods.loader(game(made),pick[1]);
                    prefs.edit().putInt("icon."+made,block(pick[0])).apply();
                    d.dismiss();tab="mods";openInstance(made);
                }catch(IOException e){notifyUser(e.getMessage()+".");}
            }),Ui.WRAP,42,0,0,0,0,0);
        });
    }
    /** All versions at a glance, in groups. First the mod loader, when there is a second place in pick, as it decides what there is. */
    private void versions(LinearLayout box,String[] pick){
        box.removeAllViews();
        Runnable again=()->box.post(()->versions(box,pick));
        if(pick.length>1){
            Ui.add(box,Ui.text(this,"Mod loader",13,Ui.DIM,true),Ui.WRAP,Ui.WRAP,0,0,0,0,6);
            Ui.add(box,Ui.choice(this,Mods.LOADER_NAMES,Arrays.asList(Mods.LOADERS).indexOf(pick[1]),i->{
                pick[1]=Mods.LOADERS[i];
                if(!Mods.loads(pick[0],pick[1])) for(String v:VERSIONS) if(Mods.loads(v,pick[1])){pick[0]=v;break;}
                again.run();
            }),Ui.WRAP,Ui.WRAP,0,0,0,0,14);
        }
        Ui.add(box,Ui.text(this,"Minecraft version",13,Ui.DIM,true),Ui.WRAP,Ui.WRAP,0,0,0,0,6);
        LinearLayout line=null;
        String group="";
        int free=0;
        for(String v:VERSIONS) if(pick.length<2 || Mods.loads(v,pick[1])){
            String family=v.startsWith("1.")?v.split("[.]")[0]+"."+v.split("[.]")[1]:v.split("[.]")[0];
            if(!family.equals(group) || free==0){
                for(;free>0;free--) Ui.add(line,new Space(this),0,38,1,0,0,6,0);
                free=4;
                line=Ui.row(this);
                Ui.add(line,Ui.text(this,family.equals(group)?"":family,14,Ui.DIM,true),42,Ui.WRAP,0,0,0,4,0);
                Ui.add(box,line,Ui.FILL,Ui.WRAP,0,0,0,0,6);
                group=family;
            }
            boolean on=v.equals(pick[0]);
            TextView chip=Ui.line(this,v,14,on?Ui.ACCENT:Ui.BRIGHT,on);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(Ui.pressable(this,on?Ui.ACCENT_SOFT:Ui.RAISED,9));
            chip.setContentDescription("Minecraft "+v);
            chip.setSelected(on);
            Ui.click(chip,()->{pick[0]=v;again.run();});
            Ui.add(line,chip,0,38,1,0,0,6,0);
            free--;
        }
        for(;free>0;free--) Ui.add(line,new Space(this),0,38,1,0,0,6,0);
        if(pick.length>1) Ui.add(box,Ui.text(this,Mods.flies(pick[0])?"Plays in a window and in VR. The game files are downloaded at the first start.":"Only in a window. Vivecraft is not out for it yet.",13,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,6,0,0);
    }

    // ---- Import
    private static final int WORLD=8,WORLD_FOLDER=9,INSTANCE=10,MOD=11,PACK=12,COVER=13,MIC=14,SAVE=15;
    private final ExecutorService store=Executors.newSingleThreadExecutor();
    private String job;
    private TextView jobText;
    private void working(LinearLayout body){
        LinearLayout r=Ui.row(this);
        r.setBackground(Ui.shape(this,Ui.CARD,12));
        Ui.pad(r,14,10);
        ProgressBar wait=new ProgressBar(this);
        wait.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        Ui.add(r,wait,26,26,0,0,0,12,0);
        jobText=Ui.add(r,Ui.line(this,job,14,Ui.BRIGHT,true),0,Ui.WRAP,1,0,0,0,0);
        Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,14);
    }
    private interface Work{String run(java.util.function.Consumer<String> progress) throws Exception;}
    /** One long job at a time, away from sign-in and the screen. It returns what to tell the player. */
    private void start(String name,Work work){
        if(job!=null){notifyUser("Wait until this is done: "+job);return;}
        job=name;update();
        store.submit(()->{
            String result;
            try{result=work.run(step->runOnUiThread(()->{
                if(job==null) return;
                job=name+"  ·  "+step;
                if(jobText!=null) jobText.setText(job);
            }));}
            catch(Packs.Unversioned ask){result=null;}
            catch(Exception e){result=(e instanceof IOException && e.getMessage()!=null?e.getMessage():"This file could not be imported")+".";}
            final String text=result;
            runOnUiThread(()->{job=null;if(isDestroyed()) return;if(text!=null) notifyUser(text);update();});
        });
    }
    private void pick(int what){
        Intent ask=what==WORLD_FOLDER?new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE):
            new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(what==COVER?"image/*":"*/*");
        try{startActivityForResult(ask,what);}
        catch(ActivityNotFoundException e){notifyUser("No file picker available.");}
    }
    private void option(LinearLayout box,Dialog d,String icon,String name,String detail,int what){option(box,d,icon,name,detail,()->pick(what));}
    private void option(LinearLayout box,Dialog d,String icon,String name,String detail,Runnable run){
        LinearLayout r=Ui.row(this);
        r.setBackground(Ui.pressable(this,Ui.RAISED,12));
        Ui.pad(r,14,11);
        Ui.add(r,new Ui.Icon(this,icon,Ui.ACCENT),24,24,0,0,0,14,0);
        LinearLayout t=Ui.column(this);
        Ui.add(t,Ui.text(this,name,15,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,1);
        Ui.add(t,Ui.text(this,detail,12.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(r,t,0,Ui.WRAP,1,0,0,0,0);
        r.setContentDescription(name);
        Ui.click(r,()->{d.dismiss();run.run();});
        Ui.add(box,r,Ui.FILL,Ui.WRAP,0,0,0,0,10);
    }
    private void importSheet(){
        Ui.sheet(this,"Import",(box,d)->{
            option(box,d,"mods","Instance or modpack","A .mrpack, a Prism or MultiMC export, or a zipped .minecraft folder",INSTANCE);
            option(box,d,"world","World from a zip","Goes into "+title(id),WORLD);
            option(box,d,"folder","World from a folder","The folder with level.dat in it. Goes into "+title(id),WORLD_FOLDER);
        });
    }
    private void worldSheet(){
        Ui.sheet(this,"Import world",(box,d)->{
            option(box,d,"world","World from a zip","One or more Java Edition worlds",WORLD);
            option(box,d,"folder","World from a folder","The folder with level.dat in it",WORLD_FOLDER);
        });
    }
    private static String unsettled(Packs.Pack pack){
        if(pack.off.isEmpty()) return ".";
        List<String> few=pack.off.subList(0,Math.min(3,pack.off.size()));
        return ". Turned off because they can't run here: "+String.join(", ",few)+(pack.off.size()>3?" and "+(pack.off.size()-3)+" more.":".");
    }
    private String finish(Packs.Pack pack,File part,Bitmap icon) throws IOException {
        new File(part,"mods").mkdirs();
        if(icon!=null) try(OutputStream out=new FileOutputStream(new File(part,"icon.png"))){icon.compress(Bitmap.CompressFormat.PNG,100,out);}
        String name=pack.name.trim().isEmpty()?"Imported":pack.name.trim();
        final String made=register(name.length()>40?name.substring(0,40).trim():name,pack.version,part);
        runOnUiThread(()->{if(!isDestroyed()){select(made);tab="mods";page="instance";}});
        return name+" is ready"+unsettled(pack);
    }
    private void importInstance(Uri uri,File file,String name,String minecraft){
        final File part=game(PART);
        start("Importing "+name,progress->{
            boolean keep=false;
            try{
                if(uri!=null){
                    progress.accept("Reading the file");
                    Packs.copy(getContentResolver(),uri,file);
                }
                Packs.delete(part);
                return finish(Packs.open(file,name,part,minecraft,progress),part,null);
            }catch(Packs.Unversioned ask){
                keep=true;
                runOnUiThread(()->askVersion(file,name));
                throw ask;
            }finally{
                Packs.delete(part);
                if(!keep) file.delete();
            }
        });
    }
    private void askVersion(File file,String name){
        final String[] pick={version};
        if(isDestroyed()) return;
        Ui.sheet(this,"Which Minecraft is this for?",(box,d)->{
            Ui.add(box,Ui.text(this,"This game folder does not say. Its mods only work with the right version.",14.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,12);
            LinearLayout choice=Ui.column(this);
            versions(choice,pick);
            Ui.add(box,choice,Ui.FILL,Ui.WRAP,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Import",Ui.ACCENT,Ui.ACCENT_INK,()->{d.dismiss();importInstance(null,file,name,pick[0]);}),Ui.WRAP,42,0,0,0,0,0);
        });
    }
    private void imported(int what,Uri uri){
        final File saves=new File(game(id),"saves"),folder=new File(game(id),what==MOD?"mods":"resourcepacks");
        final File file=new File(getCacheDir(),"import");
        final String into=title(id),on=target;
        final ContentResolver from=getContentResolver();
        if(what==COVER){
            start("Setting the cover",progress->{
                Bitmap image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(from,uri),(decoder,info,source)->{
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int most=Math.max(info.getSize().getWidth(),info.getSize().getHeight());
                    if(most>1920) decoder.setTargetSize(Math.max(1,info.getSize().getWidth()*1920/most),Math.max(1,info.getSize().getHeight()*1920/most));
                });
                try(OutputStream out=openFileOutput("cover.jpg",0)){image.compress(Bitmap.CompressFormat.JPEG,90,out);}
                prefs.edit().putInt("cover",1).commit();
                runOnUiThread(this::look);
                return null;
            });
        }else if(what==INSTANCE){
            final String name=Packs.name(from,uri);
            importInstance(uri,file,name,null);
        }else start(what==MOD || what==PACK?"Adding a file":"Importing a world",progress->{
            if(what==WORLD || what==WORLD_FOLDER){
                List<String> names;
                if(what==WORLD_FOLDER) names=Packs.folder(from,uri,saves);
                else try{
                    Packs.copy(from,uri,file);
                    names=Packs.worlds(file,Packs.name(from,uri),saves);
                }finally{file.delete();}
                runOnUiThread(()->{tab="worlds";page="instance";});
                return (names.size()==1?names.get(0)+" is":names.size()+" worlds are")+" in "+into+" now.";
            }
            String name=Packs.name(from,uri);
            if(!name.endsWith(what==MOD?".jar":".zip")) throw new IOException(what==MOD?"Mods are .jar files":"Resource packs are .zip files");
            if(!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not create the folder");
            File target=Packs.inside(folder,name),part=new File(folder,".import.part");
            try{
                Packs.copy(from,uri,part);
                if(what==MOD){
                    Mods.Installed mod=Mods.describe(part);
                    if(!mod.fits(on)) throw new IOException("This is not a "+Mods.loaderName(on)+" mod for Minecraft "+Mods.minecraft(on)
                        +(mod.loaders.isEmpty()?"":". It is for "+Mods.loaderNames(mod.loaders)));
                    if("vivecraft".equals(mod.id)) throw new IOException(Mods.flies(version)?"Vivecraft is already included":"Vivecraft will come with an update of VoxyQuest");
                }
                Mods.place(part,target,what==MOD);
            }finally{part.delete();}
            return name+" added to "+into+".";
        });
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
        TextView t=Ui.text(this,name.isEmpty()?"?":name.substring(0,1).toUpperCase(Locale.ROOT),18,0xffffffff,true);
        t.setGravity(Gravity.CENTER);
        int[] tones={0xff3b5d8a,0xff6a4a86,0xff2f6f5b,0xff8a5a3b,0xff7a3f52};
        t.setBackground(Ui.shape(this,tones[(name.hashCode()&0x7fffffff)%tones.length],10));
        return t;
    }
    // ---- Mods of an instance
    private final Set<String> asked=new HashSet<>();
    /** Learn from Modrinth what these files are. The page is drawn again once that is known. */
    private void identify(List<File> files,String on){
        List<File> open=new ArrayList<>();
        StringBuilder about=new StringBuilder(id).append('/').append(on);
        for(File f:files) if(Mods.unknown(f,on)){open.add(f);about.append('/').append(f.getName()).append(f.lastModified());}
        if(open.isEmpty() || !asked.add(about.toString())) return;
        final String request=about.toString();
        web.submit(()->{
            boolean known=true;
            try{Mods.ask(open,on);}catch(Exception offline){known=false;}
            final boolean ok=known;
            runOnUiThread(()->{
                if(ok && (page.equals("instance") || page.equals("browse") || page.equals("project"))) update();
                // Offline now. Ask again the next time the page opens, but not in a loop.
                if(!ok) new android.os.Handler(getMainLooper()).postDelayed(()->asked.remove(request),20000);
            });
        });
    }
    private static List<File> files(List<Mods.Installed> mods){
        List<File> files=new ArrayList<>();
        for(Mods.Installed m:mods) files.add(m.file);
        return files;
    }
    private View face(Mods.Installed m){
        View letter=letter(m.name);
        return m.icon==null?letter:cover(m.file,()->Mods.icon(m),letter);
    }
    /** A picture that comes out of a file, read away from the screen. */
    private View cover(File file,Callable<Bitmap> read,View until){
        FrameLayout holder=new FrameLayout(this);
        holder.addView(until);
        final String key=file.getPath()+file.lastModified();
        Bitmap ready=icons.get(key);
        if(ready!=null){show(holder,ready);return holder;}
        web.submit(()->{
            Bitmap image=read.call();
            if(image==null) return null;
            keep(key,image);
            runOnUiThread(()->show(holder,image));
            return null;
        });
        return holder;
    }
    /** Fabric, Forge or NeoForge. Each has mods of its own, the worlds stay. */
    private static boolean several(String version){return Mods.loads(version,"forge") || Mods.loads(version,"neoforge");}
    /** Only the loaders that this version has. */
    private LinearLayout loaderChoice(){
        final List<String> here=new ArrayList<>(),names=new ArrayList<>();
        for(int i=0;i<Mods.LOADERS.length;i++) if(Mods.loads(version,Mods.LOADERS[i])){here.add(Mods.LOADERS[i]);names.add(Mods.LOADER_NAMES[i]);}
        return Ui.choice(this,names.toArray(new String[0]),here.indexOf(Mods.loader(target)),i->{
            if(!here.get(i).equals(Mods.loader(target))) changeLoader(id,here.get(i));
        });
    }
    private void changeLoader(String v,String next){
        if(!installing.isEmpty() || job!=null){notifyUser("Wait until the downloads are done.");return;}
        if(playing()) return;
        try{Mods.loader(game(v),next);}catch(IOException e){notifyUser(e.getMessage()+".");}
        select(v);update();
    }
    private void loaderRow(LinearLayout body){
        if(!several(version)) return;
        LinearLayout r=Ui.row(this);
        if(wide) Ui.add(r,Ui.text(this,"Mod loader",13.5f,Ui.TEXT,false),Ui.WRAP,Ui.WRAP,0,2,0,12,0);
        Ui.add(r,loaderChoice(),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,10);
    }
    private String filter="",filtered="";
    private void modList(LinearLayout body){
        if(!filtered.equals(id)){filter="";filtered=id;}
        loaderRow(body);
        List<Mods.Installed> mods=Mods.list(modFolder());
        identify(files(mods),target);
        List<Mods.Installed> old=new ArrayList<>();
        for(Mods.Installed m:mods) if(Mods.newer(m.file,target)!=null) old.add(m);
        if(!old.isEmpty()){
            LinearLayout r=Ui.row(this);
            r.setBackground(Ui.shape(this,Ui.ACCENT_SOFT,12));
            Ui.pad(r,14,10);
            Ui.add(r,new Ui.Icon(this,"update",Ui.ACCENT),22,22,0,0,0,12,0);
            Ui.add(r,Ui.line(this,old.size()==1?"1 mod has an update":old.size()+" mods have updates",14.5f,Ui.BRIGHT,true),0,Ui.WRAP,1,0,0,10,0);
            Ui.add(r,Ui.button(this,null,"Update all",Ui.ACCENT,Ui.ACCENT_INK,()->update(old)),Ui.WRAP,38,0,0,0,0,0);
            Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,8);
        }
        final Map<View,String> rows=new LinkedHashMap<>();
        if(mods.size()>8){
            EditText find=field("Find in "+mods.size()+" mods");
            find.setText(filter);
            find.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            find.addTextChangedListener(new android.text.TextWatcher(){
                @Override public void beforeTextChanged(CharSequence t,int a,int b,int c){}
                @Override public void onTextChanged(CharSequence t,int a,int b,int c){}
                @Override public void afterTextChanged(android.text.Editable t){filter=t.toString();sift(rows);}
            });
            Ui.add(body,find,Ui.FILL,44,0,0,0,0,8);
        }
        if(Mods.flies(version)){
            LinearLayout vive=item(body,letter("Vivecraft"),"Vivecraft","1.3.19  ·  VR support, always on");
            Ui.add(vive,new Ui.Icon(this,"check",Ui.ACCENT),22,22,0,0,0,16,0);
            rows.put(vive,"vivecraft");
        }
        final File game=game(id);
        Set<String> resting=Mods.resting(game,target,mods);
        for(Mods.Installed m:mods){
            boolean rests=m.enabled && resting.contains(m.id);
            Mods.Build next=Mods.newer(m.file,target);
            LinearLayout r=item(body,face(m),m.name,(m.version.isEmpty()?"":m.version+"  ·  ")
                +(rests?(Mods.alwaysOwn(version)?"Resting, does not work with "+version+" here yet":"Resting, Voxy GLES draws the world faster"):(m.fits(target)?"":"Not a "+Mods.loaderName(target)+" mod  ·  ")+(m.enabled?"On":"Off"))+(next==null?"":"  ·  "+brief(next.number)+" is out"));
            final String project=Mods.project(m.file);
            if(project!=null){
                r.setBackground(Ui.pressable(this,Ui.CARD,12));
                r.setContentDescription("About "+m.name);
                Ui.click(r,()->{
                    Mods.Project p=new Mods.Project();
                    p.id=p.slug=project;p.title=m.name;p.summary=p.icon="";
                    type=0;open(p);
                });
            }
            rows.put(r,m.name.toLowerCase(Locale.ROOT)+" "+m.file.getName().toLowerCase(Locale.ROOT));
            if("sodium".equals(m.id) && !Mods.alwaysOwn(version) && (rests || m.enabled && Mods.sodiumDraws(game)))
                Ui.add(r,Ui.button(this,null,rests?"Use Sodium":"Use Voxy GLES",Ui.RAISED,Ui.BRIGHT,()->{
                    try{Mods.sodiumDraws(game,rests);}catch(IOException e){notifyUser("Could not change this mod.");}
                    update();
                }),Ui.WRAP,38,0,0,0,6,0);
            if(!m.enabled) for(int i=0;i<2;i++) r.getChildAt(i).setAlpha(.55f);
            if(installing.contains("update/"+m.file)) Ui.add(r,Ui.text(this,"Updating…",13,Ui.TEXT,true),Ui.WRAP,Ui.WRAP,0,0,0,6,0);
            else{
                if(next!=null){
                    LinearLayout b=Ui.button(this,"update",wide?"Update":null,Ui.RAISED,Ui.ACCENT,()->update(Collections.singletonList(m)));
                    b.setContentDescription("Update "+m.name);
                    Ui.add(r,b,Ui.WRAP,38,0,0,0,6,0);
                }
                Ui.add(r,Ui.toggle(this,m.name,m.enabled,()->{
                    if(!Mods.toggle(m)) notifyUser("Could not change this mod.");
                    update();
                }),52,38,0,0,0,2,0);
                LinearLayout trash=Ui.button(this,"trash",null,0,Ui.RED,()->remove(m));
                trash.setContentDescription("Remove "+m.name);
                Ui.pad(trash,10,0);
                Ui.add(r,trash,Ui.WRAP,38,0,0,0,0,0);
            }
        }
        sift(rows);
        if(mods.isEmpty()) empty(body,"mods","No extra mods yet","Find mods that work with "+Mods.loaderName(target)+" "+version+".","Find mods",()->discover(0));
    }
    /** mc1.21.11-0.8.15-fabric is 0.8.15 to a player who has chosen both already. */
    private String brief(String number){
        String s=number.replaceAll("(?i)(mc|minecraft)?[-_+]?"+java.util.regex.Pattern.quote(version)+"(?![0-9.])|fabric|neoforge|forge","").replaceAll("[-_+]{2,}","-").replaceAll("^[-_+]+|[-_+]+$","");
        return s.matches(".*[0-9].*")?s:number;
    }
    private void sift(Map<View,String> rows){
        String want=filter.trim().toLowerCase(Locale.ROOT);
        for(Map.Entry<View,String> r:rows.entrySet()) r.getKey().setVisibility(r.getValue().contains(want)?View.VISIBLE:View.GONE);
    }
    /** One after another, away from the screen. */
    private void update(List<Mods.Installed> mods){
        final String on=target;
        final int[] left={mods.size(),0};
        final List<String> failed=new ArrayList<>();
        for(Mods.Installed m:mods){
            final String key="update/"+m.file;
            final Mods.Build next=Mods.newer(m.file,on);
            if(next==null || !installing.add(key)){left[0]--;continue;}
            worker.submit(()->{
                String error=null;
                // An update before this one may have brought it along.
                try{if(m.file.isFile()) Mods.update(m,next,on);}
                catch(Exception e){error=m.name+": "+(e instanceof IOException && e.getMessage()!=null?e.getMessage():"could not be updated")+".";}
                final String text=error;
                runOnUiThread(()->{
                    installing.remove(key);
                    if(text==null) left[1]++;else failed.add(text);
                    if(--left[0]==0) notifyUser(failed.isEmpty()?left[1]==1?m.name+" is up to date.":left[1]+" mods updated.":
                        failed.size()==1?failed.get(0):failed.size()+" mods could not be updated. "+failed.get(0));
                    update();
                });
            });
        }
        update();
    }
    private void remove(Mods.Installed m){
        confirm("Remove "+m.name+"?","The mod file is deleted from "+title(id)+".","Remove",()->{
            if(!m.file.delete()) notifyUser("Could not remove this mod.");
            update();
        });
    }
    private void worldList(LinearLayout body){
        File[] found=worlds(id);
        for(final File w:found){
            final String name=w.getName();
            String real=worldName(w);
            LinearLayout r=item(body,scene(w),real,mode(w)+"Played "+ago(new File(w,"level.dat").lastModified())+(real.equals(name)?"":"  ·  Folder "+name));
            if(opens(version)){
                LinearLayout b=Ui.button(this,"play",wide?"Play":null,Ui.RAISED,Ui.BRIGHT,()->play(false,"world:"+name));
                b.setContentDescription("Play world "+name);
                Ui.add(r,b,Ui.WRAP,38,0,0,0,6,0);
            }
            LinearLayout back=Ui.button(this,"export",wide?"Back up":null,Ui.RAISED,Ui.BRIGHT,()->save(w,clean(name)+".zip"));
            back.setContentDescription("Back up "+name);
            Ui.add(r,back,Ui.WRAP,38,0,0,0,2,0);
            LinearLayout trash=Ui.button(this,"trash",null,0,Ui.RED,()->{
                if(!playing()) confirm("Delete "+real+"?",(real.equals(name)?"The world":"The world in the folder "+name)+" is deleted from this headset. This cannot be undone. Back it up first if you want to keep it.","Delete",()->{
                    store.submit(()->{Packs.delete(w);runOnUiThread(()->{if(!isDestroyed()) update();});});
                });
            });
            trash.setContentDescription("Delete "+name);
            Ui.pad(trash,10,0);
            Ui.add(r,trash,Ui.WRAP,38,0,0,0,0,0);
        }
        if(found.length==0) empty(body,"world","No worlds yet","Worlds you create in "+title(id)+" show up here. You can also bring one from your computer.","Import a world",this::worldSheet);
    }
    private final Map<String,Nbt.Group> levels=new HashMap<>();
    private Nbt.Group level(File world){
        File file=new File(world,"level.dat");
        String key=file.getPath()+file.lastModified();
        Nbt.Group data=levels.get(key);
        if(data==null){
            Nbt.Group all=null;
            try{all=Nbt.read(file).group("Data");}catch(IOException | RuntimeException unreadable){}
            data=new Nbt.Group();
            // The rest can be large.
            if(all!=null) for(String k:new String[]{"LevelName","GameType","hardcore"}) if(all.containsKey(k)) data.put(k,all.get(k));
            levels.put(key,data);
        }
        return data;
    }
    /** The name the player gave the world. The folder may have another one. */
    private String worldName(File world){
        String name=level(world).text("LevelName").replaceAll("\u00a7.","").trim();
        return name.isEmpty()?world.getName():name;
    }
    private String mode(File world){
        Nbt.Group l=level(world);
        int kind=l.number("GameType",-1);
        return l.number("hardcore",0)!=0?"Hardcore  ·  ":kind<0 || kind>3?"":new String[]{"Survival","Creative","Adventure","Spectator"}[kind]+"  ·  ";
    }

    // ---- Servers
    private final Map<String,Servers.Status> told=new HashMap<>();
    private final Set<String> calling=new HashSet<>();
    private void serverList(LinearLayout body){
        List<String[]> servers=Servers.list(game(id));
        for(String[] one:servers){
            final String address=one[1],name=one[0].trim().isEmpty()?address:one[0].replaceAll("\u00a7.","");
            Servers.Status s=told.get(address);
            if((s==null || System.currentTimeMillis()-s.at>60000) && Servers.valid(address) && calling.add(address)) web.submit(()->{
                Servers.Status now=Servers.ask(address);
                runOnUiThread(()->{
                    calling.remove(address);told.put(address,now);
                    if(page.equals("instance") && tab.equals("servers")) update();
                });
            });
            String icon=s!=null && s.icon!=null?s.icon:one[2];
            LinearLayout r=item(body,flag(icon,name),name,s==null?address+(Servers.valid(address)?"  ·  Asking…":""):s.online==null?address+"  ·  No answer":
                s.online+"  ·  "+s.delay+" ms"+(s.about.isEmpty()?"":"  ·  "+s.about));
            LinearLayout b=Ui.button(this,"play",wide?"Join":null,Ui.RAISED,Ui.BRIGHT,()->{
                if(Servers.valid(address)) play(false,"server:"+address);
                else notifyUser("Join this server from inside Minecraft.");
            });
            b.setContentDescription("Join "+name);
            Ui.add(r,b,Ui.WRAP,38,0,0,0,2,0);
            LinearLayout edit=Ui.button(this,"edit",null,0,Ui.TEXT,()->serverSheet(one));
            edit.setContentDescription("Edit "+name);
            Ui.pad(edit,10,0);
            Ui.add(r,edit,Ui.WRAP,38,0,0,0,0,0);
            LinearLayout trash=Ui.button(this,"trash",null,0,Ui.RED,()->{
                if(!playing()) confirm("Remove "+name+"?","It disappears from Minecraft's server list too.","Remove",()->server(address,null,null));
            });
            trash.setContentDescription("Remove "+name);
            Ui.pad(trash,10,0);
            Ui.add(r,trash,Ui.WRAP,38,0,0,0,0,0);
        }
        if(servers.isEmpty()) empty(body,"server","No servers yet","Servers you add here or in Minecraft show up here, one tap away.","Add server",()->serverSheet(null));
    }
    private View flag(String icon,String name){
        final String start="data:image/png;base64,";
        String data=icon==null?"":icon.startsWith(start)?icon.substring(start.length()):icon;
        if(data.isEmpty() || data.length()>200000) return letter(name);
        Bitmap image=icons.get(data);
        if(image==null) try{
            byte[] raw=android.util.Base64.decode(data,android.util.Base64.DEFAULT);
            if((image=BitmapFactory.decodeByteArray(raw,0,raw.length))!=null) keep(data,image);
        }catch(IllegalArgumentException damaged){}
        if(image==null) return letter(name);
        FrameLayout holder=new FrameLayout(this);
        show(holder,image);
        return holder;
    }
    private void server(String old,String name,String address){
        try{Servers.put(game(id),old,name,address);}
        catch(IOException | RuntimeException e){notifyUser("Could not change the server list.");}
        update();
    }
    private void serverSheet(String[] old){
        if(playing()) return;
        Ui.sheet(this,old==null?"Add server":"Edit server",(box,d)->{
            EditText name=field("Name"),address=field("Address, like play.example.com");
            address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
            if(old!=null){name.setText(old[0]);address.setText(old[1]);}
            Ui.add(box,name,Ui.FILL,48,0,0,0,0,10);
            Ui.add(box,address,Ui.FILL,48,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",Ui.RAISED,Ui.BRIGHT,d::dismiss),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Save",Ui.ACCENT,Ui.ACCENT_INK,()->{
                String where=address.getText().toString().trim(),what=name.getText().toString().trim();
                if(!Servers.valid(where)){notifyUser("Type the address, like play.example.com or 192.168.1.5:25565.");return;}
                d.dismiss();
                server(old==null?null:old[1],what.isEmpty()?where:what,where);
            }),Ui.WRAP,42,0,0,0,0,0);
        });
    }

    // ---- Screenshots
    private void shotList(LinearLayout body){
        File[] found=new File(game(id),"screenshots").listFiles(f->f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".png"));
        if(found==null || found.length==0){
            empty(body,"image","No screenshots yet","Pictures you take in Minecraft with F2 or Vivecraft's camera show up here.",null,null);
            return;
        }
        Arrays.sort(found,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        int columns=Math.max(2,Math.min(5,(width-aside-28)/210));
        for(int i=0;i<Math.min(found.length,60);i+=columns){
            LinearLayout r=Ui.row(this);
            for(int j=0;j<columns;j++){
                View one=new Space(this);
                if(i+j<found.length){
                    final File f=found[i+j];
                    View blank=new View(this);
                    blank.setBackground(Ui.shape(this,Ui.CARD,10));
                    one=cover(f,()->Mods.picture(f,560),blank);
                    one.setContentDescription("Screenshot "+f.getName());
                    Ui.click(one,()->shotSheet(f));
                }
                Ui.add(r,one,0,130,1,j==0?0:5,0,j==columns-1?0:5,0);
            }
            Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,10);
        }
        if(found.length>60) Ui.add(body,Ui.text(this,"The 60 newest of "+found.length,13,Ui.DIM,false),Ui.WRAP,Ui.WRAP,0,2,0,0,0);
    }
    private void shotSheet(File f){
        Ui.sheet(this,android.text.format.DateFormat.getMediumDateFormat(this).format(new Date(f.lastModified())),(box,d)->{
            Bitmap small=icons.get(f.getPath()+f.lastModified());
            ImageView v=new ImageView(this);
            v.setAdjustViewBounds(true);
            if(small!=null) v.setImageBitmap(small);
            Ui.add(box,v,Ui.FILL,small==null?230:Ui.WRAP,0,0,0,0,0);
            web.submit(()->{
                Bitmap large=Mods.picture(f,1600);
                if(large!=null) runOnUiThread(()->v.setImageBitmap(large));
                return null;
            });
            LinearLayout b=Ui.buttons(box);
            LinearLayout trash=Ui.button(this,"trash",null,0,Ui.RED,()->{d.dismiss();confirm("Delete this screenshot?","It is deleted from this headset.","Delete",()->{f.delete();update();});});
            trash.setContentDescription("Delete screenshot");
            Ui.add(b,trash,Ui.WRAP,42,0,0,0,4,0);
            Ui.add(b,Ui.button(this,null,"Use as cover",Ui.RAISED,Ui.BRIGHT,()->{d.dismiss();imported(COVER,Uri.fromFile(f));}),Ui.WRAP,42,0,0,0,8,0);
            Ui.add(b,Ui.button(this,"download","Save",Ui.ACCENT,Ui.ACCENT_INK,()->{d.dismiss();export(f);}),Ui.WRAP,42,0,0,0,0,0);
        });
    }
    /** Into the headset's own pictures, where every app finds it. */
    private void export(File f){
        store.submit(()->{
            ContentValues about=new ContentValues();
            about.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,f.getName());
            about.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"image/png");
            about.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Pictures/VoxyQuest");
            String said="Saved in Pictures, VoxyQuest.";
            Uri to=null;
            try{
                to=getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,about);
                if(to==null) throw new IOException();
                try(OutputStream out=getContentResolver().openOutputStream(to)){java.nio.file.Files.copy(f.toPath(),out);}
            }catch(IOException | RuntimeException e){
                if(to!=null) getContentResolver().delete(to,null,null);
                said="Could not save the picture.";
            }
            final String text=said;
            runOnUiThread(()->notifyUser(text));
        });
    }

    // ---- What went wrong last time
    private Trouble trouble;
    private void diagnose(){
        final String last=prefs.getString("last","");
        long since=prefs.getLong("played."+last,0);
        trouble=null;
        if(since==0) return;
        final File log=new File(getDir(ClientActivity.storage(target(last)),0),"logs/latest.log"),folder=game(last);
        final long after=Math.max(since,prefs.getLong("fine."+last,0)+1);
        web.submit(()->{
            Trouble found=Trouble.find(folder,log,after);
            if(found!=null) runOnUiThread(()->{if(!isDestroyed()){trouble=found;update();}});
        });
    }
    private void settled(){
        String last=prefs.getString("last","");
        if(trouble!=null) prefs.edit().putLong("fine."+last,trouble.at).apply();
        trouble=null;update();
    }
    private void trouble(LinearLayout body){
        final Trouble t=trouble;
        if(t==null || !id.equals(prefs.getString("last",""))) return;
        LinearLayout c=Ui.card(this);
        Ui.pad(c,16,14);
        LinearLayout top=Ui.row(this);
        Ui.add(top,new Ui.Icon(this,"warning",Ui.RED),22,22,0,0,0,12,0);
        Ui.add(top,Ui.line(this,t.title,16,Ui.BRIGHT,true),0,Ui.WRAP,1,0,0,8,0);
        LinearLayout close=Ui.button(this,"close",null,0,Ui.TEXT,this::settled);
        close.setContentDescription("Dismiss");
        Ui.pad(close,10,0);
        Ui.add(top,close,Ui.WRAP,36,0,0,0,0,0);
        Ui.add(c,top,Ui.FILL,Ui.WRAP,0,0,0,0,6);
        Ui.add(c,Ui.text(this,t.text,13.5f,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,12);
        LinearLayout act=Ui.row(this);
        if(t.missing!=null && Mods.blocked(t.missing,target)==null) Ui.add(act,Ui.button(this,"download","Install "+t.missing,Ui.ACCENT,Ui.ACCENT_INK,()->{
            Mods.Project p=new Mods.Project();
            p.id=p.slug=p.title=t.missing;p.summary=p.icon="";
            type=0;settled();
            install(p,t.missing+"/"+id);
        }),Ui.WRAP,40,0,0,0,8,0);
        else if(t.mod!=null && t.mod.file.isFile()) Ui.add(act,Ui.button(this,null,"Turn off "+t.mod.name,Ui.ACCENT,Ui.ACCENT_INK,()->{
            if(!Mods.toggle(t.mod)) notifyUser("Could not change this mod.");
            settled();
        }),Ui.WRAP,40,0,0,0,8,0);
        Ui.add(act,Ui.button(this,"log","Details",Ui.RAISED,Ui.BRIGHT,()->Ui.sheet(this,t.title,(box,d)->{
            TextView words=Ui.text(this,t.report.length()>12000?t.report.substring(0,12000):t.report,11.5f,Ui.TEXT,false);
            words.setTypeface(Typeface.MONOSPACE);words.setTextIsSelectable(true);
            Ui.add(box,words,Ui.FILL,Ui.WRAP,0,0,0,0,0);
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,"copy","Copy",Ui.RAISED,Ui.BRIGHT,()->getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Report",t.report))),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Close",Ui.ACCENT,Ui.ACCENT_INK,d::dismiss),Ui.WRAP,42,0,0,0,0,0);
        })),Ui.WRAP,40,0,0,0,0,0);
        Ui.add(c,act,Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,c,Ui.FILL,Ui.WRAP,0,0,0,0,16);
    }
    private void empty(LinearLayout body,String icon,String title,String detail,String action,Runnable run){
        LinearLayout box=Ui.card(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.pad(box,20,30);
        Ui.add(box,new Ui.Icon(this,icon,Ui.DIM),40,40,0,0,0,0,12);
        Ui.add(box,Ui.text(this,title,16.5f,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,4);
        TextView t=Ui.add(box,Ui.text(this,detail,13.5f,Ui.TEXT,false),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        t.setGravity(Gravity.CENTER);
        if(action!=null) Ui.add(box,Ui.button(this,null,action,Ui.ACCENT,Ui.ACCENT_INK,run),Ui.WRAP,42,0,0,16,0,0);
        Ui.add(body,box,Ui.FILL,Ui.WRAP,0,0,4,0,0);
    }
    private void rename(){
        final int[] block={-1};
        Ui.sheet(this,"Edit "+title(id),(box,d)->{
            EditText input=field("Minecraft "+version);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(28)});
            input.setText(title(id));input.selectAll();
            Ui.add(box,input,Ui.FILL,48,0,0,0,0,14);
            List<View> tiles=new ArrayList<>();
            for(int i=0;i<14;i++){
                if(i%7==0) Ui.add(box,Ui.row(this),Ui.FILL,50,0,0,0,0,4);
                final int kind=i;
                Ui.Block tile=new Ui.Block(this,i);
                tile.setPadding(0,0,0,0);
                tile.setContentDescription("Block "+(i+1));
                tile.setBackground(Ui.pressable(this,0,10));
                Ui.click(tile,()->{
                    block[0]=kind;
                    for(int j=0;j<tiles.size();j++) tiles.get(j).setBackground(Ui.pressable(this,j==kind?Ui.ACCENT_SOFT:0,10));
                });
                tiles.add(tile);
                Ui.add((LinearLayout)box.getChildAt(box.getChildCount()-1),tile,0,46,1,2,0,2,0);
            }
            LinearLayout b=Ui.buttons(box);
            Ui.add(b,Ui.button(this,null,"Cancel",Ui.RAISED,Ui.BRIGHT,d::dismiss),Ui.WRAP,42,0,0,0,10,0);
            Ui.add(b,Ui.button(this,null,"Save",Ui.ACCENT,Ui.ACCENT_INK,()->{
                String name=input.getText().toString().trim();
                SharedPreferences.Editor save=prefs.edit().putString("label."+id,name.isEmpty()?null:name);
                if(block[0]>=0) save.putInt("icon."+id,block[0]);
                save.apply();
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
    private int type,topic,sort=0;
    private String packsFor; // Modpacks of this Minecraft version, or of every one.
    private boolean last; // No more results.
    private boolean searching;
    private int searchTicket;
    private List<Mods.Project> results=new ArrayList<>();
    private final Set<String> installing=new HashSet<>();
    private final Map<String,Bitmap> icons=new ConcurrentHashMap<>();
    private String wantedVersion(){return type==1?packsFor:type==0?target:version;}
    private String request(){return type+"/"+topic+"/"+sort+"/"+wantedVersion()+"/"+query;}
    private void search(boolean more){
        final int ticket=++searchTicket,what=type,order=sort,from=more?results.size():0;
        final String words=query,on=wantedVersion(),about=topic==0?null:Mods.topics(type)[topic-1];
        searching=true;problem=null;found=request();
        if(!more) results=new ArrayList<>();
        web.submit(()->{
            List<Mods.Project> list=null;String error=null;
            try{list=Mods.search(what,words,on,about,order,from);}
            catch(Exception e){error="Could not reach Modrinth. Check your connection.";}
            final List<Mods.Project> hits=list;final String failed=error;
            runOnUiThread(()->{
                if(ticket!=searchTicket) return;
                searching=false;problem=failed;
                last=hits==null || hits.size()<Mods.PAGE;
                if(hits!=null) results.addAll(hits);
                if(page.equals("browse")) update();
            });
        });
    }
    private static String[] names(String first,String[] slugs){
        String[] out=new String[slugs.length+1];
        out[0]=first;
        for(int i=0;i<slugs.length;i++){
            String t=slugs[i].equals("8x-")?"8x or lower":slugs[i].equals("512x+")?"512x or higher":slugs[i].replace('-',' ');
            out[i+1]=t.substring(0,1).toUpperCase(Locale.ROOT)+t.substring(1);
        }
        return out;
    }
    /** The installed file of a project in this instance, or null. */
    private File owned(String project){
        File found=null;
        for(File f:here()) if(project.equals(Mods.project(f)) && (found==null || f.getName().endsWith(".jar"))) found=f;
        return found;
    }
    private List<File> here(){
        if(type==0) return files(Mods.list(modFolder()));
        File[] packs=type==1?null:new File(game(id),"resourcepacks").listFiles(f->f.isFile() && f.getName().endsWith(".zip") && !f.getName().startsWith("."));
        return packs==null?new ArrayList<>():Arrays.asList(packs);
    }
    /** Install, or how far that is. */
    private void offer(LinearLayout r,Mods.Project p,boolean label){
        String blocked=type==0?Mods.blocked(p.slug,target):null,key=p.id+"/"+(type==1?wantedVersion():id);
        File mine=type==1?null:owned(p.id);
        Mods.Installed old=null;
        if(mine!=null && type==0 && Mods.newer(mine,target)!=null) old=Mods.describe(mine);
        String state=blocked!=null?blocked:installing.contains(key) || old!=null && installing.contains("update/"+mine)?"Installing…":null;
        if(state!=null) Ui.add(r,Ui.text(this,state,13,blocked!=null?Ui.DIM:Ui.TEXT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        else if(old!=null){
            final List<Mods.Installed> one=Collections.singletonList(old);
            LinearLayout b=Ui.button(this,"update",label?"Update":null,Ui.RAISED,Ui.ACCENT,()->update(one));
            b.setContentDescription("Update "+p.title);
            Ui.add(r,b,Ui.WRAP,40,0,0,0,0,0);
        }else if(mine!=null) Ui.add(r,Ui.text(this,mine.getName().endsWith(".disabled")?"Turned off":"Installed",13.5f,Ui.ACCENT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        else{
            LinearLayout b=Ui.button(this,"download",label?"Install":null,Ui.ACCENT,Ui.ACCENT_INK,()->install(p,key));
            b.setContentDescription("Install "+p.title);
            Ui.add(r,b,Ui.WRAP,40,0,0,0,0,0);
        }
    }

    // ---- One project of Modrinth
    private Mods.Project shown;
    private Mods.Details about;
    private CharSequence story;
    private String missing;
    private String origin="browse";
    private void open(Mods.Project p){
        if(!page.equals("project")) origin=page;
        shown=p;about=null;story=null;missing=null;
        go("project");
        web.submit(()->{
            Mods.Details got=null;CharSequence text=null;
            try{got=Mods.details(p.id);text=Ui.markdown(got.body);}catch(Exception e){got=null;}
            final Mods.Details found=got;final CharSequence words=text;
            runOnUiThread(()->{
                if(shown!=p) return;
                about=found;story=words;
                // Opened from an installed file, which knows less.
                if(found!=null && p.summary.isEmpty()){p.title=found.title;p.slug=found.slug;p.summary=found.summary;p.icon=found.icon;p.downloads=found.downloads;}
                if(found==null) missing="Could not reach Modrinth. Check your connection.";
                if(page.equals("project")) update();
            });
        });
    }
    /** Any build for this Minecraft, for when the newest one makes trouble. */
    private void versionSheet(Mods.Project p){
        final int what=type;
        final String on=target,into=id;
        final File mine=owned(p.id);
        final Mods.Build have=mine==null?null:Mods.known(mine);
        Ui.sheet(this,p.title+" for "+on,(box,d)->{
            TextView wait=Ui.add(box,Ui.text(this,"Asking Modrinth…",14,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
            web.submit(()->{
                List<Mods.Build> all=null;
                try{all=Mods.builds(what,p.id,on);}catch(Exception e){}
                final List<Mods.Build> list=all;
                runOnUiThread(()->{
                    if(!d.isShowing()) return;
                    if(list==null || list.isEmpty()){wait.setText(list==null?"Could not reach Modrinth. Check your connection.":"No version for "+(what==0?Mods.loaderName(on)+" ":"Minecraft ")+Mods.minecraft(on)+".");return;}
                    box.removeView(wait);
                    for(Mods.Build b:list){
                        LinearLayout r=Ui.row(this);
                        boolean now=have!=null && have.id.equals(b.id);
                        r.setBackground(Ui.pressable(this,now?Ui.ACCENT_SOFT:Ui.RAISED,12));
                        Ui.pad(r,14,9);
                        LinearLayout t=Ui.column(this);
                        Ui.add(t,Ui.line(this,brief(b.number),14.5f,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,1);
                        String when="";
                        try{when="  ·  "+ago(java.time.Instant.parse(b.date).toEpochMilli());}catch(java.time.format.DateTimeParseException undated){}
                        Ui.add(t,Ui.line(this,(b.type.isEmpty()?"":b.type.substring(0,1).toUpperCase(Locale.ROOT)+b.type.substring(1))+when,12,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
                        Ui.add(r,t,0,Ui.WRAP,1,0,0,8,0);
                        if(now) Ui.add(r,new Ui.Icon(this,"check",Ui.ACCENT),20,20,0,0,0,0,0);
                        r.setContentDescription("Version "+b.number);
                        Ui.click(r,()->{d.dismiss();if(!now) install(p,p.id+"/"+into,()->Mods.install(what,b,on,new File(game(into),what==0?"mods":"resourcepacks")));});
                        Ui.add(box,r,Ui.FILL,Ui.WRAP,0,0,0,0,8);
                    }
                });
            });
        });
    }
    private void leave(){returning=true;go(origin);}
    private void details(LinearLayout body){
        final Mods.Project p=shown;
        if(type!=1) identify(here(),type==0?target:null);
        LinearLayout top=Ui.row(this);
        LinearLayout back=Ui.button(this,"back",null,0,Ui.TEXT,this::leave);
        back.setContentDescription("Back");
        Ui.pad(back,10,0);
        Ui.add(top,back,Ui.WRAP,40,0,-6,0,6,0);
        FrameLayout holder=new FrameLayout(this);
        holder.addView(letter(p.title));
        Ui.add(top,holder,wide?76:56,wide?76:56,0,0,0,14,0);
        picture(p,holder);
        LinearLayout name=Ui.column(this);
        Ui.add(name,Ui.line(this,p.title,wide?24:19,Ui.BRIGHT,true),Ui.FILL,Ui.WRAP,0,0,0,0,3);
        Ui.add(name,Ui.line(this,type==1?"Becomes its own instance":"For "+title(id),13,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(top,name,0,Ui.WRAP,1,0,0,12,0);
        if(type!=1 && about!=null && (type!=0 || Mods.blocked(p.slug,target)==null)) Ui.add(top,Ui.button(this,null,"Versions",Ui.RAISED,Ui.BRIGHT,()->versionSheet(p)),Ui.WRAP,40,0,0,0,10,0);
        offer(top,p,wide);
        Ui.add(body,top,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        Ui.add(body,Ui.text(this,p.summary,15,Ui.TEXT,false),Ui.FILL,Ui.WRAP,0,0,0,0,12);
        if(about==null){
            if(missing!=null) empty(body,"browse","No connection",missing,"Try again",()->open(p));
            else{
                ProgressBar wait=new ProgressBar(this);
                wait.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
                LinearLayout center=Ui.row(this);
                center.setGravity(Gravity.CENTER);
                Ui.add(center,wait,44,44,0,0,40,0,8);
                Ui.add(body,center,Ui.FILL,Ui.WRAP,0,0,0,0,0);
            }
            return;
        }
        StringBuilder facts=new StringBuilder(count(p.downloads)+" downloads  ·  "+count(about.followers)+" followers");
        try{facts.append("  ·  Updated ").append(ago(java.time.Instant.parse(about.updated).toEpochMilli()));}
        catch(java.time.format.DateTimeParseException undated){}
        for(String t:about.topics) facts.append("  ·  ").append(t.replace('-',' '));
        Ui.add(body,Ui.text(this,facts,13,Ui.DIM,false),Ui.FILL,Ui.WRAP,0,0,0,0,14);
        if(!about.shots.isEmpty()){
            LinearLayout strip=Ui.row(this);
            for(String url:about.shots){
                FrameLayout shot=new FrameLayout(this);
                shot.setBackground(Ui.shape(this,Ui.CARD,10));
                Ui.add(strip,shot,266,150,0,0,0,10,0);
                picture(url,shot,700);
            }
            HorizontalScrollView slide=new HorizontalScrollView(this);
            slide.setHorizontalScrollBarEnabled(false);
            slide.addView(strip);
            Ui.add(body,slide,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        }
        LinearLayout box=Ui.card(this);
        Ui.pad(box,18,16);
        TextView words=Ui.text(this,story,14.5f,Ui.TEXT,false);
        words.setLineSpacing(0,1.2f);
        words.setLinkTextColor(Ui.ACCENT);
        // A link in the text may lead to a device without a browser.
        words.setMovementMethod(new android.text.method.LinkMovementMethod(){
            @Override public boolean onTouchEvent(TextView v,android.text.Spannable t,MotionEvent e){
                try{return super.onTouchEvent(v,t,e);}
                catch(ActivityNotFoundException none){notifyUser("No browser available.");return true;}
            }
        });
        Ui.add(box,words,Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,box,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        final String page="https://modrinth.com/"+Mods.TYPES[type]+"/"+about.slug;
        LinearLayout foot=Ui.row(this);
        Ui.add(foot,Ui.button(this,"browse","Open on Modrinth",Ui.RAISED,Ui.BRIGHT,()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(page)));}
            catch(ActivityNotFoundException none){notifyUser("No browser available.");}
        }),Ui.WRAP,42,0,0,0,12,0);
        if(!about.license.isEmpty()) Ui.add(foot,Ui.line(this,"License: "+about.license.replace("LicenseRef-","").replace('-',' '),12.5f,Ui.DIM,false),0,Ui.WRAP,1,0,0,0,0);
        Ui.add(body,foot,Ui.FILL,Ui.WRAP,0,0,0,0,8);
    }
    private void browse(LinearLayout body){
        if(type!=1) identify(here(),type==0?target:null);
        if(!request().equals(found)) search(false);
        String[] kinds={"Mods","Modpacks","Resource packs"},what={"mods","modpacks","resource packs"};
        Ui.add(body,Ui.text(this,"Discover",wide?26:22,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,2);
        Ui.add(body,Ui.text(this,type==1?"From Modrinth. Each modpack becomes its own instance.":"From Modrinth.",13.5f,Ui.TEXT,false),Ui.WRAP,Ui.WRAP,0,0,0,0,14);
        LinearLayout tabs=Ui.row(this);
        Ui.add(tabs,Ui.choice(this,kinds,type,i->{type=i;topic=0;update();}),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,tabs,Ui.FILL,Ui.WRAP,0,0,0,0,10);
        if(type!=1){
            // One line says where it goes.
            LinearLayout goal=Ui.row(this);
            if(wide) Ui.add(goal,Ui.text(this,"Install into",13.5f,Ui.TEXT,false),Ui.WRAP,Ui.WRAP,0,2,0,10,0);
            Ui.add(goal,picker(),Ui.WRAP,40,0,0,0,10,0);
            if(type==0 && several(version)) Ui.add(goal,loaderChoice(),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
            else Ui.add(goal,Ui.text(this,Mods.loaderName(target)+" "+version,13.5f,Ui.DIM,false),Ui.WRAP,Ui.WRAP,0,0,0,0,0);
            HorizontalScrollView slide=new HorizontalScrollView(this);
            slide.setHorizontalScrollBarEnabled(false);
            slide.addView(goal);
            Ui.add(body,slide,Ui.FILL,Ui.WRAP,0,0,0,0,10);
        }
        LinearLayout bar=Ui.row(this);
        EditText input=field("Search "+what[type]);
        input.setContentDescription("Search "+what[type]);
        input.setText(query);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        Runnable run=()->{
            query=input.getText().toString().trim();
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
            update();
        };
        input.setOnEditorActionListener((v,action,key)->{
            if(action!=EditorInfo.IME_ACTION_SEARCH && (key==null || key.getAction()!=KeyEvent.ACTION_DOWN)) return false;
            run.run();return true;
        });
        Ui.add(bar,input,0,46,1,0,0,10,0);
        LinearLayout find=Ui.button(this,"search",null,Ui.ACCENT,Ui.ACCENT_INK,run);
        find.setContentDescription("Search");
        Ui.add(bar,find,Ui.WRAP,46,0,0,0,0,0);
        Ui.add(body,bar,Ui.FILL,Ui.WRAP,0,0,0,0,10);
        LinearLayout filters=Ui.row(this);
        if(type==1){
            LinearLayout on=Ui.button(this,null,packsFor==null?"Any version":"Minecraft "+packsFor,Ui.CARD,Ui.BRIGHT,()->{
                final String[] pick={packsFor==null?"":packsFor};
                Ui.sheet(this,"Modpacks for",(box,d)->{
                    LinearLayout choice=Ui.column(this);
                    versions(choice,pick);
                    Ui.add(box,choice,Ui.FILL,Ui.WRAP,0,0,0,0,0);
                    LinearLayout b=Ui.buttons(box);
                    Ui.add(b,Ui.button(this,null,"Any version",Ui.RAISED,Ui.BRIGHT,()->{d.dismiss();packsFor=null;update();}),Ui.WRAP,42,0,0,0,10,0);
                    Ui.add(b,Ui.button(this,null,"Show",Ui.ACCENT,Ui.ACCENT_INK,()->{d.dismiss();packsFor=pick[0].isEmpty()?null:pick[0];update();}),Ui.WRAP,42,0,0,0,0,0);
                });
            });
            Ui.add(filters,on,Ui.WRAP,40,0,0,0,8,0);
        }
        Ui.add(filters,Ui.dropdown(this,"Category",names("All categories",Mods.topics(type)),topic,Ui.CARD,i->{topic=i;update();}),Ui.WRAP,40,0,0,0,8,0);
        Ui.add(filters,Ui.dropdown(this,"Sort by",Mods.SORTS,sort,Ui.CARD,i->{sort=i;update();}),Ui.WRAP,40,0,0,0,8,0);
        if(topic!=0 || sort!=0 || !query.isEmpty()) Ui.add(filters,Ui.button(this,null,"Clear",0,Ui.ACCENT,()->{topic=0;sort=0;query="";update();}),Ui.WRAP,40,0,0,0,0,0);
        HorizontalScrollView strip=new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(filters);
        Ui.add(body,strip,Ui.FILL,Ui.WRAP,0,0,0,0,14);
        for(Mods.Project p:results) project(body,p);
        if(searching){
            ProgressBar wait=new ProgressBar(this);
            wait.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            LinearLayout center=Ui.row(this);
            center.setGravity(Gravity.CENTER);
            Ui.add(center,wait,44,44,0,0,results.isEmpty()?40:8,0,8);
            Ui.add(body,center,Ui.FILL,Ui.WRAP,0,0,0,0,0);
        }
        else if(problem!=null) empty(body,"browse","No connection",problem,"Try again",()->{search(!results.isEmpty());update();});
        else if(results.isEmpty()) empty(body,"search","No "+what[type]+" found","Try another name, category or version.",null,null);
        else if(!last){
            LinearLayout center=Ui.row(this);
            center.setGravity(Gravity.CENTER);
            Ui.add(center,Ui.button(this,null,"Show more",Ui.RAISED,Ui.BRIGHT,()->{search(true);update();}),Ui.WRAP,42,0,0,4,0,8);
            Ui.add(body,center,Ui.FILL,Ui.WRAP,0,0,0,0,0);
        }
    }
    private void project(LinearLayout body,Mods.Project p){
        LinearLayout r=Ui.row(this);
        r.setBackground(Ui.pressable(this,Ui.CARD,14));
        r.setContentDescription("About "+p.title);
        Ui.click(r,()->open(p));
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
        offer(r,p,wide);
        Ui.add(body,r,Ui.FILL,Ui.WRAP,0,0,0,0,10);
    }
    private static String count(int n){
        return n>=1000000?String.format(Locale.ROOT,"%.1fM",n/1e6):n>=1000?n/1000+"k":Integer.toString(n);
    }
    private void picture(Mods.Project p,FrameLayout holder){picture(p.icon,holder,220);}
    private void picture(String url,FrameLayout holder,int most){
        if(!url.startsWith("https://cdn.modrinth.com/")) return;
        Bitmap ready=icons.get(url);
        if(ready!=null){show(holder,ready);return;}
        web.submit(()->{
            Bitmap image=Mods.picture(url,most);
            if(image==null) return;
            keep(url,image);
            runOnUiThread(()->show(holder,image));
        });
    }
    private void keep(String key,Bitmap image){
        if(icons.size()>250) icons.clear();
        icons.put(key,image);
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
        if(type==1){installPack(p);return;}
        final int what=type;
        final String on=target;
        final File folder=new File(game(id),what==0?"mods":"resourcepacks");
        install(p,key,()->Mods.install(what,p.id,on,folder));
    }
    private void install(Mods.Project p,String key,Callable<Integer> work){
        if(!installing.add(key)) return;
        final int what=type;
        update();
        // One at a time, so two installs never write the same dependency.
        worker.submit(()->{
            String message;boolean done=false;
            try{
                int files=work.call();
                done=true;
                message=p.title+" installed"+(files>1?" with "+(files-1)+" more it needs.":".")+(what==2?" Turn it on in the instance's Resource packs.":"");
            }catch(Exception e){message=p.title+": "+(e instanceof IOException && e.getMessage()!=null?e.getMessage():"could not be installed")+".";}
            final String text=message;final boolean ok=done;
            runOnUiThread(()->{
                installing.remove(key);
                                notifyUser(text);update();
            });
        });
    }

    private void installPack(Mods.Project p){
        final File file=new File(getCacheDir(),"import"),part=game(PART);
        final String on=wantedVersion();
        start("Installing "+p.title,progress->{
            try{
                progress.accept("Getting the pack");
                Mods.pack(p.id,on,file);
                Packs.delete(part);
                Packs.Pack pack=Packs.open(file,p.title,part,null,progress);
                pack.name=p.title;
                return finish(pack,part,p.icon.isEmpty()?null:Mods.icon(p.icon));
            }finally{Packs.delete(part);file.delete();}
        });
    }

    // ---- Settings
    private static final int[] SIZES={85,100,115,130};
    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(base);
        int size=base.getSharedPreferences("home",0).getInt("size",100);
        if(size==100) return;
        android.content.res.Configuration scaled=new android.content.res.Configuration();
        scaled.densityDpi=base.getResources().getConfiguration().densityDpi*size/100;
        applyOverrideConfiguration(scaled);
    }
    /** A theme in the colours it would have. Accent is the button colour, -1 for the theme's own. */
    private Palette palette(int theme,int button){
        return Palette.of(theme,prefs.getInt("hue",265),prefs.getInt("strength",70),prefs.getInt("brightness",45),button);
    }
    /** Colours, shapes and pictures, as chosen on the Customize page. */
    private void look(){
        Palette colours=palette(prefs.getInt("theme",0),prefs.getInt("accent",-1));
        Ui.paint(colours);
        Ui.style(prefs.getInt("corners",1),prefs.getInt("font",0));
        getWindow().setStatusBarColor(Ui.SIDE);
        getWindow().setNavigationBarColor(Ui.SIDE);
        View frame=getWindow().getDecorView();
        frame.setSystemUiVisibility(colours.light?View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0);
        int cover=prefs.getInt("cover",0);
        art=null;
        if(cover==1) art=BitmapFactory.decodeFile(new File(getFilesDir(),"cover.jpg").getPath());
        else if(cover==0) try(InputStream stream=getAssets().open("meadow.webp")){art=BitmapFactory.decodeStream(stream);}
            catch(IOException missing){}
        update();
    }
    private void paint(String key,int value){prefs.edit().putInt(key,value).apply();look();}
    /** Themes as small pictures of the launcher. A tap changes the whole launcher. */
    private void themes(LinearLayout body){
        int now=prefs.getInt("theme",0),room=width-aside-(wide?52:28);
        int columns=Math.max(2,Math.min(5,room/170));
        LinearLayout r=null;
        for(int i=0;i<=Palette.THEMES.length || i%columns!=0;i++){
            if(i%columns==0) r=Ui.add(body,Ui.row(this),Ui.FILL,Ui.WRAP,0,0,0,0,10);
            View tile=new Space(this);
            if(i<=Palette.THEMES.length){
                // The player's own mix comes first.
                final int theme=i==0?Palette.CUSTOM:i-1;
                String name=i==0?"Your own":Palette.THEMES[theme];
                boolean on=theme==now;
                LinearLayout t=Ui.column(this);
                t.setBackground(Ui.pressable(this,on?Ui.ACCENT:Ui.CARD,12));
                Ui.pad(t,5,5);
                Ui.add(t,new Ui.Mini(this,palette(theme,on?prefs.getInt("accent",-1):-1)),Ui.FILL,84,0,0,0,0,0);
                LinearLayout foot=Ui.row(this);
                Ui.add(foot,Ui.line(this,name,14,on?Ui.ACCENT_INK:Ui.BRIGHT,true),0,Ui.WRAP,1,6,0,4,0);
                if(on) Ui.add(foot,new Ui.Icon(this,"check",Ui.ACCENT_INK),18,18,0,0,0,4,0);
                Ui.add(t,foot,Ui.FILL,30,0,0,3,0,0);
                t.setContentDescription(name+" theme");
                t.setSelected(on);
                Ui.click(t,()->{prefs.edit().putInt("theme",theme).remove("accent").apply();look();});
                tile=t;
            }
            Ui.add(r,tile,0,Ui.WRAP,1,i%columns==0?0:5,0,i%columns==columns-1?0:5,0);
        }
    }
    private void slider(LinearLayout box,String name,String key,int normal,int most,Ui.Slider.Shade shade,Ui.Mini mini){
        LinearLayout r=Ui.row(this);
        Ui.add(r,Ui.text(this,name,14,Ui.TEXT,true),96,Ui.WRAP,0,0,0,8,0);
        Ui.add(r,new Ui.Slider(this,name,prefs.getInt(key,normal),most,shade,value->{
            prefs.edit().putInt(key,value).apply();
            mini.show(palette(Palette.CUSTOM,prefs.getInt("accent",-1)));
        },this::look),0,44,1,0,0,0,0);
        Ui.add(box,r,Ui.FILL,Ui.WRAP,0,0,0,0,0);
    }
    /** The sliders of the player's own theme. The small picture follows the finger, the launcher the release. */
    private void mixer(LinearLayout body){
        LinearLayout box=Ui.card(this);
        Ui.pad(box,16,14);
        LinearLayout r=wide?Ui.row(this):Ui.column(this);
        Ui.Mini mini=new Ui.Mini(this,palette(Palette.CUSTOM,prefs.getInt("accent",-1)));
        LinearLayout bars=Ui.column(this);
        slider(bars,"Color","hue",265,360,v->Palette.hsv(v,.7f,.95f),mini);
        slider(bars,"Strength","strength",70,100,v->Palette.hsv(prefs.getInt("hue",265),v/100f*.8f,.8f),mini);
        slider(bars,"Brightness","brightness",45,100,v->Palette.of(Palette.CUSTOM,prefs.getInt("hue",265),prefs.getInt("strength",70),v,-1).base,mini);
        if(wide){
            Ui.add(r,mini,210,124,0,0,0,18,0);
            Ui.add(r,bars,0,Ui.WRAP,1,0,0,0,0);
        }else{
            Ui.add(r,mini,Ui.FILL,130,0,0,0,0,10);
            Ui.add(r,bars,Ui.FILL,Ui.WRAP,0,0,0,0,0);
        }
        Ui.add(box,r,Ui.FILL,Ui.WRAP,0,0,0,0,0);
        Ui.add(body,box,Ui.FILL,Ui.WRAP,0,0,0,0,10);
    }
    private void choice(LinearLayout body,String title,String detail,String key,int normal,String... names){
        setting(body,title,detail,Ui.choice(this,names,prefs.getInt(key,normal),i->paint(key,i)));
    }
    private void appearance(LinearLayout body){
        Ui.add(body,Ui.text(this,"Customize",wide?26:22,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,6);
        heading(body,"Theme");
        themes(body);
        if(prefs.getInt("theme",0)==Palette.CUSTOM) mixer(body);
        setting(body,"Buttons","The color of Play and everything selected.",
            Ui.dropdown(this,"Choose button color",Palette.BUTTONS,prefs.getInt("accent",-1)+1,Ui.RAISED,i->paint("accent",i-1)));
        heading(body,"Style");
        choice(body,"Corners","The shape of cards and buttons.","corners",1,"Square","Rounded","Round");
        setting(body,"Lettering","The font of the launcher.",
            Ui.dropdown(this,"Choose lettering",Ui.FONTS,prefs.getInt("font",0),Ui.RAISED,i->paint("font",i)));
        int size=0;
        while(size<SIZES.length-1 && SIZES[size]!=prefs.getInt("size",100)) size++;
        setting(body,"Size","Text and buttons in the launcher. The game has its own setting.",
            Ui.dropdown(this,"Choose size",new String[]{"Small","Normal","Large","Extra large"},size,Ui.RAISED,i->{
                if(job!=null || !installing.isEmpty()){notifyUser("Wait until the install is done.");return;}
                prefs.edit().putInt("size",SIZES[i]).putBoolean("reopen",true).commit();recreate();
            }));
        heading(body,"Layout");
        choice(body,"Menu","A narrow window always has it at the bottom.","menu",0,"Left","Right","Bottom");
        choice(body,"Instances","How the library shows them.","list",0,"Grid","List");
        heading(body,"Pictures");
        setting(body,"Cover picture","The picture at the top of the library.",
            Ui.dropdown(this,"Choose cover",prefs.getInt("cover",0)==1?new String[]{"Meadow","My own picture","Plain color","Choose another picture"}:
                new String[]{"Meadow","My own picture","Plain color"},prefs.getInt("cover",0),Ui.RAISED,i->{if(i%2==1) pick(COVER);else paint("cover",i);}));
        choice(body,"Background","What is behind every page. Cover uses your cover picture.","backdrop",0,"Plain","Glow","Cover");
        setting(body,"Start over","Back to the look the launcher came with. Nothing else changes.",
            Ui.button(this,null,"Reset look",Ui.RAISED,Ui.BRIGHT,()->{
                SharedPreferences.Editor e=prefs.edit();
                boolean sized=prefs.getInt("size",100)!=100;
                if(sized && (job!=null || !installing.isEmpty())){notifyUser("Wait until the install is done.");return;}
                for(String key:new String[]{"theme","accent","hue","strength","brightness","corners","font","size","menu","list","cover","backdrop"}) e.remove(key);
                if(sized){e.putBoolean("reopen",true).commit();recreate();}
                else{e.apply();look();}
            }));
    }
    private boolean microphone(){return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED;}
    private void appSettings(){
        try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
        catch(ActivityNotFoundException e){notifyUser("Open the headset's Settings, Apps, VoxyQuest, Permissions.");}
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code!=MIC) return;
        // Android stops asking after two refusals. Only its own settings page can change that.
        if(!microphone() && !shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO)) appSettings();
        update();
    }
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
    /** The game files on the headset with their size. Null until they are measured. */
    private LinkedHashMap<String,Long> measured;
    private boolean measuring;
    private void storage(LinearLayout body){
        if(measured==null){
            if(measuring) return;
            measuring=true;
            store.submit(()->{
                LinkedHashMap<String,Long> sizes=new LinkedHashMap<>();
                for(String t:Storage.targets(this)) sizes.put(t,Storage.size(this,t));
                runOnUiThread(()->{measuring=false;measured=sizes;if(page.equals("settings") && !sizes.isEmpty()) update();});
            });
            return;
        }
        if(measured.isEmpty()) return;
        heading(body,"Downloaded game files");
        List<String> used=new ArrayList<>();
        for(String v:shown()) used.add(target(v));
        for(Map.Entry<String,Long> one:measured.entrySet()){
            final String t=one.getKey(),name=Mods.loaderName(t)+" "+Mods.minecraft(t);
            LinearLayout trash=Ui.button(this,"trash",null,0,Ui.RED,()->{
                if(!playing()) confirm("Delete the files of "+name+"?","This frees "+Storage.words(one.getValue())+". Your worlds and mods stay. The files are downloaded again when you play it.","Delete",()->store.submit(()->{
                    Packs.delete(Storage.folder(this,t));
                    runOnUiThread(()->{measured=null;update();});
                }));
            });
            trash.setContentDescription("Delete files of "+name);
            Ui.pad(trash,10,0);
            setting(body,name,Storage.words(one.getValue())+(used.contains(t)?"":"  ·  Not in your library"),trash);
        }
    }
    private void settings(LinearLayout body){
        Ui.add(body,Ui.text(this,"Settings",wide?26:22,Ui.BRIGHT,true),Ui.WRAP,Ui.WRAP,0,0,0,0,6);
        heading(body,"Game");
        setting(body,"Start in",Mods.flies(version)?"VR opens once Minecraft has loaded. You can switch in the game too.":"Minecraft "+version+" has no Vivecraft yet, so it opens in a window.",modeChoice());
        int[] lines={720,1200,1440};
        int saved=prefs.getInt("lines",1200),on=saved>1200?2:saved==0 || saved==1200?1:0; // 480 and 0 are from older versions.
        setting(body,"Window sharpness","720, 1200 or 1440 lines. Fast keeps the headset cooler. VR is not affected.",
            Ui.choice(this,new String[]{"Fast","Sharp","Best"},on,i->{prefs.edit().putInt("lines",lines[i]).apply();update();}));
        setting(body,"VR sharpness","Full is the size your headset asks for. Fast draws a third fewer pixels. It counts from the next start.",
            Ui.choice(this,new String[]{"Fast","Full"},prefs.getInt("vrLines",0)==0?1:0,i->{prefs.edit().putInt("vrLines",i==1?0:1440).apply();update();}));
        setting(body,"VR frame rate","90 is steadier when 120 goes up and down, and keeps the headset cooler. It counts from the next start.",
            Ui.choice(this,new String[]{"120","90"},prefs.getInt("rate",120)==90?1:0,i->{prefs.edit().putInt("rate",i==1?90:120).apply();update();}));
        boolean mic=microphone();
        setting(body,"Voice chat microphone",mic?"Allowed. Voice chat mods can hear you while you play.":"Voice chat mods need this to hear you. Nothing is recorded by the launcher.",
            Ui.button(this,"mic",mic?"Allowed":"Allow microphone",mic?Ui.RAISED:Ui.ACCENT,mic?Ui.BRIGHT:Ui.ACCENT_INK,()->{
                if(microphone()) appSettings();
                else requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},MIC);
            }));
        heading(body,"Account");
        setting(body,player!=null?player.name:"Microsoft account",busy?"Signing in…":player!=null?"Signed in. You stay signed in when the app updates.":
            "Sign in with the account that owns Minecraft: Java Edition.",
            Ui.button(this,null,busy?"Cancel":player!=null?"Sign out":auth.remembered()?"Reconnect":"Sign in",
                player==null&&!busy?Ui.ACCENT:Ui.RAISED,player==null&&!busy?Ui.ACCENT_INK:Ui.BRIGHT,this::accountAction));
        storage(body);
        heading(body,"Help");
        setting(body,"Session log","Loading times, VR frame rate and errors from the last game.",
            Ui.button(this,"log","Export log",Ui.RAISED,Ui.BRIGHT,this::export));
        String build="";
        try{build=new java.text.SimpleDateFormat("d MMM yyyy, HH:mm",Locale.getDefault()).format(new Date(getPackageManager().getPackageInfo(getPackageName(),0).lastUpdateTime));}
        catch(android.content.pm.PackageManager.NameNotFoundException self){}
        Ui.add(body,Ui.text(this,"VoxyQuest, updated "+build+". Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.",12,Ui.DIM,false),Ui.FILL,Ui.WRAP,0,2,8,0,0);
    }
    @Override public void onBackPressed(){
        if(page.equals("library")) super.onBackPressed();
        else if(page.equals("project")) leave();
        else go("library");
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
                Ui.add(b,Ui.button(this,null,"Reconnect",Ui.ACCENT,Ui.ACCENT_INK,()->{d.dismiss();connect(true,false);}),Ui.WRAP,42,0,0,0,0,0);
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
                    if(resumePlay)play(false,entering);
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
            Ui.add(b,Ui.button(this,null,"Open browser",Ui.ACCENT,Ui.ACCENT_INK,()->{
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));}
                catch(ActivityNotFoundException missing){notifyUser("Open "+address+" on another device.");}
            }),Ui.WRAP,42,0,0,0,0,0);
        });
        prompt.setCanceledOnTouchOutside(false);
        prompt.setOnCancelListener(d->cancel());
    }

    // ---- Launch
    private String entering;
    /** Start the chosen instance and, when a goal is given, go straight there: world:name or server:address. */
    private void play(boolean demo,String goal){
        if(opening)return;
        if(busy){if(demo)cancel();else return;}
        if(!demo && (player==null||!player.active())){
            entering=goal;connect(auth.remembered(),true);return;
        }
        if(demo){opening=true;update();ClientActivity.demo(this,target,vr);return;}
        File dir=game(id),mods=modFolder();
        if(!mods.isDirectory()&&!mods.mkdirs()){notifyUser("Cannot create the game folder. Check free space.");return;}
        try{Mods.rest(dir,target);}
        catch(IOException e){notifyUser("Cannot prepare the game folder. Check free space.");return;}
        // ClientEntry reads this once.
        File pick=new File(dir,"voxyquest-open");
        pick.delete();
        if(goal!=null) try(OutputStream out=new FileOutputStream(pick)){out.write(goal.getBytes("UTF-8"));}
            catch(IOException e){pick.delete();}
        opening=true;
        prefs.edit().putLong("played."+id,System.currentTimeMillis()).putString("last",id).apply();
        update();
        ClientActivity.play(this,new String[]{dir.getPath(),target,player.name,player.id,player.token,"false"},vr);
    }
    @Override protected void onResume(){super.onResume();opening=false;measured=null;diagnose();update();}
    @Override protected void onDestroy(){
        generation++;
        if(prompt!=null)prompt.dismiss();
        worker.shutdownNow();web.shutdownNow();store.shutdownNow();super.onDestroy();
    }
    private void export(){
        if(!new File(getFilesDir(),"voxy-gles.txt").isFile()){notifyUser("Launch Minecraft once to capture a report.");return;}
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"VoxyQuest-session.txt"),7);}
        catch(ActivityNotFoundException e){notifyUser("No document picker available.");}
    }
    /** Why the last game crashed. Only the error itself, not the part about the world and the player. */
    private void crash(OutputStream out) throws IOException {
        String last=prefs.getString("last","");
        Trouble t=last.isEmpty()?null:Trouble.find(game(last),new File(getFilesDir(),"none"),prefs.getLong("played."+last,0));
        if(t==null) return;
        int end=t.report.indexOf("A detailed walkthrough");
        String text=end<0?t.report:t.report.substring(0,end);
        out.write(("\nLast crash\n"+text.substring(0,Math.min(16384,text.length())).trim()+"\n").getBytes("UTF-8"));
    }
    /** Why Essential did not connect, if it is there, or a world did not open. */
    private void friends(OutputStream out) throws IOException {
        File file=newest("logs/latest.log");
        if(file==null) return;
        List<String> said;
        try(BufferedReader log=new BufferedReader(new InputStreamReader(new FileInputStream(file),"UTF-8"))){said=ModReport.read(log);}
        if(said.isEmpty()) return;
        out.write("\nSound, Essential's connection, and worlds that did not open\n".getBytes("UTF-8"));
        for(String line:said) out.write((line+"\n").getBytes("UTF-8"));
    }
    /** From the game's own log, and from the translator that the mod Bedrock Bridge runs beside older versions. */
    private void bedrock(OutputStream out) throws IOException {
        File apart=null;
        File[] games=new File(getFilesDir(),"instances").listFiles();
        if(games!=null) for(File game:games){
            File log=new File(game,"bedrock/logs/latest.log");
            if(log.isFile() && (apart==null || log.lastModified()>apart.lastModified())) apart=log;
        }
        for(File file:new File[]{newest("logs/latest.log"),apart}){
            if(file==null) continue;
            List<String> said;
            try(BufferedReader log=new BufferedReader(new InputStreamReader(new FileInputStream(file),"UTF-8"))){said=ModReport.bedrock(log);}
            if(said.isEmpty()) continue;
            out.write((file==apart?"\nBedrock players, by the translator\n":"\nBedrock players\n").getBytes("UTF-8"));
            for(String line:said) out.write((line+"\n").getBytes("UTF-8"));
        }
    }
    private File newest(String name){
        File file=null;
        for(String v:VERSIONS) for(String loader:Mods.LOADERS) if(Mods.loads(v,loader)){
            File f=new File(getDir(ClientActivity.storage(Mods.target(v,loader)),0),name);
            if(f.isFile() && (file==null || f.lastModified()>file.lastModified()))file=f;
        }
        return file;
    }
    private void append(OutputStream out,String name,String title) throws IOException {
        File file=newest(name);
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
        if(code==SAVE){
            if(result==RESULT_OK && data!=null && data.getData()!=null) saved(data.getData());
            return;
        }
        if(code>=WORLD && code<=COVER){
            if(result==RESULT_OK && data!=null && data.getData()!=null) imported(code,data.getData());
            return;
        }
        if(code!=7||result!=RESULT_OK||data==null||data.getData()==null)return;
        worker.submit(()->{
            try(InputStream in=openFileInput("voxy-gles.txt");OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new IOException();
                // Which update this was. Without it, a log of the one before looks the same.
                try{out.write(("VoxyQuest, updated "+new java.text.SimpleDateFormat("d MMM yyyy, HH:mm",Locale.ROOT).format(new Date(getPackageManager().getPackageInfo(getPackageName(),0).lastUpdateTime))+"\n").getBytes("UTF-8"));}
                catch(android.content.pm.PackageManager.NameNotFoundException self){}
                byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1)out.write(buf,0,n);
                // Frame timing and headset hints, and how a mod's connection went. See ModReport.
                crash(out);
                File stage=newest("client-history");
                Writer words=new OutputStreamWriter(out,"UTF-8");
                ExitReport.write(this,stage==null?null:stage.getParentFile(),words);
                words.flush();
                append(out,"client-timing","Startup, seconds since Java started");
                append(out,"window.log","Last window session");
                append(out,"valley.log","Last VR session");
                append(out,"sound.log","Sound files");
                append(out,"openal.log","Sound device");
                append(out,"openxr.log","Headset OpenXR check");
                friends(out);
                bedrock(out);
                runOnUiThread(()->notifyUser("Session report saved."));
            }catch(Exception e){runOnUiThread(()->notifyUser("Could not save the report."));}
        });
    }

}
