package com.dani.twradio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;

/**
 * Lowers the radio while a navigation app speaks, then brings it back.
 *
 * The radio's sound comes from the head unit's own tuner, not from an Android player,
 * so Android cannot lower it for us. Instead the app holds audio focus as a media
 * player that "pauses when ducked": when navigation asks to speak over us, Android
 * tells us, and we lower the system media volume to the chosen share for as long as
 * the voice lasts. Off by default; whether it helps depends on how the unit mixes the
 * tuner with navigation, which is why it is a setting and every step is logged.
 */
final class NavDuck implements AudioManager.OnAudioFocusChangeListener {
    private static NavDuck instance;

    static synchronized NavDuck get(Context c) {
        if (instance == null) instance = new NavDuck(c.getApplicationContext());
        return instance;
    }

    private final AudioManager am;
    private AudioFocusRequest req;
    private boolean held, ducked;
    private int savedVolume = -1, percent = 30;

    private NavDuck(Context c) {
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    }

    /** Holds or lets go of audio focus to match the setting. */
    void apply(Store st) {
        percent = Math.max(10, Math.min(90, st.duckPercent));
        if (st.duckNav) hold(); else release();
    }

    private void hold() {
        if (am == null || held) return;
        try {
            req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setWillPauseWhenDucked(true)          // so we are told, and do the lowering ourselves
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(this)
                    .build();
            int r = am.requestAudioFocus(req);
            held = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            RadioCore.get().log("nav duck: focus " + (held ? "held" : "refused (" + r + ")"));
        } catch (Exception e) {
            RadioCore.get().log("nav duck: " + e);
        }
    }

    void release() {
        restore();
        if (am != null && req != null && held) {
            try { am.abandonAudioFocusRequest(req); } catch (Exception ignored) { }
            RadioCore.get().log("nav duck: focus released");
        }
        held = false;
    }

    @Override public void onAudioFocusChange(int change) {
        RadioCore.get().log("nav duck: focus change " + change);
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                lower();
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                restore();
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                // another media app took over for good: give the volume back, keep listening
                restore();
                held = false;
                break;
        }
    }

    private void lower() {
        if (am == null || ducked) return;
        try {
            savedVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int target = Math.max(1, Math.round(savedVolume * percent / 100f));
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            ducked = true;
            RadioCore.get().log("nav duck: volume " + savedVolume + " -> " + target);
        } catch (Exception e) {
            RadioCore.get().log("nav duck lower: " + e);
        }
    }

    private void restore() {
        if (am == null || !ducked) return;
        try {
            if (savedVolume >= 0) am.setStreamVolume(AudioManager.STREAM_MUSIC, savedVolume, 0);
            RadioCore.get().log("nav duck: volume back to " + savedVolume);
        } catch (Exception e) {
            RadioCore.get().log("nav duck restore: " + e);
        }
        ducked = false;
    }
}
