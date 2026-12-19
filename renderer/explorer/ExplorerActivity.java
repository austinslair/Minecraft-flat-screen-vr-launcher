package dev.voxyquest.runtime;

import android.app.NativeActivity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import java.io.*;

public final class ExplorerActivity extends RuntimeSetup {
    @Override protected String title(){ return "VoxyQuest   /   Overworld VR"; }
    @Override protected String description(){
        return "Explore a 48 × 48 area from the Minecraft 1.21.11 terrain generator. This is a read-only VR preview. First use downloads the verified client and libraries. Your saves and mods stay untouched.";
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(ready()) controls();
    }
    private boolean ready(){
        return new File(getFilesDir(),"columns.bin").length()==48*48*384 &&
               new File(getFilesDir(),"atlas.rgba").length()==80*16*4;
    }
    @Override protected void preview() throws IOException {
        Bitmap atlas=RuntimeAtlas.load(this);
        try(OutputStream out=new BufferedOutputStream(openFileOutput("atlas.rgba",MODE_PRIVATE))){
            for(int y=0;y<16;y++) for(int x=0;x<80;x++){
                int pixel=atlas.getPixel(x,y);
                out.write(pixel>>16); out.write(pixel>>8); out.write(pixel); out.write(255);
            }
        } finally {atlas.recycle();}
        if(!ready()) throw new IOException("Incomplete terrain data");
        controls();
    }
    @Override protected void onResume(){
        super.onResume();
        if(!ready() || !"Enter VR".contentEquals(start.getText())) return;
        File log=new File(getFilesDir(),"valley.log");
        if(!log.isFile()) return;
        String last="",failure="";
        try(BufferedReader lines=new BufferedReader(new FileReader(log))){
            String line;
            while((line=lines.readLine())!=null){
                if(line.contains("submitted pairs/s")) last=line;
                if(line.contains("failed") || line.contains("XR result -") ||
                        line.contains("GLES error") || line.contains("World shader error")) failure=line;
            }
        } catch(IOException ignored){return;}
        controls();
        if(!failure.isEmpty()) status.append("\n\nLast VR issue\n"+failure);
        else if(!last.isEmpty()) status.append("\n\nLast VR sample\n"+last);
    }
    private void controls(){
        status.setText("Overworld   /   Seed 12345\n\nLeft stick   Move where you look\nRight stick   Up or down to fly, sideways to snap turn\n\nFly up to clear steep terrain. Use the system menu to exit. This preview has no inventory, building, or saves.");
        start.setText("Enter VR");
        start.setEnabled(true);
        start.setOnClickListener(v->startActivity(new Intent(this,NativeActivity.class)));
    }
}
