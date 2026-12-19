package dev.voxyquest.runtime;

import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.util.zip.ZipFile;

final class RuntimeAtlas {
    static Bitmap load(Context context) throws IOException {
        Bitmap atlas=Bitmap.createBitmap(80,16,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(atlas);
        String[] blocks={"grass_block_top","dirt","stone","sand","water_still"};
        try(ZipFile client=new ZipFile(new File(context.getFilesDir(),"client.jar"))) {
            for(int i=0;i<blocks.length;i++) {
                {
                    java.util.zip.ZipEntry file=client.getEntry("assets/minecraft/textures/block/"+blocks[i]+".png");
                    if(file==null) throw new IOException("Missing terrain material "+blocks[i]);
                    try(InputStream stream=client.getInputStream(file)) {
                        Bitmap image=BitmapFactory.decodeStream(stream);
                        if(image==null) throw new IOException("Cannot read "+blocks[i]);
                        canvas.drawBitmap(image,new Rect(0,0,image.getWidth(),image.getWidth()),new Rect(i*16,0,i*16+16,16),null);
                        image.recycle();
                    }
                }
            }
        }
        return atlas;
    }
}
