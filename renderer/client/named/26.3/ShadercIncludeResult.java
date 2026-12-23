package org.lwjgl.util.shaderc;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;

/** Minecraft 26.3 keeps the shared parts of its shaders in this. The compiler it belongs to is not here. */
public final class ShadercIncludeResult {
    public static final int SOURCE_NAME=0,CONTENT=16;
    private final long at=MemoryUtil.nmemCallocChecked(1,32);
    public static ShadercIncludeResult calloc(){return new ShadercIncludeResult();}
    private ShadercIncludeResult put(int where,ByteBuffer text){
        MemoryUtil.memPutAddress(at+where,MemoryUtil.memAddress(text));
        MemoryUtil.memPutLong(at+where+8,text.remaining());
        return this;
    }
    public ShadercIncludeResult source_name(ByteBuffer text){return put(SOURCE_NAME,text);}
    public ShadercIncludeResult content(ByteBuffer text){return put(CONTENT,text);}
    public long address(){return at;}
    public static String text(long at){return MemoryUtil.memUTF8(MemoryUtil.memGetAddress(at+CONTENT),(int)MemoryUtil.memGetLong(at+CONTENT+8));}
}
