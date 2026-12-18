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
    static final long STALL_MS = 5_000;
    private boolean waiting;
    private final Runnable watchdog = () -> {
        waiting = false;
        if (awaitingAudio()) recover(0);
    };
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
    private boolean recorded;
    Library library;
    private boolean reconnecting;
    Station station;
    private Station nextCatalogEntry;
    int source;
    long deadline;
    Integer error;
    boolean failurePending;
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
                        if (!recorded && station != null && p.isPlaying() && hasSelectedUrl(p)) {
                            recorded = true;
                            if (library == null) library = new Library(RadioService.this);
                            library.played(station, source);
                        }
                        if (reconnecting && !p.getPlayWhenReady()) cancelRecovery();
                        if (!p.getPlayWhenReady()) usePendingEntry();
                        if (!reconnecting && station != null) {
                            // MediaSession controls go directly to ExoPlayer, bypassing tune().
                            // A failed session must start a fresh cycle. A pause during a
                            // pending switch can also leave the old URL loaded.
                            if (p.getPlayWhenReady() && events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
                                    && (error != null || !hasSelectedUrl(p))) {
                                tune(station, error == null ? source : 0);
                                return;
                            }
                            if (p.getPlayWhenReady() && (p.getPlaybackState() == Player.STATE_ENDED
                                    || p.getPlayerError() != null)) recover(station.sources.length() > 1 ? 200 : 900);
                            else updateWatchdog();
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
        nextCatalogEntry = null;
        source = index;
        attempts = 0;
        error = null;
        failurePending = false;
        open();
    }

    void refreshStation(Station updated) {
        if (station == null || updated == null || station.code.isEmpty()) return;
        String url = station.url(source);
        int line = updated.lineFor(url);
        if (active() && !reconnecting && !updated.url(line).equals(url)) {
            // Never interrupt working audio just because the new catalog dropped its URL.
            nextCatalogEntry = updated;
            return;
        }
        nextCatalogEntry = null;
        if (!updated.sources.toString().equals(station.sources.toString())) attempts = 0;
        station = updated;
        source = line;
    }

    Station availableStation() {
        return nextCatalogEntry == null ? station : nextCatalogEntry;
    }

    private boolean usePendingEntry() {
        if (nextCatalogEntry == null) return false;
        station = nextCatalogEntry;
        nextCatalogEntry = null;
        attempts = source = 0;
        return true;
    }

    private boolean hasSelectedUrl(Player p) {
        MediaItem item = p.getCurrentMediaItem();
        return item != null && item.localConfiguration != null
                && station.url(source).equals(item.localConfiguration.uri.toString());
    }

    private void open() {
        cancelRecovery();
        recorded = false;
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
        updateWatchdog();
        notifyUi();
    }

    // Media3 reports buffering both before the first sample and on an underrun.
    // Audio focus loss and user pauses must not count as a stalled stream.
    private boolean awaitingAudio() {
        return !reconnecting && station != null && player.getPlayWhenReady()
                && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                && player.getPlaybackState() == Player.STATE_BUFFERING;
    }

    private void updateWatchdog() {
        boolean buffering = awaitingAudio();
        if (buffering == waiting) return; // Extra player events must not extend the deadline.
        waiting = buffering;
        if (waiting) handler.postDelayed(watchdog, STALL_MS);
        else handler.removeCallbacks(watchdog);
    }

    private void recover(long delayMs) {
        if (reconnecting || !player.getPlayWhenReady()) return;
        cancelRecovery();
        if (!usePendingEntry()) {
            if (++attempts >= Math.max(2, station.sources.length())) {
                error = R.string.no_connection;
                failurePending = true;
                pause();
                return;
            }
            source = (source + 1) % station.sources.length();
        }
        reconnecting = true;
        player.stop();
        handler.postDelayed(retry, delayMs);
        notifyUi();
    }

    private void cancelRecovery() {
        reconnecting = false;
        waiting = false;
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(retry);
        handler.removeCallbacks(stablePlayback);
    }

    void pause() {
        cancelRecovery();
        player.pause();
        player.stop();
        usePendingEntry();
        notifyUi();
    }

    void forget() {
        failurePending = false;
        error = null;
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
        if (playing()) return R.string.live;
        if (reconnecting || (active() && attempts > 0))
            return station.sources.length() > 1 ? R.string.switching : R.string.reconnecting;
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
