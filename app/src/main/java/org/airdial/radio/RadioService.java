package org.airdial.radio;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.*;

import androidx.media3.common.*;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

@androidx.media3.common.util.UnstableApi
public final class RadioService extends MediaSessionService {
    static final String LOCAL = "org.airdial.radio.LOCAL";

    final class LocalBinder extends Binder {
        RadioService get() {
            return RadioService.this;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalBinder binder = new LocalBinder();
    private ExoPlayer player;
    private MediaSession session;
    private final Runnable watchdog = this::recover;
    private final Runnable retry = () -> {
        // A headset or media control can pause during the gap between streams.
        if (player.getPlayWhenReady()) open();
        else cancelRecovery();
    };
    private final Runnable stablePlayback = () -> {
        if (player.isPlaying()) attempts = 0;
    };
    private final Runnable sleep =
            () -> {
                deadline = 0;
                pause();
            };
    private int attempts;
    private boolean reconnecting;
    Station station;
    int source;
    long deadline;
    Integer error;
    Runnable observer;

    @Override
    public void onCreate() {
        super.onCreate();
        DefaultHttpDataSource.Factory http =
                new DefaultHttpDataSource.Factory()
                        .setUserAgent("WanderDial/" + BuildConfig.VERSION_NAME + " (Android)")
                        .setAllowCrossProtocolRedirects(true)
                        .setConnectTimeoutMs(8000)
                        .setReadTimeoutMs(14000);
        DefaultMediaSourceFactory media =
                new DefaultMediaSourceFactory(http)
                        .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(1));
        player =
                new ExoPlayer.Builder(this)
                        .setMediaSourceFactory(media)
                        .setAudioAttributes(AudioAttributes.DEFAULT, true)
                        .setHandleAudioBecomingNoisy(true)
                        .setWakeMode(C.WAKE_MODE_NETWORK)
                        .build();
        player.setTrackSelectionParameters(
                player.getTrackSelectionParameters()
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                        .build());
        player.addListener(
                new Player.Listener() {
                    @Override
                    public void onIsPlayingChanged(boolean playing) {
                        handler.removeCallbacks(stablePlayback);
                        if (playing) handler.postDelayed(stablePlayback, 30000);
                    }

                    @Override
                    public void onEvents(Player p, Player.Events events) {
                        if (reconnecting && !p.getPlayWhenReady()) cancelRecovery();
                        if (!reconnecting && station != null) {
                            if (p.isPlaying()) {
                                handler.removeCallbacks(watchdog);
                            } else if (!p.getPlayWhenReady()) {
                                handler.removeCallbacks(watchdog);
                            } else if (p.getPlaybackState() == Player.STATE_ENDED
                                    || p.getPlayerError() != null) {
                                recover();
                            } else if (p.getPlaybackState() == Player.STATE_BUFFERING
                                    && events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) {
                                handler.removeCallbacks(watchdog);
                                handler.postDelayed(watchdog, 18500);
                            }
                        }
                        notifyUi();
                    }
                });
        Intent reopen =
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        session =
                new MediaSession.Builder(this, player)
                        .setSessionActivity(
                                PendingIntent.getActivity(
                                        this,
                                        1,
                                        reopen,
                                        PendingIntent.FLAG_IMMUTABLE
                                                | PendingIntent.FLAG_UPDATE_CURRENT))
                        .build();
        addSession(session);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return LOCAL.equals(intent.getAction()) ? binder : super.onBind(intent);
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo caller) {
        return session;
    }

    void tune(Station next, int index) {
        station = next;
        source = index;
        attempts = 0;
        error = null;
        open();
    }

    private void open() {
        cancelRecovery();
        String url = station.url(source);
        MediaItem.Builder item =
                new MediaItem.Builder()
                        .setUri(url)
                        .setMediaMetadata(
                                new MediaMetadata.Builder()
                                        .setTitle(station.name)
                                        .setArtist(artist())
                                        .setIsPlayable(true)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                                        .build());
        if (station.format(source).equals("HLS")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player.setMediaItem(item.build());
        player.prepare();
        player.play();
        handler.postDelayed(watchdog, 18500);
        notifyUi();
    }

    private void recover() {
        if (reconnecting || !player.getPlayWhenReady()) return;
        handler.removeCallbacks(watchdog);
        if (++attempts >= Math.max(2, station.sources.length())) {
            error = R.string.no_connection;
            pause();
            return;
        }
        reconnecting = true;
        source = (source + 1) % station.sources.length();
        player.stop();
        handler.postDelayed(retry, 900);
        notifyUi();
    }

    private void cancelRecovery() {
        reconnecting = false;
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(retry);
        handler.removeCallbacks(stablePlayback);
    }

    void pause() {
        cancelRecovery();
        player.pause();
        player.stop();
        notifyUi();
    }

    void forget() {
        pause();
        station = null;
        player.clearMediaItems();
    }

    void timer(int minutes) {
        handler.removeCallbacks(sleep);
        deadline = 0;
        if (minutes > 0) {
            deadline = SystemClock.elapsedRealtime() + minutes * 60000L;
            handler.postDelayed(sleep, minutes * 60000L);
        }
        notifyUi();
    }

    boolean active() {
        return player.getPlayWhenReady() || reconnecting;
    }

    boolean playing() {
        return player.isPlaying();
    }

    private String artist() {
        Context context = Language.wrap(this);
        return Language.region(context, station) + " · " + Language.display(context, station.genre);
    }

    void refreshMetadata() {
        MediaItem current = player.getCurrentMediaItem();
        if (station == null || current == null) return;
        String next = artist();
        if (next.contentEquals(current.mediaMetadata.artist == null ? "" : current.mediaMetadata.artist)) return;
        MediaMetadata metadata = current.mediaMetadata.buildUpon().setArtist(next).build();
        player.replaceMediaItem(player.getCurrentMediaItemIndex(), current.buildUpon().setMediaMetadata(metadata).build());
    }

    int status() {
        if (error != null) return R.string.failed;
        if (reconnecting) return station.sources.length() > 1 ? R.string.switching : R.string.reconnecting;
        if (playing()) return R.string.live;
        return active() ? R.string.connecting : R.string.paused;
    }

    private void notifyUi() {
        if (observer != null) observer.run();
    }

    @Override
    public void onDestroy() {
        observer = null;
        handler.removeCallbacksAndMessages(null);
        session.release();
        player.release();
        super.onDestroy();
    }
}
