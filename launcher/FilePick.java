package dev.voxyquest.runtime;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * Android's own window for files, for a mod in the game. FilePicker on the game's side writes down
 * what it wants, and reads from another file what the player picked. The game can only read files
 * with a path, so they are copied into its instance first.
 */
public final class FilePick extends Activity {
    static final String SCHEME="voxyquest-files:";
    private static final long SPARE=500L<<20;
    /** Only the game's own requests, in the app's private folder. */
    static boolean asks(Context app,String link){
        if(link==null || !link.startsWith(SCHEME)) return false;
        try{
            File ask=new File(link.substring(SCHEME.length())).getCanonicalFile();
            return ask.getName().matches("[0-9a-f]+[.]ask") && inside(app,ask) && ask.isFile();
        }catch(IOException odd){return false;}
    }
    /** One that stands on its own, for the headset to show it over VR. */
    static Intent apart(Context app,String link){
        return new Intent(app,FilePick.class).putExtra("ask",link.substring(SCHEME.length())).addCategory("com.oculus.intent.category.2D")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
    }
    /** For the exported log. The game's side adds it there. */
    static void note(String link,String words){
        try(Writer out=new OutputStreamWriter(new FileOutputStream(link.substring(SCHEME.length()).replaceAll("[.]ask$",".note"),true),"UTF-8")){out.write(words+"\n");}
        catch(IOException silent){}
    }
    private static boolean inside(Context app,File file) throws IOException {
        return file.getCanonicalPath().startsWith(app.getDataDir().getCanonicalPath()+File.separator);
    }
    private File ask;
    private final Properties words=new Properties();
    private String kind="";
    private boolean answered;
    private TextView text;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        String path=getIntent().getStringExtra("ask");
        if(path==null || !asks(this,SCHEME+path)){finish();return;}
        ask=new File(path);
        try(Reader in=new InputStreamReader(new FileInputStream(ask),"UTF-8")){words.load(in);}
        catch(IOException gone){finish();return;}
        kind=words.getProperty("kind","");
        plain=Boolean.parseBoolean(words.getProperty("plain"));
        LinearLayout box=Ui.column(this);
        box.setBackground(Ui.shape(this,Ui.CARD,18));
        Ui.pad(box,28,22);
        text=Ui.text(this,"Pick a file",16,Ui.BRIGHT,true);
        box.addView(text);
        setContentView(box);
        if(state!=null) return; // The window for files is open already.
        try{
            new FileOutputStream(sibling(".open")).close();
            startActivityForResult(window(),1);
        }catch(IOException | RuntimeException none){
            note(SCHEME+ask.getPath(),"no app for files, "+none.getClass().getSimpleName());
            Toast.makeText(this,"No file picker available.",Toast.LENGTH_LONG).show();
            finish();
        }
    }
    private Intent window(){
        Intent ask;
        if(kind.equals("folder")) ask=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        else if(kind.equals("save")){
            String name=words.getProperty("name","");
            ask=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE,name.isEmpty()?"file":name);
        }else ask=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,kind.equals("many") || kind.equals("into"));
        // Most things that a headset saves are there.
        return ask.putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:Download"));
    }
    private File sibling(String end){return new File(ask.getPath().replaceAll("[.]ask$",end));}
    /** Once. The game waits for it. */
    private synchronized void answer(List<String> paths){
        if(answered || ask==null) return;
        answered=true;
        Properties said=new Properties();
        said.setProperty("count",String.valueOf(paths.size()));
        for(int i=0;i<paths.size();i++) said.setProperty("file"+i,paths.get(i));
        File half=sibling(".half");
        try(Writer out=new OutputStreamWriter(new FileOutputStream(half),"UTF-8")){said.store(out,null);}
        catch(IOException full){return;}
        half.renameTo(sibling(".done"));
    }
    /** Alone in its task, an empty window would stay behind. */
    @Override public void finish(){
        if(isTaskRoot()) finishAndRemoveTask();else super.finish();
    }
    @Override protected void onDestroy(){
        super.onDestroy();
        if(isFinishing()) answer(Collections.<String>emptyList());
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        final List<Uri> picked=new ArrayList<>();
        if(result==RESULT_OK && data!=null){
            ClipData many=data.getClipData();
            if(many!=null) for(int i=0;i<many.getItemCount();i++) picked.add(many.getItemAt(i).getUri());
            else if(data.getData()!=null) picked.add(data.getData());
        }
        if(picked.isEmpty() || ask==null){finish();return;}
        text.setText("Copying…");
        final Context app=getApplicationContext();
        new Thread(()->{
            List<String> paths=new ArrayList<>();
            String wrong=null;
            try{
                File to=new File(words.getProperty("to",""));
                if(!inside(app,to)) throw new IOException("This folder is not part of the game.");
                if(kind.equals("save")){
                    File from=new File(to,"saved/"+safe(name(app,picked.get(0))));
                    from.getParentFile().mkdirs();
                    from.delete();
                    paths.add(from.getPath());
                    follow(app,from,picked.get(0));
                }else if(kind.equals("folder")){
                    Uri tree=picked.get(0);
                    String root=DocumentsContract.getTreeDocumentId(tree);
                    File into=new File(to,safe(root.substring(Math.max(root.lastIndexOf('/'),root.lastIndexOf(':'))+1)));
                    copy(app,tree,root,into,0);
                    paths.add(into.getPath());
                }else for(Uri one:picked) paths.add(copy(app,one,to,name(app,one)).getPath());
            }catch(IOException | RuntimeException failed){
                wrong=failed.getMessage()==null?"This file could not be read.":failed.getMessage();
                paths.clear();
            }
            answer(paths);
            final String said=wrong;
            runOnUiThread(()->{
                if(said!=null) Toast.makeText(this,said,Toast.LENGTH_LONG).show();
                finish();
            });
        },"Copy picked files").start();
    }
    private static volatile boolean plain;
    static String safe(String name){
        String clean=clean(name);
        if(!plain) return clean;
        String simple=java.text.Normalizer.normalize(clean,java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+","").replaceAll("[^ -~]+","_");
        if(simple.equals(clean)) return clean;
        // Two names can look the same without their letters.
        int dot=simple.lastIndexOf('.');
        String end=dot>0?simple.substring(dot):"",mark="-"+Integer.toHexString(clean.hashCode());
        return (dot>0?simple.substring(0,dot):simple)+mark+end;
    }
    private static String clean(String name){
        name=name==null?"":name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_").replaceAll("^[. ]+","").trim();
        if(name.length()>120) name=name.substring(name.length()-120);
        return name.isEmpty()?"file":name;
    }
    private static String name(Context app,Uri file){
        try(Cursor row=app.getContentResolver().query(file,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(row!=null && row.moveToFirst() && row.getString(0)!=null) return row.getString(0);
        }catch(RuntimeException silent){}
        return file.getLastPathSegment();
    }
    /** Where a file of this name can go. The same file again stays where it is, for mods remember the path. */
    private static File copy(Context app,Uri from,File folder,String name) throws IOException {
        folder.mkdirs();
        name=safe(name);
        int dot=name.lastIndexOf('.');
        String first=dot>0?name.substring(0,dot):name,end=dot>0?name.substring(dot):"";
        File half=new File(folder,".copying");
        try{
            write(app,from,half);
            for(int i=1;;i++){
                File to=new File(folder,i==1?name:first+" ("+i+")"+end);
                if(to.isFile() && same(to,half)) return to;
                if(!to.exists()){
                    if(!half.renameTo(to)) throw new IOException("This file could not be saved.");
                    return to;
                }
            }
        }finally{half.delete();}
    }
    private static void write(Context app,Uri from,File to) throws IOException {
        try(InputStream in=app.getContentResolver().openInputStream(from);OutputStream out=new FileOutputStream(to)){
            if(in==null) throw new IOException("This file could not be read.");
            byte[] part=new byte[1<<16];
            long since=0;
            for(int n;(n=in.read(part))!=-1;){
                out.write(part,0,n);
                since+=n;
                if(since>16<<20){since=0;if(to.getUsableSpace()<SPARE) throw new IOException("There is not enough space left.");}
            }
        }
    }
    static boolean same(File a,File b) throws IOException {
        if(a.length()!=b.length()) return false;
        try(InputStream one=new BufferedInputStream(new FileInputStream(a),1<<16);InputStream two=new BufferedInputStream(new FileInputStream(b),1<<16)){
            for(int now;(now=one.read())!=-1;) if(now!=two.read()) return false;
        }
        return true;
    }
    private static void copy(Context app,Uri tree,String id,File to,int depth) throws IOException {
        if(depth>12) return;
        to.mkdirs();
        try(Cursor rows=app.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,id),new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE},null,null,null)){
            while(rows!=null && rows.moveToNext()){
                String child=rows.getString(0),name=safe(rows.getString(1));
                File file=new File(to,name);
                if(DocumentsContract.Document.MIME_TYPE_DIR.equals(rows.getString(2))) copy(app,tree,child,file,depth+1);
                else if(!file.isFile() || rows.isNull(3) || file.length()!=rows.getLong(3)) write(app,DocumentsContract.buildDocumentUriUsingTree(tree,child),file);
            }
        }
    }
    /** The mod writes its file after this window has closed. Then it goes where the player wanted it. */
    private static void follow(Context app,File from,Uri to){
        final int both=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        try{app.getContentResolver().takePersistableUriPermission(to,both);}catch(RuntimeException onlyNow){}
        Thread thread=new Thread(()->{
            long sent=-1,length=-1;
            for(int i=0;i<1200;i++){ // Ten minutes.
                SystemClock.sleep(500);
                long now=from.length(),when=from.lastModified();
                boolean still=now>0 && now==length && System.currentTimeMillis()-when>1500;
                length=now;
                if(!still || when==sent) continue;
                try(InputStream in=new FileInputStream(from);OutputStream out=app.getContentResolver().openOutputStream(to,"wt")){
                    if(out==null) break;
                    byte[] part=new byte[1<<16];
                    for(int n;(n=in.read(part))!=-1;) out.write(part,0,n);
                    sent=when;
                }catch(IOException | RuntimeException gone){break;}
            }
        },"Save picked file");
        thread.setDaemon(true);
        thread.start();
    }
}
