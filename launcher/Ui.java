package dev.voxyquest.runtime;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** The launcher's look: colours, text, buttons, line icons and block art. No layout resources. */
final class Ui {
    static int BASE,SIDE,CARD,RAISED,TEXT,BRIGHT,DIM,ACCENT,ACCENT_INK,ACCENT_SOFT;
    static final int RED=0xffff496e;
    /** Corner size and lettering, as chosen on the Customize page. */
    static final String[] FONTS={"Normal","Narrow","Typewriter","Book","Handwritten"};
    private static final String[] FAMILIES={"sans-serif","sans-serif-condensed","monospace","serif","casual"};
    private static float round=1;
    private static String family=FAMILIES[0];
    static void style(int corners,int font){
        round=corners==0?0:corners==2?1.9f:1;
        family=FAMILIES[font<0||font>=FAMILIES.length?0:font];
    }
    static {paint(Palette.of(0,0,0,0,-1));}
    static int mix(int color,float f){
        return Color.rgb((int)(Color.red(color)*f),(int)(Color.green(color)*f),(int)(Color.blue(color)*f));
    }
    static int blend(int a,int b,float part){
        return Color.rgb((int)(Color.red(a)+(Color.red(b)-Color.red(a))*part),(int)(Color.green(a)+(Color.green(b)-Color.green(a))*part),
            (int)(Color.blue(a)+(Color.blue(b)-Color.blue(a))*part));
    }
    static void paint(Palette p){
        BASE=p.base;SIDE=p.side;CARD=p.card;RAISED=p.raised;TEXT=p.text;BRIGHT=p.bright;DIM=p.dim;
        ACCENT=p.accent;ACCENT_INK=p.ink;
        ACCENT_SOFT=ACCENT&0xffffff|0x33000000;
    }
    static final int FILL=-1,WRAP=-2;
    private Ui(){}

    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable shape(Context c,int color,float radius){
        GradientDrawable s=new GradientDrawable();
        s.setColor(color);s.setCornerRadius(dp(c,radius*round));
        return s;
    }
    static Drawable pressable(Context c,int color,float radius){
        ColorStateList tint=new ColorStateList(new int[][]{{android.R.attr.state_pressed},
            {android.R.attr.state_focused},{android.R.attr.state_hovered},{}},
            new int[]{BRIGHT&0xffffff|0x40000000,BRIGHT&0xffffff|0x30000000,BRIGHT&0xffffff|0x18000000,BRIGHT&0xffffff|0x18000000});
        return new RippleDrawable(tint,shape(c,color,radius),shape(c,0xffffffff,radius));
    }
    static TextView text(Context c,CharSequence value,float size,int color,boolean bold){
        TextView t=new TextView(c);
        t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(Typeface.create(family,bold?Typeface.BOLD:Typeface.NORMAL));
        return t;
    }
    static TextView line(Context c,CharSequence value,float size,int color,boolean bold){
        TextView t=text(c,value,size,color,bold);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    /** A short label. Never cut, and a little wider so the last letter always fits. */
    static TextView label(Context c,CharSequence value,float size,int color){
        TextView t=text(c,value,size,color,true);
        t.setMaxLines(1);
        t.setMinimumWidth((int)Math.ceil(t.getPaint().measureText(value.toString()))+dp(c,2));
        return t;
    }
    static LinearLayout row(Context c){
        LinearLayout l=new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    static LinearLayout column(Context c){
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    /** Add with a size in dp (FILL and WRAP allowed), a share of free space and margins. */
    static <T extends View> T add(LinearLayout box,T v,float w,float h,float weight,int left,int top,int right,int bottom){
        Context c=box.getContext();
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w<0?(int)w:dp(c,w),h<0?(int)h:dp(c,h),weight);
        p.setMargins(dp(c,left),dp(c,top),dp(c,right),dp(c,bottom));
        box.addView(v,p);
        return v;
    }
    static void pad(View v,float x,float y){v.setPadding(dp(v.getContext(),x),dp(v.getContext(),y),dp(v.getContext(),x),dp(v.getContext(),y));}
    static void click(View v,Runnable run){
        v.setFocusable(true);v.setClickable(true);
        v.setOnClickListener(view->run.run());
    }
    static LinearLayout button(Context c,String icon,String label,int color,int ink,Runnable run){
        LinearLayout b=row(c);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressable(c,color,10));
        pad(b,14,0);
        b.setMinimumHeight(dp(c,40));
        if(icon!=null) add(b,new Icon(c,icon,ink),18,18,0,0,0,label==null?0:8,0);
        if(label!=null) add(b,label(c,label,14.5f,ink),WRAP,WRAP,0,0,0,0,0);
        else b.setContentDescription(icon);
        click(b,run);
        return b;
    }
    static LinearLayout card(Context c){
        LinearLayout l=column(c);
        l.setBackground(shape(c,CARD,14));
        return l;
    }
    /** Two or more joined choices, one of them on. */
    static LinearLayout choice(Context c,String[] names,int on,java.util.function.IntConsumer pick){
        LinearLayout box=row(c);
        box.setBackground(shape(c,SIDE,10));
        pad(box,3,3);
        for(int i=0;i<names.length;i++){
            final int index=i;
            TextView t=label(c,names[i],13.5f,i==on?ACCENT:TEXT);
            t.setGravity(Gravity.CENTER);
            t.setBackground(pressable(c,i==on?ACCENT_SOFT:0,8));
            t.setMinimumWidth(t.getMinimumWidth()+dp(c,28));
            pad(t,12,0);
            t.setSelected(i==on);
            click(t,()->pick.accept(index));
            add(box,t,WRAP,34,0,0,0,0,0);
        }
        return box;
    }
    /** An on and off switch. */
    static View toggle(Context c,String about,boolean on,Runnable run){
        View v=new View(c){
            private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas){
                float w=dp(c,40),h=dp(c,22),x=(getWidth()-w)/2,y=(getHeight()-h)/2,r=h/2*Math.min(1,round);
                paint.setColor(on?ACCENT:SIDE);
                canvas.drawRoundRect(x,y,x+w,y+h,r,r,paint);
                paint.setColor(on?ACCENT_INK:DIM);
                float gap=dp(c,3),left=on?x+w-h+gap:x+gap;
                canvas.drawRoundRect(left,y+gap,left+h-2*gap,y+h-gap,Math.max(0,r-gap),Math.max(0,r-gap),paint);
            }
        };
        v.setBackground(pressable(c,0,10));
        v.setContentDescription((on?"Turn off ":"Turn on ")+about);
        click(v,run);
        return v;
    }
    /** The parts of Markdown that project pages use. Pictures and HTML are left out. */
    static CharSequence markdown(String source){
        android.text.SpannableStringBuilder out=new android.text.SpannableStringBuilder();
        String plain=source.replace("\r","").replaceAll("(?s)<!--.*?-->","").replaceAll("(?i)<h[12][^>]*>","\n# ").replaceAll("(?i)<h[3-6][^>]*>","\n### ").replaceAll("(?i)<br */?>|</(p|div|li|h[1-6]|tr)>","\n")
            .replaceAll("(?i)<li[^>]*>","- ").replaceAll("(?s)</?[a-zA-Z][^>]*>","")
            .replaceAll("!\\[[^\\]]*\\](\\([^)]*\\)|\\[[^\\]]*\\])","").replaceAll("\\[ *\\](\\([^)]*\\)|\\[[^\\]]*\\])","")
            .replaceAll("(?m)^ {0,3}\\[[^\\]]+\\]: .*$","")
            .replace("&nbsp;"," ").replace("&lt;","<").replace("&gt;",">").replace("&quot;","\"").replace("&#39;","'").replace("&amp;","&");
        boolean code=false,blank=true;
        for(String line:plain.split("\n")){
            if(line.trim().matches("```[^`]*")){code=!code;continue;}
            String t=code?line:line.trim().replace("```","`");
            if(t.trim().isEmpty() || !code && t.matches("[-*_=| :]{3,}|#+")){
                if(!blank) out.append('\n');
                blank=true;
                continue;
            }
            int from=out.length(),level=0;
            if(code) out.append(t);
            else{
                while(level<t.length() && level<6 && t.charAt(level)=='#') level++;
                if(level>0 && level<t.length() && t.charAt(level)==' ') t=t.substring(level).replaceAll("#+$","").trim();else level=0;
                if(t.matches("[-*+] .*")) t="\u2022  "+t.substring(2).trim();
                else if(t.startsWith(">")) t=t.replaceAll("^(> ?)+","");
                inline(out,t);
            }
            if(code) out.setSpan(new android.text.style.TypefaceSpan("monospace"),from,out.length(),33);
            if(level>0){
                out.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),from,out.length(),33);
                out.setSpan(new android.text.style.RelativeSizeSpan(level==1?1.4f:level==2?1.25f:1.1f),from,out.length(),33);
                out.setSpan(new android.text.style.ForegroundColorSpan(BRIGHT),from,out.length(),33);
            }
            out.append('\n');
            blank=false;
        }
        while(out.length()>0 && out.charAt(out.length()-1)=='\n') out.delete(out.length()-1,out.length());
        return out;
    }
    private static final java.util.regex.Pattern INLINE=java.util.regex.Pattern.compile(
        "\\[([^\\]]+)\\]\\((\\S+?)(?: +\"[^\"]*\")?\\)|\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|(?<![*\\w])\\*([^*\\s][^*]*)\\*|(?<![_\\w])_([^_\\s][^_]*)_(?!\\w)|~~(.+?)~~");
    private static void inline(android.text.SpannableStringBuilder out,String t){
        java.util.regex.Matcher m=INLINE.matcher(t);
        int at=0;
        while(m.find()){
            out.append(t,at,m.start());
            at=m.end();
            int from=out.length(),kind=m.group(1)!=null?1:3;
            while(m.group(kind)==null) kind++;
            if(kind==5) out.append(m.group(5));else inline(out,m.group(kind));
            Object look=kind==1?m.group(2).startsWith("https://")?new android.text.style.URLSpan(m.group(2)):null:
                kind<=4?new android.text.style.StyleSpan(Typeface.BOLD):kind==5?new android.text.style.TypefaceSpan("monospace"):
                kind==8?new android.text.style.StrikethroughSpan():new android.text.style.StyleSpan(Typeface.ITALIC);
            if(look!=null) out.setSpan(look,from,out.length(),33);
        }
        out.append(t,at,t.length());
    }
    /** A button that shows the current choice and opens the whole list under it. */
    static LinearLayout dropdown(Context c,String about,String[] names,int on,int color,java.util.function.IntConsumer pick){
        LinearLayout b=row(c);
        b.setBackground(pressable(c,color,10));
        pad(b,14,0);
        b.setMinimumHeight(dp(c,40));
        TextView now=add(b,line(c,on<0?about:names[on],14,BRIGHT,true),WRAP,WRAP,0,0,0,10,0);
        now.setMaxWidth(dp(c,230));
        add(b,new Icon(c,"down",TEXT),16,16,0,0,0,0,0);
        b.setContentDescription(about);
        click(b,()->{
            LinearLayout list=column(c);
            pad(list,6,6);
            PopupWindow menu=new PopupWindow(c);
            View chosen=null;
            for(int i=0;i<names.length;i++){
                final int index=i;
                LinearLayout r=row(c);
                r.setBackground(pressable(c,i==on?ACCENT_SOFT:0,8));
                pad(r,12,0);
                add(r,line(c,names[i],14.5f,i==on?ACCENT:BRIGHT,i==on),0,WRAP,1,0,0,10,0);
                if(i==on){add(r,new Icon(c,"check",ACCENT),18,18,0,0,0,0,0);chosen=r;}
                click(r,()->{menu.dismiss();if(index!=on) pick.accept(index);});
                add(list,r,FILL,40,0,0,0,0,0);
            }
            ScrollView scroll=new ScrollView(c);
            scroll.addView(list);
            GradientDrawable back=shape(c,CARD,12);
            back.setStroke(dp(c,1),RAISED);
            scroll.setBackground(back);
            scroll.setClipToOutline(true);
            menu.setContentView(scroll);
            menu.setBackgroundDrawable(new ColorDrawable(0));
            menu.setFocusable(true);
            menu.setElevation(dp(c,12));
            menu.setWidth(Math.max(b.getWidth(),dp(c,230)));
            menu.setHeight(Math.min(dp(c,names.length*40+12),Math.max(dp(c,132),Math.min(dp(c,460),menu.getMaxAvailableHeight(b)-dp(c,8)))));
            menu.showAsDropDown(b,0,dp(c,4));
            final View start=chosen;
            if(start!=null) scroll.post(()->scroll.scrollTo(0,Math.max(0,start.getTop()-scroll.getHeight()/2)));
        });
        return b;
    }
    interface Fill{void into(LinearLayout body,Dialog dialog);}
    static Dialog sheet(Activity host,String title,Fill fill){
        Dialog d=new Dialog(host);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=column(host);
        body.setBackground(shape(host,CARD,18));
        pad(body,22,20);
        add(body,text(host,title,19,BRIGHT,true),FILL,WRAP,0,0,0,0,14);
        fill.into(body,d);
        ScrollView scroll=new ScrollView(host);
        scroll.addView(body);
        d.setContentView(scroll);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        d.show();
        int room=host.getResources().getDisplayMetrics().widthPixels;
        View window=host.getWindow().getDecorView();
        if(window.getWidth()>0) room=window.getWidth();
        d.getWindow().setLayout(Math.min(dp(host,440),room-dp(host,24)),WindowManager.LayoutParams.WRAP_CONTENT);
        return d;
    }
    static LinearLayout buttons(LinearLayout body){
        LinearLayout r=row(body.getContext());
        r.setGravity(Gravity.END);
        return add(body,r,FILL,WRAP,0,0,20,0,0);
    }

    /** Line icons on a 24 unit grid. */
    static final class Icon extends View {
        private final String name;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(Context c,String name,int color){
            super(c);this.name=name;
            paint.setColor(color);paint.setStrokeWidth(2);
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        }
        private void path(Canvas c,float... p){
            Path path=new Path();
            path.moveTo(p[0],p[1]);
            for(int i=2;i<p.length;i+=2) path.lineTo(p[i],p[i+1]);
            c.drawPath(path,paint);
        }
        @Override protected void onDraw(Canvas c){
            c.scale(getWidth()/24f,getHeight()/24f);
            paint.setStyle(Paint.Style.STROKE);
            switch(name){
                case "play":paint.setStyle(Paint.Style.FILL_AND_STROKE);path(c,8,5,19,12,8,19,8,5);break;
                case "library":
                    for(int i=0;i<4;i++) c.drawRoundRect(3+i%2*10.5f,3+i/2*10.5f,10.5f+i%2*10.5f,10.5f+i/2*10.5f,1.5f,1.5f,paint);
                    break;
                case "browse":c.drawCircle(12,12,9,paint);path(c,15.5f,8.5f,13.5f,13.5f,8.5f,15.5f,10.5f,10.5f,15.5f,8.5f);break;
                case "search":c.drawCircle(11,11,7,paint);path(c,16.2f,16.2f,21,21);break;
                case "settings":
                    c.drawCircle(12,12,3,paint);c.drawCircle(12,12,7,paint);
                    for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);path(c,12,5,12,2.5f);c.restore();}
                    break;
                case "user":c.drawCircle(12,8,4,paint);c.drawArc(4,14,20,28,180,180,false,paint);break;
                case "back":path(c,19,12,5,12);path(c,11,6,5,12,11,18);break;
                case "more":for(int i=5;i<20;i+=7) c.drawCircle(i,12,.8f,paint);break;
                case "trash":path(c,4,7,20,7);path(c,6,7,7,20,17,20,18,7);path(c,9,7,9,4,15,4,15,7);break;
                case "download":path(c,12,4,12,15);path(c,7,11,12,16,17,11);path(c,4,20,20,20);break;
                case "check":path(c,5,12.5f,10,17.5f,19,7);break;
                case "edit":path(c,4,20,5,15,16,4,20,8,9,19,4,20);break;
                case "world":c.drawCircle(12,12,9,paint);c.drawOval(8,3,16,21,paint);path(c,3,12,21,12);break;
                case "mods":path(c,12,3,20,7.5f,20,16.5f,12,21,4,16.5f,4,7.5f,12,3);path(c,4,7.5f,12,12,20,7.5f);path(c,12,12,12,21);break;
                case "vr":c.drawRoundRect(3,7,21,18,3,3,paint);path(c,9,18,12,14.5f,15,18);break;
                case "window":c.drawRoundRect(3,4,21,18,2,2,paint);path(c,8,21,16,21);break;
                case "down":path(c,6,9,12,15,18,9);break;
                case "import":path(c,12,3,12,14);path(c,7,9.5f,12,14.5f,17,9.5f);path(c,3,14,3,20,21,20,21,14);break;
                case "mic":c.drawRoundRect(9,3,15,14,3,3,paint);c.drawArc(5,6,19,18,0,180,false,paint);path(c,12,18,12,21);break;
                case "image":c.drawRoundRect(3,4,21,20,2,2,paint);c.drawCircle(8.5f,9.5f,1.5f,paint);path(c,4,18,10,13,13,16,16,12,20.5f,17);break;
                case "folder":path(c,3,6,9,6,11,8.5f,21,8.5f,21,19,3,19,3,6);break;
                case "look":
                    c.drawCircle(12,12,9,paint);
                    for(int i=0;i<4;i++) c.drawCircle(12+5*(float)Math.cos(Math.PI*(1.1+i*.27)),12+5*(float)Math.sin(Math.PI*(1.1+i*.27)),.7f,paint);
                    c.drawCircle(14.5f,16,1.8f,paint);
                    break;
                case "copy":c.drawRoundRect(8,8,20,20,2,2,paint);path(c,5,16,4,16,4,4,16,4,16,5);break;
                case "export":path(c,12,15,12,4);path(c,7,8.5f,12,3.5f,17,8.5f);path(c,3,14,3,20,21,20,21,14);break;
                case "update":c.drawArc(4,4,20,20,-60,300,false,paint);path(c,16.5f,1.5f,16.2f,5,19.8f,5.8f);break;
                case "server":for(int i=0;i<2;i++){c.drawRoundRect(3,4+i*9,21,11+i*9,2,2,paint);path(c,7,7.5f+i*9,7.2f,7.5f+i*9);}path(c,11,7.5f,17,7.5f);path(c,11,16.5f,17,16.5f);break;
                case "warning":path(c,12,4,21,20,3,20,12,4);path(c,12,10,12,14);path(c,12,17,12,17.2f);break;
                case "close":path(c,6,6,18,18);path(c,18,6,6,18);break;
                case "plus":path(c,12,5,12,19);path(c,5,12,19,12);break;
                case "log":path(c,6,3,14,3,19,8,19,21,6,21,6,3);path(c,9,13,16,13);path(c,9,17,14,17);break;
                default:c.drawCircle(12,12,8,paint);
            }
        }
    }

    /** A Minecraft-style block drawn pixel by pixel. No game textures are used. */
    static final class Block extends View {
        private final int kind;
        private Bitmap art;
        Block(Context c,int kind){super(c);this.kind=kind;}
        // Top, side and lower side colours, with a step between neighbouring pixels.
        private static final int[][] LOOK={{0xff6fae3f,0xff866043},{0xffd9a441,0xff8a5a2b},{0xff5fc7c9,0xff4a5568},
            {0xffe39ab8,0xff7a4a5a},{0xffb8b8b0,0xff6b6f66},{0xffd2693c,0xff6f6a64},{0xffe8d7a0,0xffb49a62},{0xff4fa89a,0xff74503c},{0xffc44536,0xff5a2d2d},
            {0xfff0b7cf,0xff866043},{0xff3f7f5c,0xff4a3a2c},{0xffa7c957,0xff5c6b3a},{0xff8fa7b8,0xff555b66},{0xff9b7ae0,0xff3b2f52},{0xffc3e3ee,0xff3d6f86}};
        private static int shade(int color,float f){
            return Color.rgb(Math.min(255,(int)(Color.red(color)*f)),Math.min(255,(int)(Color.green(color)*f)),Math.min(255,(int)(Color.blue(color)*f)));
        }
        static Bitmap draw(int kind,int size){
            Bitmap out=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(out);
            Paint p=new Paint();
            java.util.Random random=new java.util.Random(77+kind*31);
            int[] look=LOOK[kind%LOOK.length];
            float u=size/32f;
            float[][] faces={{16,1,14,7,-14,7},{2,8,14,7,0,16},{16,15,14,-7,0,16}};
            float[] light={1.08f,.82f,.6f};
            for(int f=0;f<3;f++){
                float[] o=faces[f];
                for(int y=0;y<8;y++) for(int x=0;x<8;x++){
                    boolean top=f==0 || y<2 || (y==2 && random.nextInt(3)>0);
                    p.setColor(shade(top?look[0]:look[1],light[f]*(.84f+random.nextInt(5)*.08f)));
                    float a=x/8f,b=y/8f,s=.128f;
                    Path q=new Path();
                    float[][] corner={{a,b},{a+s,b},{a+s,b+s},{a,b+s}};
                    for(int i=0;i<4;i++){
                        float px=(o[0]+corner[i][0]*o[2]+corner[i][1]*o[4])*u,py=(o[1]+corner[i][0]*o[3]+corner[i][1]*o[5])*u;
                        if(i==0) q.moveTo(px,py);else q.lineTo(px,py);
                    }
                    q.close();c.drawPath(q,p);
                }
            }
            return out;
        }
        @Override protected void onDraw(Canvas c){
            int size=Math.min(getWidth(),getHeight());
            if(size<=0) return;
            if(art==null || art.getWidth()!=size) art=draw(kind,size);
            c.drawBitmap(art,(getWidth()-size)/2f,(getHeight()-size)/2f,null);
        }
    }

    /** Fills its box with a picture and fades it into the page. */
    static final class Banner extends View {
        private final Bitmap image;
        private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Path edge=new Path();
        private final int TONE=ACCENT;
        Banner(Context c,Bitmap image){super(c);this.image=image;}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            edge.reset();
            float r=dp(getContext(),18*round);
            edge.addRoundRect(0,0,w,h,r,r,Path.Direction.CW);
        }
        @Override protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight();
            c.clipPath(edge);
            c.drawColor(mix(TONE,.55f));
            if(image!=null){
                float scale=Math.max(w/(float)image.getWidth(),h/(float)image.getHeight());
                int sw=(int)(w/scale),sh=(int)(h/scale);
                int x=(image.getWidth()-sw)/2,y=(int)((image.getHeight()-sh)*.62f);
                c.drawBitmap(image,new Rect(x,y,x+sw,y+sh),new Rect(0,0,w,h),paint);
            }
            Paint fade=new Paint();
            fade.setShader(new LinearGradient(0,0,0,h,new int[]{0x10101114,0x90101114,0xf0101114},new float[]{0,.5f,1},Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,fade);
        }
    }

    /** Fills the page behind everything with a picture, mostly covered by the page colour. */
    static Drawable backdrop(final Bitmap image){
        final int tone=BASE;
        return new Drawable(){
            private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            @Override public void draw(Canvas c){
                Rect b=getBounds();
                if(b.isEmpty()) return;
                float scale=Math.max(b.width()/(float)image.getWidth(),b.height()/(float)image.getHeight());
                int sw=(int)(b.width()/scale),sh=(int)(b.height()/scale),x=(image.getWidth()-sw)/2,y=(image.getHeight()-sh)/2;
                c.drawBitmap(image,new Rect(x,y,x+sw,y+sh),b,paint);
                c.drawColor(tone&0xffffff|0xd0000000);
            }
            @Override public void setAlpha(int alpha){}
            @Override public void setColorFilter(ColorFilter filter){}
            @Override public int getOpacity(){return PixelFormat.OPAQUE;}
        };
    }

    /** The launcher in small, drawn in the colours of a look. */
    static final class Mini extends View {
        private Palette look;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Mini(Context c,Palette look){super(c);this.look=look;}
        void show(Palette look){this.look=look;invalidate();}
        private void box(Canvas c,int color,float l,float t,float r,float b,float edge){
            paint.setColor(color);
            float e=dp(getContext(),edge*round);
            c.drawRoundRect(l,t,r,b,e,e,paint);
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),u=h/20;
            Path edge=new Path();
            float e=dp(getContext(),8*round);
            edge.addRoundRect(0,0,w,h,e,e,Path.Direction.CW);
            c.clipPath(edge);
            c.drawColor(look.base);
            box(c,look.side,0,0,w*.27f,h,0);
            box(c,look.accent,u*1.5f,u*2,u*4,u*4.5f,2);
            for(int i=0;i<3;i++) box(c,i==0?look.accent:look.dim,u*1.5f,u*(7+i*3),w*.27f-u*(i==1?2:3),u*(8.1f+i*3),1);
            float l=w*.27f+u*1.5f,r=w-u*1.5f;
            box(c,look.card,l,u*1.8f,r,u*10.5f,3);
            box(c,look.bright,l+u*1.4f,u*3.6f,l+(r-l)*.55f,u*4.9f,1);
            box(c,look.text,l+u*1.4f,u*6,l+(r-l)*.42f,u*6.9f,1);
            box(c,look.accent,r-(r-l)*.32f,u*6.7f,r-u*1.2f,u*9.3f,2);
            float half=(r-l-u)/2;
            for(int i=0;i<2;i++){
                float x=l+i*(half+u);
                box(c,look.card,x,u*12,x+half,u*18.2f,3);
                box(c,look.raised,x+u,u*13.2f,x+u*4,u*16.2f,1.5f);
                box(c,look.text,x+u*5,u*14.2f,x+half-u,u*15.2f,1);
            }
        }
    }

    /** A wide bar to drag. The bar itself shows what every position gives. */
    static final class Slider extends View {
        interface Shade{int at(int value);}
        private final int most;
        private final Shade shade;
        private final java.util.function.IntConsumer move;
        private final Runnable done;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private int value,applied;
        Slider(Context c,String about,int value,int most,Shade shade,java.util.function.IntConsumer move,Runnable done){
            super(c);
            this.value=applied=value;this.most=most;this.shade=shade;this.move=move;this.done=done;
            setContentDescription(about);
            setFocusable(true);setClickable(true);
        }
        private float inset(){return dp(getContext(),13);}
        /** Later, not inside the touch: this redraws the page, which cancels the touch it comes from. */
        private void finish(){
            if(applied==value) return;
            applied=value;post(done);
        }
        private void set(int to){
            to=Math.max(0,Math.min(most,to));
            if(to==value) return;
            value=to;move.accept(to);invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:getParent().requestDisallowInterceptTouchEvent(true);
                case MotionEvent.ACTION_MOVE:set(Math.round((e.getX()-inset())/(getWidth()-2*inset())*most));return true;
                case MotionEvent.ACTION_UP:performClick();finish();return true;
                case MotionEvent.ACTION_CANCEL:finish();return true;
            }
            return super.onTouchEvent(e);
        }
        @Override public boolean performClick(){super.performClick();return true;}
        @Override public boolean onKeyDown(int key,KeyEvent e){
            if(key!=KeyEvent.KEYCODE_DPAD_LEFT && key!=KeyEvent.KEYCODE_DPAD_RIGHT) return super.onKeyDown(key,e);
            set(value+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1)*Math.max(1,most/36));
            return true;
        }
        @Override public boolean onKeyUp(int key,KeyEvent e){
            if(key!=KeyEvent.KEYCODE_DPAD_LEFT && key!=KeyEvent.KEYCODE_DPAD_RIGHT) return super.onKeyUp(key,e);
            finish();
            return true;
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),mid=getHeight()/2f,in=inset(),bar=dp(getContext(),7);
            int[] tones=new int[25];
            for(int i=0;i<tones.length;i++) tones[i]=shade.at(most*i/(tones.length-1));
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(in,0,w-in,0,tones,null,Shader.TileMode.CLAMP));
            c.drawRoundRect(in-bar,mid-bar,w-in+bar,mid+bar,bar,bar,paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(),1));paint.setColor(DIM);
            c.drawRoundRect(in-bar,mid-bar,w-in+bar,mid+bar,bar,bar,paint);
            float x=in+(w-2*in)*value/most;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(BRIGHT);c.drawCircle(x,mid,dp(getContext(),isFocused()?13:12),paint);
            paint.setColor(shade.at(value)|0xff000000);c.drawCircle(x,mid,dp(getContext(),9),paint);
        }
    }
}
