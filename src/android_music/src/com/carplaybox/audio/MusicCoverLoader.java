package com.carplaybox.audio;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.util.LruCache;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

/** Foreground-only, single-flight cover lookup. A late result belongs to its original track. */
final class MusicCoverLoader {
    interface View { void show(Bitmap image); }
    private final ContentResolver resolver;
    private final View view;
    private final Handler main=new Handler();
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(2*1024*1024){
        protected int sizeOf(String key,Bitmap image){return image.getByteCount();}
    };
    private Future<?> job;
    private int generation;
    private String key="";
    private long retryAt,lastSearch;
    private boolean embedded;
    MusicCoverLoader(ContentResolver resolver,View view){this.resolver=resolver;this.view=view;}
    void clear(){generation++;if(job!=null)job.cancel(true);job=null;key="";embedded=false;view.show(null);}
    void close(){clear();io.shutdownNow();}
    void show(MediaMetadata m,boolean online){
        if(m==null){if(!key.isEmpty() || embedded)clear();return;}
        Bitmap bitmap=m.getDescription().getIconBitmap();
        // Prefer a full-size album image over a display icon.
        for(String field:new String[]{MediaMetadata.METADATA_KEY_ART,MediaMetadata.METADATA_KEY_ALBUM_ART}){
            Bitmap b=m.getBitmap(field);if(b!=null && !b.isRecycled()){bitmap=b;break;}
        }
        if(bitmap!=null && !bitmap.isRecycled()){
            if(!embedded)clear();embedded=true;view.show(bitmap);return;
        }
        String title=text(m,MediaMetadata.METADATA_KEY_TITLE),artist=text(m,MediaMetadata.METADATA_KEY_ARTIST),album=text(m,MediaMetadata.METADATA_KEY_ALBUM);
        Uri uri=m.getDescription().getIconUri();
        final Uri local=uri!=null && "content".equals(uri.getScheme())?uri:null;
        boolean search=online && !title.isEmpty() && !artist.isEmpty();
        if(local==null && !search){if(embedded || !key.isEmpty())clear();return;}
        String next=new JSONArray().put(title).put(artist).put(album).put(local==null?"":local.toString()).put(search).toString();
        long now=SystemClock.elapsedRealtime();
        if(!embedded && key.equals(next) && (job!=null || now<retryAt))return;
        clear();key=next;int epoch=generation;
        Bitmap cached=cache.get(key);if(cached!=null){view.show(cached);retryAt=Long.MAX_VALUE;return;}
        job=io.submit(()->{
            Bitmap image=null;
            if(local!=null)try(InputStream in=resolver.openInputStream(local)){if(in!=null)image=decode(read(in,2*1024*1024));}catch(Exception ignored){}
            if(image==null && search && !Thread.currentThread().isInterrupted())try{
                long remaining=1100-(SystemClock.elapsedRealtime()-lastSearch);if(remaining>0)Thread.sleep(remaining);
                lastSearch=SystemClock.elapsedRealtime();image=catalog(title,artist,album);
            }catch(Exception unavailable){if(!Thread.currentThread().isInterrupted())Log.d("MusicCover","Catalog unavailable: "+unavailable.getClass().getSimpleName());}
            final Bitmap result=image;main.post(()->{if(epoch!=generation)return;job=null;
                retryAt=result==null?SystemClock.elapsedRealtime()+300000:Long.MAX_VALUE;
                if(result!=null)cache.put(next,result);view.show(result);});
        });
    }
    private static String text(MediaMetadata m,String field){return CoverMatch.clean(m.getString(field));}
    private static Bitmap decode(byte[] data){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(o.outWidth<=0 || o.outHeight<=0 || Math.max(o.outWidth,o.outHeight)>16384)return null;
        o.inJustDecodeBounds=false;o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>512)o.inSampleSize*=2;
        return BitmapFactory.decodeByteArray(data,0,data.length,o);
    }
    private static byte[] read(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){if(Thread.currentThread().isInterrupted() || out.size()+n>max)throw new IOException("Cover read interrupted or too large");out.write(buf,0,n);}return out.toByteArray();
    }
    private static byte[] fetch(URL url,int max)throws IOException{
        for(int i=0;i<5;i++){
            String host=url.getHost();if(!"https".equals(url.getProtocol()) || url.getUserInfo()!=null || (url.getPort()!=-1 && url.getPort()!=443) ||
                    !(host.equals("msearch.kugou.com") || host.equals("m.kugou.com") || host.equals("imge.kugou.com") ||
                      host.equals("musicbrainz.org") || host.equals("coverartarchive.org") || host.equals("archive.org") || host.endsWith(".archive.org")))throw new IOException("Unrecognized catalog host");
            HttpURLConnection c=(HttpURLConnection)url.openConnection();try{
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(4000);c.setReadTimeout(5000);
                c.setRequestProperty("User-Agent","OrangePiCarPlay/1.0 (https://github.com/zhaoyuzhe45/orangepi-carplay)");
                int code=c.getResponseCode();if(code>=300 && code<400 && c.getHeaderField("Location")!=null){url=new URL(url,c.getHeaderField("Location"));continue;}
                if(code!=200)throw new IOException("Catalog status "+code);
                try(InputStream in=c.getInputStream()){return read(in,max);}
            }finally{c.disconnect();}
        }throw new IOException("Too many redirects");
    }
    private static String quote(String s){return "\""+s.replace("\\","\\\\").replace("\"","\\\"")+"\"";}
    private static Bitmap catalog(String title,String artist,String album)throws Exception{
        try{
            Bitmap cover=kugou(title,artist,album);
            if(cover!=null){Log.d("MusicCover","Loaded Kugou album cover");return cover;}
        }catch(IOException | org.json.JSONException unavailable){Log.d("MusicCover","Kugou unavailable: "+unavailable.getClass().getSimpleName());}
        if(Thread.currentThread().isInterrupted())return null;
        return musicBrainz(title,artist,album);
    }
    private static JSONObject json(URL url)throws IOException,org.json.JSONException{
        return new JSONObject(new String(fetch(url,512*1024),"UTF-8"));
    }
    private static Bitmap kugou(String title,String artist,String album)throws IOException,org.json.JSONException{
        String keyword=URLEncoder.encode(title+" "+artist,"UTF-8");
        JSONObject data=json(new URL("https://msearch.kugou.com/api/v3/search/song?format=json&page=1&pagesize=6&showtype=1&keyword="+keyword)).optJSONObject("data");
        JSONArray songs=data==null?null:data.optJSONArray("info");
        if(songs==null)return null;
        for(int i=0;i<songs.length();i++){
            JSONObject song=songs.optJSONObject(i);
            if(song==null || !CoverMatch.matches(title,artist,album,song.optString("songname"),song.optString("singername"),song.optString("album_name")))continue;
            String hash=song.optString("hash");if(!hash.matches("[0-9a-fA-F]{32}"))continue;
            JSONObject detail=json(new URL("https://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash="+hash));
            String art=detail.optString("album_img").replace("{size}","400");
            if(art.startsWith("http://imge.kugou.com/"))art="https"+art.substring(4);
            if(!art.startsWith("https://imge.kugou.com/"))continue;
            Bitmap cover=decode(fetch(new URL(art),2*1024*1024));if(cover!=null)return cover;
        }return null;
    }
    private static Bitmap musicBrainz(String title,String artist,String album)throws Exception{
        String q="recording:"+quote(title)+" AND artist:"+quote(artist)+(album.isEmpty()?"":" AND release:"+quote(album));
        URL url=new URL("https://musicbrainz.org/ws/2/recording/?fmt=json&limit=4&query="+URLEncoder.encode(q,"UTF-8"));
        JSONArray songs=new JSONObject(new String(fetch(url,512*1024),"UTF-8")).getJSONArray("recordings");
        for(int i=0;i<songs.length();i++){
            JSONObject song=songs.getJSONObject(i);JSONArray credits=song.optJSONArray("artist-credit"),releases=song.optJSONArray("releases");
            if(credits==null || releases==null)continue;
            StringBuilder who=new StringBuilder();for(int a=0;a<credits.length();a++){JSONObject c=credits.getJSONObject(a);who.append(c.optString("name")).append(c.optString("joinphrase"));}
            for(int j=0;j<releases.length();j++){
                JSONObject r=releases.getJSONObject(j),g=r.optJSONObject("release-group");
                if(g==null || !CoverMatch.matches(title,artist,album,song.optString("title"),who.toString(),r.optString("title")))continue;
                String id=g.optString("id");if(id.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
                    return decode(fetch(new URL("https://coverartarchive.org/release-group/"+id+"/front-250"),2*1024*1024));
            }
        }return null;
    }
}
