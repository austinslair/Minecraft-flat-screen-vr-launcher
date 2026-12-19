package dev.voxyquest.bridge;

import android.app.NativeActivity;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Java produces the mesh once. The native render thread draws it for both eyes. */
public final class BridgeActivity extends NativeActivity {
    static { System.loadLibrary("stereo_test"); }

    public void uploadBeacon() {
        ByteBuffer mesh=ByteBuffer.allocateDirect(6*4*24).order(ByteOrder.nativeOrder());
        int[][] faces={{4,5,7,6},{1,0,2,3},{0,4,6,2},{5,1,3,7},{6,7,3,2},{0,1,5,4}};
        int[] light={255,180,205,225,255,148};
        for(int face=0;face<6;face++) {
            for(int i=0;i<4;i++) {
                int corner=faces[face][i];
                for(int axis=0;axis<3;axis++)
                    mesh.putFloat((corner & (1<<axis))==0 ? -.21f : .21f);
                mesh.putFloat(i==1 || i==2 ? 1:0).putFloat(i>=2 ? 1:0);
                byte shade=(byte)light[face];
                mesh.put(shade).put(shade).put(shade).put((byte)255);
            }
        }
        ByteBuffer pixels=ByteBuffer.allocateDirect(16*16*4).order(ByteOrder.BIG_ENDIAN);
        for(int y=0;y<16;y++) for(int x=0;x<16;x++) {
            int rim=Math.min(Math.min(x,15-x),Math.min(y,15-y));
            int diamond=Math.abs(2*x-15)+Math.abs(2*y-15);
            int color=rim==0 ? 0x38253aff : rim==1 ? 0xffb549ff :
                    diamond<=4 ? 0xfff4b8ff : diamond<=10 ? 0xff743aff :
                    diamond==12 ? 0x00000000 : 0x174968ff;
            pixels.putInt(color);
        }
        mesh.flip();
        pixels.flip();
        MeshBridge.upload(mesh,pixels,16,16);
    }
}
