package com.zero.videoconverter;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import java.io.*;
import java.security.*;
import java.util.Arrays;

final class SafeStorage {
    static final long RESERVE=32L*1024*1024;
    static void requireSpace(long available,long incoming)throws IOException{
        if(incoming<0||available<RESERVE||incoming>available-RESERVE)
            throw new IOException("Not enough free space for temporary media");
    }
    static long free(File parent){return new StatFs(parent.getAbsolutePath()).getAvailableBytes();}
    static long stage(ContentResolver resolver,Uri uri,File dest,NativeEngine.Job job)throws Exception{
        if(dest.exists())throw new IOException("Temporary file already exists");
        File parent=dest.getParentFile();
        boolean owned=false;
        try(ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r")){
            if(fd==null)throw new IOException("Cannot open input");
            long expected=fd.getStatSize();
            requireSpace(free(parent),Math.max(0,expected));
            if(!dest.createNewFile())throw new IOException("Cannot create temporary input");
            owned=true;
            try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd.getFileDescriptor()));OutputStream out=new FileOutputStream(dest)){
                byte[] buffer=new byte[128*1024];long total=0,nextCheck=0;int n;
                while((n=in.read(buffer))!=-1){
                    job.check();
                    if(total>=nextCheck){requireSpace(free(parent),n);nextCheck=total+4L*1024*1024;}
                    out.write(buffer,0,n);total+=n;
                }
                job.check();out.flush();
                if(total==0||(expected>=0&&total!=expected))throw new IOException("Incomplete or empty input");
                requireSpace(free(parent),0);return total;
            }
        }catch(Exception e){if(owned)dest.delete();throw e;}
    }
    private static MessageDigest sha()throws NoSuchAlgorithmException{return MessageDigest.getInstance("SHA-256");}
    static long digest(InputStream in,MessageDigest digest,NativeEngine.Job job)throws IOException{
        byte[] b=new byte[128*1024];long total=0;int n;
        while((n=in.read(b))!=-1){if(job!=null)job.check();digest.update(b,0,n);total+=n;}
        if(job!=null)job.check();return total;
    }
    // Caller owns the destination created through SAF. Never delete an arbitrary
    // user-selected destination on failure; retain the private verified result.
    static void publish(ContentResolver resolver,File file,Uri dest,NativeEngine.Job job)throws Exception{
        long expected=file.length();if(expected<=0)throw new IOException("No verified result to save");
        MessageDigest written=sha();long count=0;
        try(InputStream in=new FileInputStream(file);OutputStream out=resolver.openOutputStream(dest,"w")){
            if(out==null)throw new IOException("Cannot open output");
            byte[] b=new byte[128*1024];int n;
            while((n=in.read(b))!=-1){if(job!=null)job.check();out.write(b,0,n);written.update(b,0,n);count+=n;}
            out.flush();
        }
        if(count!=expected)throw new IOException("Private output changed while saving");
        MessageDigest read=sha();long copied;
        try(InputStream in=resolver.openInputStream(dest)){
            if(in==null)throw new IOException("Cannot verify saved file");
            copied=digest(in,read,job);
        }
        if(copied!=expected||!Arrays.equals(written.digest(),read.digest()))throw new IOException("Saved file failed integrity check");
    }
}
