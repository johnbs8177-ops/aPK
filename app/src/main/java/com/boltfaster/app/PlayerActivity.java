package com.boltfaster.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;

public class PlayerActivity extends Activity {
    private VideoView video;
    private int position;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        video = new VideoView(this);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        setContentView(root);
        MediaController controls = new MediaController(this);
        controls.setAnchorView(video);
        video.setMediaController(controls);
        video.setOnPreparedListener(m -> video.start());
        video.setOnErrorListener((m, what, extra) -> {
            Toast.makeText(this, "Cannot play this video", Toast.LENGTH_LONG).show();
            finish();
            return true;
        });
        video.setVideoURI(getIntent().getData());
    }

    @Override protected void onPause() { position = video.getCurrentPosition(); super.onPause(); }
    @Override protected void onResume() { super.onResume(); if (position > 0) video.seekTo(position); }
}
