package tw.local.player;

import android.app.Activity;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.util.Log;
import android.view.*;

/** 像影片 App 一樣：要音訊焦點、有 MediaSession、保持螢幕亮，離開畫面就暫停；每個事件都記下來。 */
public class P extends Activity implements SurfaceHolder.Callback {
    MediaPlayer mp; MediaSession ms; AudioManager am; boolean ready; AudioFocusRequest req;
    final Handler h = new Handler(Looper.getMainLooper());
    void log(String s) { Log.i("Player", getPackageName().substring(9) + " " + s + " pos=" + (mp != null && ready ? mp.getCurrentPosition() : -1)); }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SurfaceView v = new SurfaceView(this); setContentView(v); v.getHolder().addCallback(this);
        // 兩個播放器要有不同的內部編號，否則系統以為是同一個 App
        if (getPackageName().endsWith("2")) for (int i = 0; i < 50; i++) System.identityHashCode(new Object());
        am = getSystemService(AudioManager.class);
        am.hashCode(); ms = new MediaSession(this, "p"); ms.setActive(true);
        mp = MediaPlayer.create(this, getResources().getIdentifier("v", "raw", getPackageName()));
        mp.setLooping(true); ready = true;
    }
    void state(int s) {
        ms.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE)
            .setState(s, mp.getCurrentPosition(), 1f).build());
    }
    void play() {
        if (req == null) req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener(c -> { log("焦點變化 " + c); if (c < 0) pause("失去音訊焦點"); }).build();
        log("要焦點 " + am.requestAudioFocus(req)); mp.start(); state(PlaybackState.STATE_PLAYING);
    }
    @Override public boolean onTouchEvent(MotionEvent e) { if (e.getAction() == MotionEvent.ACTION_DOWN) { log("點一下"); play(); } return true; }
    void pause(String why) { log("暫停：" + why); if (mp.isPlaying()) mp.pause(); state(PlaybackState.STATE_PAUSED); }
    @Override public void surfaceCreated(SurfaceHolder s) { log("surfaceCreated"); mp.setDisplay(s); }
    @Override public void surfaceChanged(SurfaceHolder s, int f, int w, int hh) { log("surface " + w + "x" + hh); }
    @Override public void surfaceDestroyed(SurfaceHolder s) { log("surfaceDestroyed"); mp.setDisplay(null); }
    @Override protected void onStart() { super.onStart(); log("onStart"); if (!mp.isPlaying()) play(); }
    @Override protected void onStop() { super.onStop(); pause("onStop"); }
    @Override protected void onResume() { super.onResume(); log("onResume"); }
    @Override protected void onPause() { super.onPause(); log("onPause"); }
    @Override public void onWindowFocusChanged(boolean f) { log("window focus " + f); }
    @Override public void onTopResumedActivityChanged(boolean t) { log("top resumed " + t); }
    @Override protected void onDestroy() { log("onDestroy"); mp.release(); ms.release(); ready = false; super.onDestroy(); }
}
