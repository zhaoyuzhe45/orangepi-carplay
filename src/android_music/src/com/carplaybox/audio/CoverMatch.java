package com.carplaybox.audio;

import java.text.Normalizer;
import java.util.Locale;

public final class CoverMatch {
    static String clean(String value){
        if(value==null)return "";
        String v=value.trim();
        return v.length()>250 || "Not Provided".equalsIgnoreCase(v) || "Unavailable".equalsIgnoreCase(v) ? "" : v;
    }
    private static String norm(String s){return Normalizer.normalize(clean(s),Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT);}
    private static String artists(String s){return norm(s).replaceAll("\\s*[&、]\\s*","&");}
    public static boolean matches(String title,String artist,String album,String foundTitle,String foundArtist,String foundAlbum){
        return !norm(title).isEmpty() && !norm(artist).isEmpty() && norm(title).equals(norm(foundTitle)) &&
            artists(artist).equals(artists(foundArtist)) && (norm(album).isEmpty() || norm(album).equals(norm(foundAlbum)));
    }
}
