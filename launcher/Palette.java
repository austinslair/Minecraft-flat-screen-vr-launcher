package dev.voxyquest.runtime;

/** The colours of a whole launcher look. Plain numbers, so it can be tested anywhere. */
final class Palette {
    /** Last entry of the themes: the player's own mix. Saved under its own number, so new themes can be added. */
    static final int CUSTOM=99;
    static final String[] THEMES={"Dark","Black","Midnight","Nether","Light","Forest","Ocean","Amethyst","Cherry","Sunset","Sand","Sky"};
    // Page, sidebar, cards, raised, text, bright text, dim text, buttons.
    private static final int[][] LOOKS={
        {0xff16181c,0xff101114,0xff26292f,0xff34363c,0xffb0bac5,0xffecf9fb,0xff80878f,0xff1bd96a},
        {0xff000000,0xff0a0a0b,0xff17181b,0xff2a2c31,0xffb0bac5,0xffffffff,0xff7c828a,0xff1bd96a},
        {0xff121826,0xff0c111c,0xff1f283b,0xff303c55,0xffaebbd0,0xfff0f5ff,0xff7d8ba5,0xff5aa2ff},
        {0xff1d1214,0xff140c0e,0xff321f22,0xff492e32,0xffcbb3b0,0xfffff1ec,0xff9a7e7b,0xffff6464},
        {0xfff1f2f5,0xffe1e4e9,0xffffffff,0xffdde1e7,0xff46505c,0xff14181d,0xff6a737e,0xff1bd96a}};
    // The others and the player's own come from hue, strength and brightness.
    private static final int[][] MIXES={{135,62,38,95},{190,85,40,178},{268,68,42,285},{335,62,40,340},{18,70,40,35},{38,75,82,24},{205,85,84,212}};
    static final String[] BUTTONS={"Match the theme","Emerald","Diamond","Lapis","Amethyst","Cherry","Redstone","Copper","Gold"};
    private static final int[] TONES={0xff1bd96a,0xff4fd6d2,0xff5aa2ff,0xffa98bff,0xffff8bbd,0xffff6464,0xfff59a56,0xfff2c545};

    final int base,side,card,raised,text,bright,dim,accent,ink;
    final boolean light;

    /** button: -1 for the theme's own, else one of the named tones. */
    static Palette of(int theme,int hue,int strength,int brightness,int button){
        int[] look;
        if(theme==CUSTOM) look=blend(hue,strength,brightness,hue);
        else if(theme>=LOOKS.length && theme<THEMES.length){
            int[] m=MIXES[theme-LOOKS.length];
            look=blend(m[0],m[1],m[2],m[3]);
        }else look=LOOKS[theme<0||theme>=LOOKS.length?0:theme];
        return new Palette(look,button>=0&&button<TONES.length?TONES[button]:look[7]);
    }
    private Palette(int[] l,int tone){
        base=l[0];side=l[1];card=l[2];raised=l[3];text=l[4];bright=l[5];dim=l[6];
        light=luminance(base)>.4;
        // Selected text uses this colour too, so it must stay readable on cards and the sidebar.
        for(int i=0;i<40 && Math.min(contrast(tone,card),contrast(tone,side))<4.2;i++) tone=light?toward(tone,0,.06f):toward(tone,255,.06f);
        accent=tone;
        int dark=toward(tone,0,.87f);
        ink=contrast(tone,dark)>=contrast(tone,0xffffffff)?dark:0xffffffff;
    }
    private static int[] blend(int hue,int strength,int brightness,int button){
        float s=Math.max(0,Math.min(100,strength))/100f,b=Math.max(0,Math.min(100,brightness));
        int tone=hsv(button,strength==0?.0f:.3f+s*.45f,.96f);
        if(b<LIGHT_FROM){
            float v=.03f+b/LIGHT_FROM*.17f,c=s*.8f;
            return new int[]{hsv(hue,c,v),hsv(hue,c,v*.68f),hsv(hue,c*.92f,v+.075f),hsv(hue,c*.85f,v+.14f),
                hsv(hue,s*.16f,.82f),hsv(hue,s*.05f,1),hsv(hue,s*.22f,.68f),tone};
        }
        float v=.88f+(b-LIGHT_FROM)/(100-LIGHT_FROM)*.1f;
        return new int[]{hsv(hue,s*.26f,v),hsv(hue,s*.34f,v-.06f),hsv(hue,s*.07f,1),hsv(hue,s*.3f,v-.05f),
            hsv(hue,s*.55f,.3f),hsv(hue,s*.6f,.12f),hsv(hue,s*.5f,.38f),tone};
    }
    /** From here on the brightness slider gives light looks with dark text. */
    static final int LIGHT_FROM=65;

    static int hsv(float h,float s,float v){
        h=((h%360)+360)%360/60;
        float c=v*s,x=c*(1-Math.abs(h%2-1)),m=v-c,r=0,g=0,b=0;
        switch((int)h){
            case 0:r=c;g=x;break;
            case 1:r=x;g=c;break;
            case 2:g=c;b=x;break;
            case 3:g=x;b=c;break;
            case 4:r=x;b=c;break;
            default:r=c;b=x;
        }
        return 0xff000000|Math.round((r+m)*255)<<16|Math.round((g+m)*255)<<8|Math.round((b+m)*255);
    }
    static int toward(int color,int to,float part){
        int out=0xff;
        for(int shift=16;shift>=0;shift-=8){int v=color>>shift&255;out=out<<8|Math.round(v+(to-v)*part);}
        return out;
    }
    static double luminance(int color){
        double sum=0;
        double[] weight={.2126,.7152,.0722};
        for(int i=0;i<3;i++){
            double v=(color>>16-8*i&255)/255.0;
            sum+=weight[i]*(v<=.03928?v/12.92:Math.pow((v+.055)/1.055,2.4));
        }
        return sum;
    }
    static double contrast(int a,int b){
        double x=luminance(a),y=luminance(b);
        return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
    }
}
