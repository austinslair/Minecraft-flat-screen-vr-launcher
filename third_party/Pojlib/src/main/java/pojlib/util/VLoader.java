package pojlib.util;

import android.content.Context;

public class VLoader {
    static {
        System.loadLibrary("vloader");
    }

    public static native boolean requestVr();
    public static native int switchState();
    public static native void cancelRequest();
    public static native void setAndroidInitInfo(Context ctx);
}
