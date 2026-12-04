package com.carplaybox.audio;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Oreo AudioFlinger active output track rows: name, active, client PID, session, state, flags, format, channels, rate, stream. */
final class BluetoothGainSession {
    private static final Pattern TRACK=Pattern.compile("^\\s*\\d+\\s+yes\\s+(\\d+)\\s+(\\d+)\\s+A\\s+0x[0-9a-fA-F]+\\s+00000001\\s+00000003\\s+\\d+\\s+3\\s+.*");
    static int find(BufferedReader reader,int pid)throws IOException{
        int session=0;String line;
        while((line=reader.readLine())!=null){
            if(line.startsWith("Permission Denial"))throw new IOException("AudioFlinger denied session diagnostics");
            Matcher m=TRACK.matcher(line);if(!m.matches() || !m.group(1).equals(Integer.toString(pid)))continue;
            int id=Integer.parseInt(m.group(2));if(id<=0 || (session!=0 && session!=id))return 0;
            session=id;
        }
        return session;
    }
}
