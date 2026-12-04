package com.carplaybox.audio;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.*;
import android.media.session.MediaController;
import android.os.*;
import android.view.*;
import android.view.animation.LinearInterpolator;
import android.widget.*;

/** Phone AVRCP player. Transport controls always address the Bluetooth session. */
public final class BluetoothMusicActivity extends Activity {
    private final Handler handler=new Handler();
    private TextView connection,title,artist,elapsed,duration,lyrics;
    private String lyricText="";
    private MusicLyrics lyricLines=new MusicLyrics("");
    private Button previous,toggle,next,route;
    private ProgressBar progress;
    private RecordView record;
    private MusicCoverLoader artwork;
    private boolean onlineCovers;
    private ValueAnimator rotation;
    private boolean resumed;
    private MediaController remoteController;
    private MediaSession.Token remoteToken;
    private boolean remoteConnected,remoteEnabled,hasPhone;
    private int linkState;
    private boolean remotePlaying,remoteStreamOnly;
    private String remotePhone="";
    private final Runnable refresh=new Runnable(){@Override public void run(){render();if(resumed)handler.postDelayed(this,500);}};
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);startBridge();immersive();
        LinearLayout root=Ui.vertical(this);root.setBackgroundColor(0xff10151c);
        root.setPadding(dp(24),dp(12),dp(24),dp(16));
        LinearLayout header=Ui.horizontal(this);
        TextView label=Ui.text(this,"蓝牙音乐",18,Ui.TEXT);label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        header.addView(label,Ui.weight());
        onlineCovers=getPreferences(MODE_PRIVATE).getBoolean("online_covers",false);
        CheckBox covers=new CheckBox(this);covers.setText("联网封面");covers.setTextSize(12);covers.setTextColor(Ui.MUTED);
        covers.setChecked(onlineCovers);covers.setTooltipText("按歌名和歌手查找缺失的专辑封面");
        covers.setOnCheckedChangeListener((button,on)->{onlineCovers=on;getPreferences(MODE_PRIVATE).edit().putBoolean("online_covers",on).apply();if(artwork!=null){artwork.clear();render();}});
        header.addView(covers);
        connection=Ui.text(this,"等待手机连接",12,Ui.MUTED);connection.setSingleLine(true);header.addView(connection);
        route=Ui.button(this,"激活",v->setRoute(!remoteEnabled));style(route,true);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(dp(78),dp(40));rp.leftMargin=dp(12);header.addView(route,rp);
        Button back=Ui.button(this,"返回",v->finish());style(back,false);LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(68),dp(40));bp.leftMargin=dp(16);header.addView(back,bp);
        root.addView(header,Ui.matchWrap());
        LinearLayout body=Ui.horizontal(this);body.setPadding(0,dp(12),0,0);
        record=new RecordView();FrameLayout art=new FrameLayout(this);
        artwork=new MusicCoverLoader(getContentResolver(),record::cover);
        art.addView(record,new FrameLayout.LayoutParams(-1,-1));
        body.addView(art,new LinearLayout.LayoutParams(0,-1,0.40f));
        LinearLayout details=Ui.vertical(this);details.setGravity(Gravity.CENTER_VERTICAL);details.setPadding(dp(28),0,0,0);
        TextView eyebrow=Ui.text(this,"来自手机",12,Ui.ACCENT);eyebrow.setLetterSpacing(.12f);details.addView(eyebrow);
        title=Ui.text(this,"等待播放",30,Ui.TEXT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp=Ui.matchWrap();tp.topMargin=dp(10);details.addView(title,tp);
        artist=Ui.text(this,"连接手机后，选择一首喜欢的音乐",15,Ui.MUTED);artist.setSingleLine(true);artist.setEllipsize(android.text.TextUtils.TruncateAt.END);details.addView(artist,Ui.matchWrap());
        lyrics=Ui.text(this,"",14,0xffb1c9dd);lyrics.setMaxLines(2);lyrics.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lyrics.setVisibility(View.GONE);LinearLayout.LayoutParams lp=Ui.matchWrap();lp.topMargin=dp(10);details.addView(lyrics,lp);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(10000);progress.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));progress.setProgressBackgroundTintList(ColorStateList.valueOf(0xff303c4b));
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(4));pp.topMargin=dp(24);details.addView(progress,pp);
        LinearLayout times=Ui.horizontal(this);elapsed=Ui.text(this,"--:--",12,Ui.MUTED);duration=Ui.text(this,"--:--",12,Ui.MUTED);
        times.addView(elapsed,Ui.weight());times.addView(duration);details.addView(times,Ui.matchWrap());
        LinearLayout controls=Ui.horizontal(this);controls.setGravity(Gravity.CENTER);
        previous=button("上一首",88,false);toggle=button("播放",85,true);next=button("下一首",87,false);
        Button[] buttons={previous,toggle,next};
        for(Button b:buttons){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(60),1);p.setMargins(dp(4),dp(12),dp(4),0);controls.addView(b,p);}
        details.addView(controls,new LinearLayout.LayoutParams(-1,dp(84)));body.addView(details,new LinearLayout.LayoutParams(0,-1,.60f));
        root.addView(body,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);route.requestFocus();
        rotation=ValueAnimator.ofFloat(0,360);rotation.setDuration(18000);rotation.setRepeatCount(ValueAnimator.INFINITE);rotation.setInterpolator(new LinearInterpolator());
        rotation.addUpdateListener(a->record.angle((float)a.getAnimatedValue()));
    }
    private final android.net.Uri endpoint=android.net.Uri.parse("content://com.carplaybox.audio.music");
    private void startBridge(){try{getContentResolver().call(endpoint,"start",null,null);}catch(RuntimeException ignored){}}
    private void setRoute(boolean on){
        try{Bundle b=getContentResolver().call(endpoint,on?"activate":"deactivate",null,null);
            if(b==null || !b.getBoolean("ready"))Toast.makeText(this,"请先选择已配对的手机，或稍后重试",Toast.LENGTH_SHORT).show();
            handler.postDelayed(()->{if(resumed)render();},160);
        }catch(RuntimeException e){Toast.makeText(this,"媒体服务暂不可用",Toast.LENGTH_SHORT).show();}
    }
    private MediaController readController(){
        try {
            Bundle b=getContentResolver().call(endpoint,"state",null,null);
            remoteEnabled=b!=null && b.getBoolean("enabled");hasPhone=b!=null && b.getBoolean("hasPhone");linkState=b==null?0:b.getInt("linkState");
            remoteConnected=b!=null && b.getBoolean("connected");remotePhone=b==null?"":b.getString("phone","");
            remotePlaying=b!=null && b.getBoolean("playing");remoteStreamOnly=b!=null && b.getBoolean("streamOnly");
            MediaSession.Token token=b==null?null:b.getParcelable("token");
            if(token==null){remoteController=null;remoteToken=null;}
            else if(!token.equals(remoteToken)){remoteToken=token;remoteController=new MediaController(this,token);}
        }catch(RuntimeException unavailable){hasPhone=remoteEnabled=remoteConnected=false;linkState=0;remotePlaying=false;remoteStreamOnly=false;remoteController=null;remoteToken=null;}
        return remoteController;
    }
    private int dp(int n){return Ui.dp(this,n);}
    private void immersive(){getWindow().getDecorView().setSystemUiVisibility(0x1706);}
    private void style(Button b,boolean primary){
        android.graphics.drawable.StateListDrawable bg=new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[]{-android.R.attr.state_enabled},buttonShape(0xff1a222c,0));
        bg.addState(new int[]{android.R.attr.state_pressed},buttonShape(0xff35678e,0xff86b8df));
        bg.addState(new int[]{android.R.attr.state_focused},buttonShape(primary?0xff315f86:0xff2a4055,0xff7199bb));
        bg.addState(new int[]{},buttonShape(primary?0xff235b91:0xff202a36,0));
        bg.setEnterFadeDuration(120);bg.setExitFadeDuration(120);
        b.setStateListAnimator(null);b.setElevation(0);b.setTranslationZ(0);
        b.setDefaultFocusHighlightEnabled(false);b.setBackgroundTintList(null);
        b.setBackground(bg);b.setTextColor(Ui.TEXT);
    }
    private GradientDrawable buttonShape(int color,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(16));d.setStroke(dp(1),border);return d;}
    private Button button(String text,int key,boolean primary){Button b=Ui.button(this,text,v->command(key));style(b,primary);return b;}
    private void command(int key) {
        MediaController c=readController();
        if(!remoteConnected && remoteEnabled && key==85){setRoute(true);return;}
        if(c==null){Toast.makeText(this,"请连接手机的媒体音频",Toast.LENGTH_SHORT).show();return;}
        MediaController.TransportControls t=c.getTransportControls();
        if(key==88)t.skipToPrevious();else if(key==87)t.skipToNext();
        else if(remotePlaying)t.pause();else t.play();
    }
    private void render() {
        MediaController c=readController();
        boolean connected=remoteConnected;String phone=remotePhone;
        route.setText(remoteEnabled?"停用":"激活");route.setEnabled(hasPhone);route.setContentDescription(remoteEnabled?"停用蓝牙音乐":"激活蓝牙音乐");
        connection.setMaxWidth(dp(140));connection.setEllipsize(android.text.TextUtils.TruncateAt.END);
        connection.setText(!hasPhone?"未选择手机":!remoteEnabled?(linkState!=0?"正在断开媒体":"已停用"):connected?(phone==null || phone.isEmpty()?"手机媒体已连接":phone):linkState==1?"正在连接媒体":"媒体未连接");connection.setTextColor(connected?0xff86c8ab:Ui.MUTED);
        MediaMetadata raw=connected && c!=null?c.getMetadata():null;
        MediaMetadata m=remoteStreamOnly?null:raw;PlaybackState s=c==null?null:c.getPlaybackState();
        boolean playing=connected && remotePlaying;
        String song=metadataText(m==null?null:m.getString(MediaMetadata.METADATA_KEY_TITLE)),who=metadataText(m==null?null:m.getString(MediaMetadata.METADATA_KEY_ARTIST));
        title.setText(song.isEmpty()?(playing?"手机音频":connected?"等待播放":"蓝牙音乐"):song);
        artist.setText(who.isEmpty()?(playing?"正在播放手机声音":connected?"在手机选择音乐，或按下播放":!remoteEnabled?"激活后，可在车上播放手机音乐":"请开启手机的媒体音频后重试"):who);
        artwork.show(raw,onlineCovers && !remoteStreamOnly);toggle.setText(!connected && remoteEnabled?"重试":playing?"暂停":"播放");
        previous.setEnabled(c!=null);toggle.setEnabled(remoteEnabled && (c!=null || (!connected && linkState==0)));next.setEnabled(c!=null);
        long length=m==null?0:m.getLong(MediaMetadata.METADATA_KEY_DURATION),position=s==null || remoteStreamOnly || song.isEmpty()?-1:s.getPosition();
        if(position>=0 && playing && s.getLastPositionUpdateTime()>0)position+=Math.max(0,SystemClock.elapsedRealtime()-s.getLastPositionUpdateTime())*s.getPlaybackSpeed();
        if(length>0 && position>length)position=length;
        String incoming=phoneLyrics(m);
        if(!incoming.equals(lyricText)){lyricText=incoming;lyricLines=new MusicLyrics(incoming);}
        String verse=connected?lyricLines.at(position):"";lyrics.setText(verse);lyrics.setVisibility(verse.isEmpty()?View.GONE:View.VISIBLE);
        title.setMaxLines(verse.isEmpty()?2:1);
        elapsed.setText(clock(position));duration.setText(length>0?clock(length):"--:--");progress.setProgress(length>0 && position>=0?(int)Math.min(10000,position*10000/length):0);
        if(playing && resumed){if(!rotation.isStarted())rotation.start();}
        else{rotation.cancel();record.angle(0);}
    }
    private static String phoneLyrics(MediaMetadata metadata){
        if(metadata!=null)for(String key:new String[]{"android.media.metadata.SYNCED_LYRICS","android.media.metadata.LYRICS","lyrics","lyric"}) {
            try{CharSequence text=metadata.getText(key);if(text!=null && text.length()>0 && text.length()<=32768)return text.toString();}
            catch(RuntimeException unsupported){/* Vendor metadata may use a different value type. */}
        }
        return "";
    }
    private static String metadataText(String text){return text==null || "Not Provided".equalsIgnoreCase(text) || "Unavailable".equalsIgnoreCase(text)?"":text.trim();}
    private static String clock(long ms){if(ms<0)return "--:--";long s=ms/1000;return String.format(java.util.Locale.ROOT,"%d:%02d",s/60,s%60);}
    @Override protected void onResume(){super.onResume();resumed=true;immersive();handler.post(refresh);}
    @Override protected void onPause(){resumed=false;handler.removeCallbacks(refresh);artwork.clear();rotation.cancel();record.angle(0);super.onPause();}
    @Override protected void onDestroy(){artwork.close();super.onDestroy();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)immersive();}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int key=e.getKeyCode();
        if(key==KeyEvent.KEYCODE_ESCAPE){if(e.getAction()==KeyEvent.ACTION_UP)finish();return true;}
        if(key==87 || key==88 || key==85){if(e.getAction()==KeyEvent.ACTION_UP)command(key);return true;}
        return super.dispatchKeyEvent(e);
    }
    private final class RecordView extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);private Bitmap bitmap;
        private final Matrix transform=new Matrix();private BitmapShader shader;private float degrees;
        RecordView(){super(BluetoothMusicActivity.this);setContentDescription("音乐封面");}
        void cover(Bitmap b){if(bitmap!=b){bitmap=b;shader=b==null?null:new BitmapShader(b,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);invalidate();}}
        void angle(float value){if(degrees!=value){degrees=value;invalidate();}}
        @Override protected void onDraw(Canvas c){
            float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)*.91f;
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xff1d2937);c.drawCircle(cx,cy,r,paint);
            if(bitmap!=null && !bitmap.isRecycled()) {
                float scale=2*(r-2)/Math.min(bitmap.getWidth(),bitmap.getHeight());
                transform.setScale(scale,scale);transform.postTranslate(cx-bitmap.getWidth()*scale/2,cy-bitmap.getHeight()*scale/2);transform.postRotate(degrees,cx,cy);
                shader.setLocalMatrix(transform);paint.setShader(shader);c.drawCircle(cx,cy,r-2,paint);paint.setShader(null);
            }else{
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(0xff304459);
                for(float k:new float[]{.58f,.67f,.77f,.88f})c.drawCircle(cx,cy,r*k,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xff89c1f5);paint.setTextSize(r*.82f);paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(Typeface.DEFAULT);
                int save=c.save();c.rotate(degrees,cx,cy);c.drawText("♫",cx,cy-(paint.ascent()+paint.descent())/2,paint);c.restoreToCount(save);
            }
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(0x5584bdf0);c.drawCircle(cx,cy,r,paint);
        }
    }
}
