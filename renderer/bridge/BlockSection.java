package dev.voxyquest.bridge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** A single 16-cubed section. No game or Android dependency. */
public final class BlockSection {
    private static final int GRASS=1, STONE=2, SOIL=3, WHITE=4, RED=5,
        LAMP=6, ROOF=7, PINE=8, WOOD=9, SAND=10, TILE=11;
    private static final int[] PALETTE={0,0x65b360,0x707d92,0x885844,0xffefd3,
        0xd34234,0xffca49,0x30354d,0x147361,0x6a4330,0xe9bc76,0xb8a792};
    private static final int[][] FACES={{4,5,7,6},{1,0,2,3},{0,4,6,2},{5,1,3,7},{6,7,3,2},{0,1,5,4}};
    private static final int[][] DIR={{0,0,1},{0,0,-1},{-1,0,0},{1,0,0},{0,1,0},{0,-1,0}};
    private final byte[] blocks=new byte[4096];

    private int get(int x,int y,int z) {
        if ((x|y|z)<0 || x>=16 || y>=16 || z>=16) return 0;
        return blocks[x+16*z+256*y];
    }

    private void put(int x,int y,int z,int id) {
        blocks[x+16*z+256*y]=(byte)id;
    }

    public BlockSection() {
        for(int z=0;z<16;z++) for(int x=0;x<16;x++) {
            double radius=Math.hypot(x-7.5,z-7.5);
            if(radius>7.8) continue;
            int top=radius>6.9?3:radius>5.6?4:5;
            for(int y=(int)(radius*.46);y<=top;y++)
                put(x,y,z,y==top?(top==3?SAND:GRASS):y==top-1?SOIL:STONE);
        }
        for(int z=10;z<=14;z++) put(8,z==14?4:5,z,TILE);
        for(int y=6;y<=15;y++) {
            int radius=(y==11 || y==14)?2:y==15?0:1;
            for(int x=-radius;x<=radius;x++) for(int z=-radius;z<=radius;z++) {
                int id=y>=14 || y==11 ? ROOF : y>=12 ? LAMP : y==8 || y==9 ? RED : WHITE;
                if(id==LAMP && Math.abs(x*z)==1) id=ROOF;
                if(z==1 && x==0 && y<8) id=WOOD;
                put(8+x,y,7+z,id);
            }
        }
        for(int[] base:new int[][]{{4,6},{11,11},{12,5},{4,10}}){
            int x=base[0],z=base[1];
            for(int y=6;y<=10;y++){
                int r=y==8 ? 1:0;
                for(int a=-r;a<=r;a++) for(int b=-r;b<=r;b++)
                    put(x+a,y,z+b,y<8?WOOD:PINE);
            }
        }
    }

    public interface Sink {
        void add(float x,float y,float z,float u,float v,int light,int nx,int ny,int nz);
    }

    public void emit(Sink sink) {
        for(int y=0;y<16;y++) for(int z=0;z<16;z++) for(int x=0;x<16;x++) {
            int id=get(x,y,z);
            if(id==0) continue;
            for(int face=0;face<6;face++){
                int[] n=DIR[face];
                if(get(x+n[0],y+n[1],z+n[2])!=0) continue;
                for(int i=0;i<4;i++){
                    int corner=FACES[face][i];
                    float u=(id*16+((i==1||i==2)?15.5f:.5f))/256;
                    float v=(i>=2?15.5f:.5f)/16;
                    sink.add((x+(corner&1)-8)*.0625f,(y+((corner>>1)&1)-7)*.0625f,
                        (z+((corner>>2)&1)-8)*.0625f,u,v,id==LAMP?240:0,n[0],n[1],n[2]);
                }
            }
        }
    }

    public ByteBuffer vertices() {
        int[] count={0};
        emit((x,y,z,u,v,l,a,b,c)->count[0]++);
        ByteBuffer data=ByteBuffer.allocateDirect(count[0]*32).order(ByteOrder.nativeOrder());
        emit((x,y,z,u,v,light,nx,ny,nz)->{
            data.putFloat(x).putFloat(y).putFloat(z).putInt(0xffffffff);
            data.putFloat(u).putFloat(v).putShort((short)light).putShort((short)224);
            data.put((byte)(127*nx)).put((byte)(127*ny)).put((byte)(127*nz)).put((byte)0);
        });
        data.flip();
        return data;
    }

    public static ByteBuffer atlas() {
        ByteBuffer tex=ByteBuffer.allocateDirect(256*16*4);
        for(int y=0;y<16;y++) for(int x=0;x<256;x++){
            int id=x/16, color=id<PALETTE.length?PALETTE[id]:0;
            int d=((x*37+y*17+x*y*13) % 29)-14;
            if(id==STONE && (y%8==0 || (x+(y/8)*4)%8==0)) d=-29;
            if(id==WOOD) d=(x%4==0)?-35:0;
            if(id==LAMP) d=(x%8==0 || y%8==0)?-50:0;
            for(int shift=16;shift>=0;shift-=8)
                tex.put((byte)Math.max(0,Math.min(255,((color>>shift)&255)+d)));
            tex.put((byte)255);
        }
        tex.flip();
        return tex;
    }
}
