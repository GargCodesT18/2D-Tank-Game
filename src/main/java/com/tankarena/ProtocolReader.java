package com.tankarena;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;

/** Counts every character, including CR; incomplete frames never reach a command handler. */
final class ProtocolReader {
    static String read(BufferedReader reader,int limit,long idleMillis,long frameMillis) throws IOException {
        long deadline = System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(idleMillis);
        StringBuilder line = new StringBuilder();
        int count=0;
        boolean carriageReturn=false;
        while(true) {
            if(System.nanoTime()>deadline) throw new IOException("Frame timeout");
            int c;
            try { c=reader.read(); } catch(SocketTimeoutException timeout) { continue; }
            if(c == -1) {
                if(count != 0) throw new IOException("Incomplete frame");
                return null;
            }
            if(c == '\n') return line.toString();
            if(++count>limit || carriageReturn || (c<32 && c!='\r') || c==127)
                throw new IOException("Invalid frame");
            if(count==1) deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(frameMillis);
            if(c=='\r') carriageReturn=true; else line.append((char)c);
        }
    }
    private ProtocolReader() { }
}
