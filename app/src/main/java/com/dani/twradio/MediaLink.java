package com.dani.twradio;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;

/**
 * Shows what is playing outside the app: the ongoing notification, the
 * home-screen widget and (optional, off by default) Android's media session,
 * which launchers use for their "now playing" card.
 */
final class MediaLink implements Controller.UiListener {

    static final String CHANNEL = "radio";

    private final Context c;
    private final Controller ctl;
    private MediaSession session;
    private String last = "";

    MediaLink(Context c, Controller ctl) {
        this.c = c.getApplicationContext();
        this.ctl = ctl;
        ctl.addUi(this);
        update();
    }

    static Notification notification(Context c, String title, String text) {
        PendingIntent pi = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    @Override public void onStateChanged() { update(); }

    @Override public void onStatus(String text) { }

    String title() {
        RadioCore core = ctl.core;
        if (!core.connected) return "רדיו – אין חיבור";
        Store.Station st = ctl.currentStation();
        if (st != null) return st.label();
        if (!core.ps.isEmpty()) return core.ps;
        return core.freq > 0 ? RadioCore.formatFreq(core.freq) + " " + RadioCore.unit(core.freq) : "רדיו";
    }

    String subtitle() {
        RadioCore core = ctl.core;
        String f = core.freq > 0 ? RadioCore.formatFreq(core.freq) + " " + RadioCore.unit(core.freq) : "";
        return core.rt.isEmpty() ? f : f + " · " + core.rt;
    }

    void update() {
        String t = title(), sub = subtitle();
        String key = t + "|" + sub + "|" + ctl.store.mediaSession;
        if (key.equals(last)) return;
        last = key;

        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(1, notification(c, t, sub));

        RadioWidget.updateAll(c, t, sub);

        if (ctl.store.mediaSession) {
            if (session == null) {
                session = new MediaSession(c, "TwRadio");
                session.setCallback(new MediaSession.Callback() {
                    @Override public void onSkipToNext() { ctl.stepList(true); }
                    @Override public void onSkipToPrevious() { ctl.stepList(false); }
                    @Override public void onPlay() { ctl.core.takeAudio(); }
                });
                session.setPlaybackState(new PlaybackState.Builder()
                        .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_SKIP_TO_NEXT
                                | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                        .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                        .build());
                session.setActive(true);
            }
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, t)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, t)
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, sub)
                    .build());
        } else if (session != null) {
            session.setActive(false);
            session.release();
            session = null;
        }
    }
}
