package dev.voxyquest.runtime;

/** Standalone development entry point. Never binds to an existing launcher account. */
public final class ClientActivity extends RuntimeSetup {
    @Override protected boolean client(){return true;}
    @Override protected String title(){return "VoxyQuest   /   Client startup";}
    @Override protected String description(){return "Starts the official Java 1.21.11 demo in a private folder. Captures one startup frame. No gameplay or VR controls yet.";}
    @Override protected void preview() throws java.io.IOException {
        java.io.File file=new java.io.File(getFilesDir(),"frame.rgba");
        try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.FileInputStream(file))){
            int w=in.readInt(),h=in.readInt();
            if(w<1 || h<1 || w>4096 || h>4096 || file.length()!=8L+4L*w*h)
                throw new java.io.IOException("Invalid capture dimensions");
            byte[] row=new byte[4*w];
            int[] line=new int[w];
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888);
            for(int y=h-1;y>=0;--y){
                in.readFully(row);
                for(int x=0;x<w;++x) line[x]=android.graphics.Color.rgb(row[4*x]&255,row[4*x+1]&255,row[4*x+2]&255);
                image.setPixels(line,0,w,0,y,w,1);
            }
            android.widget.ImageView output=new android.widget.ImageView(this);
            output.setAdjustViewBounds(true);
            output.setImageBitmap(image);
            status.setText("Minecraft 1.21.11   /   First frame   ·   "+w+" × "+h+"\nStatic startup capture. Gameplay is unavailable.");
            ((android.widget.LinearLayout)status.getParent()).addView(output,2);
        }
    }
}
