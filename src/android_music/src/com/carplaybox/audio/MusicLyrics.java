package com.carplaybox.audio;

import java.util.*;
import java.util.regex.*;

/** Optional phone-supplied lyrics. No network lookup and no inference from song titles. */
final class MusicLyrics {
    private static final Pattern TIME=Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private final TreeMap<Long,String> lines=new TreeMap<>();
    private String plain="";
    MusicLyrics(String text) {
        if(text==null || text.length()>32768)return;
        StringBuilder untimed=new StringBuilder();
        long offset=0;
        Matcher o=Pattern.compile("(?m)^\\[offset:([+-]?\\d{1,7})\\]$").matcher(text);
        if(o.find())offset=Long.parseLong(o.group(1));
        for(String row:text.split("\\r?\\n",512)) {
            Matcher m=TIME.matcher(row);ArrayList<Long> at=new ArrayList<>();int end=0;
            while(m.find()) {
                int seconds=Integer.parseInt(m.group(2));if(seconds>=60)continue;
                String fraction=m.group(3);long ms=fraction==null?0:Integer.parseInt((fraction+"000").substring(0,3));
                at.add(Math.max(0,(Long.parseLong(m.group(1))*60+seconds)*1000+ms-offset));end=m.end();
            }
            String lyric=row.substring(end).trim();
            if(lyric.isEmpty() || lyric.matches("^\\[[a-zA-Z]+:.*\\]$"))continue;
            if(at.isEmpty()) {if(end==0 && untimed.length()<2048){if(untimed.length()>0)untimed.append('\n');untimed.append(lyric);}}
            else for(Long time:at){if(lines.size()<512)lines.put(time,lyric);}
        }
        if(lines.isEmpty())plain=untimed.toString();
    }
    String at(long position) {
        if(lines.isEmpty())return plain;
        // Unknown playback position cannot select a truthful synchronized line.
        if(position<0)return "";
        Map.Entry<Long,String> current=lines.floorEntry(position);
        if(current==null)return lines.firstEntry().getValue();
        Map.Entry<Long,String> next=lines.higherEntry(current.getKey());
        return current.getValue()+(next==null?"":"\n"+next.getValue());
    }
}
