package dev.voxy;

import java.io.File;
import java.io.FilenameFilter;
import java.util.Arrays;

/** Takes the place of java.awt.FileDialog, which needs a screen that Java can see. See FilePicker. */
public class FileDialog {
    public static final int LOAD=0,SAVE=1;
    private int mode;
    private String title,file,directory;
    private boolean many,visible;
    private File[] files={};
    private FilenameFilter filter;
    public FileDialog(java.awt.Frame parent){this(parent,"",LOAD);}
    public FileDialog(java.awt.Frame parent,String title){this(parent,title,LOAD);}
    public FileDialog(java.awt.Frame parent,String title,int mode){this.title=title;this.mode=mode;}
    public FileDialog(java.awt.Dialog parent){this(parent,"",LOAD);}
    public FileDialog(java.awt.Dialog parent,String title){this(parent,title,LOAD);}
    public FileDialog(java.awt.Dialog parent,String title,int mode){this.title=title;this.mode=mode;}
    public void setVisible(boolean show){
        if(!show) return;
        String[] paths=dev.voxyquest.runtime.FilePicker.ask(mode==SAVE?"save":many?"many":"open",title,file,java.util.List.of());
        files=paths==null?new File[0]:Arrays.stream(paths).map(File::new).toArray(File[]::new);
        file=files.length==0?null:files[0].getName();
        directory=files.length==0?null:files[0].getParent()+File.separator;
    }
    @Deprecated public void show(){setVisible(true);}
    public String getFile(){return file;}
    public void setFile(String name){file=name==null || name.isEmpty()?null:name;}
    public String getDirectory(){return directory;}
    public void setDirectory(String name){directory=name;}
    public File[] getFiles(){return files.clone();}
    public int getMode(){return mode;}
    public void setMode(int now){mode=now;}
    public boolean isMultipleMode(){return many;}
    public void setMultipleMode(boolean now){many=now;}
    public FilenameFilter getFilenameFilter(){return filter;}
    public void setFilenameFilter(FilenameFilter now){filter=now;}
    public String getTitle(){return title;}
    public void setTitle(String now){title=now;}
    // What a window has as well, and does not matter here.
    public void dispose(){}
    public void toFront(){}
    public void requestFocus(){}
    public void setAlwaysOnTop(boolean ignored){}
    public void setLocationRelativeTo(java.awt.Component ignored){}
    public void setModal(boolean ignored){}
    public void setIconImage(java.awt.Image ignored){}
    public void setLocation(int x,int y){}
    public void setSize(int w,int h){}
    public void pack(){}
}
