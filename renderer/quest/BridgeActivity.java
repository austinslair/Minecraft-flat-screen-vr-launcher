package dev.voxyquest.bridge;

import android.app.NativeActivity;

/** Java produces the mesh once. The native render thread draws it for both eyes. */
public final class BridgeActivity extends NativeActivity {
    static { System.loadLibrary("stereo_test"); }

    public void uploadSection() {
        MeshBridge.upload(new BlockSection().vertices(),BlockSection.atlas(),256,16,32);
    }
}
