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
    static final int BASE=0xff16181c,SIDE=0xff101114,CARD=0xff26292f,RAISED=0xff34363c,LINE=0xff33363d,
        TEXT=0xffb0bac5,BRIGHT=0xffecf9fb,DIM=0xff80878f,GREEN=0xff1bd96a,GREEN_INK=0xff06170c,
        GREEN_SOFT=0x331bd96a,RED=0xffff496e;
    static final int FILL=-1,WRAP=-2;
    private Ui(){}

    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable shape(Context c,int color,float radius){
        GradientDrawable s=new GradientDrawable();
        s.setColor(color);s.setCornerRadius(dp(c,radius));
        return s;
    }
    static Drawable pressable(Context c,int color,float radius){
        ColorStateList tint=new ColorStateList(new int[][]{{android.R.attr.state_pressed},
            {android.R.attr.state_focused},{android.R.attr.state_hovered},{}},
            new int[]{0x40ffffff,0x30ffffff,0x18ffffff,0x18ffffff});
        return new RippleDrawable(tint,shape(c,color,radius),shape(c,0xffffffff,radius));
    }
    static TextView text(Context c,CharSequence value,float size,int color,boolean bold){
        TextView t=new TextView(c);
        t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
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
            TextView t=label(c,names[i],13.5f,i==on?GREEN:TEXT);
            t.setGravity(Gravity.CENTER);
            t.setBackground(pressable(c,i==on?GREEN_SOFT:0,8));
            t.setMinimumWidth(t.getMinimumWidth()+dp(c,28));
            pad(t,12,0);
            t.setSelected(i==on);
            click(t,()->pick.accept(index));
            add(box,t,WRAP,34,0,0,0,0,0);
        }
        return box;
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
            {0xfff0b7cf,0xff866043},{0xff3f7f5c,0xff4a3a2c},{0xffa7c957,0xff5c6b3a},{0xff8fa7b8,0xff555b66},{0xff9b7ae0,0xff3b2f52}};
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
        private final Path round=new Path();
        Banner(Context c,Bitmap image){super(c);this.image=image;}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            round.reset();
            float r=dp(getContext(),18);
            round.addRoundRect(0,0,w,h,r,r,Path.Direction.CW);
        }
        @Override protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight();
            c.clipPath(round);
            c.drawColor(CARD);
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
}
