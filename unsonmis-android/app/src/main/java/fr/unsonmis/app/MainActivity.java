package fr.unsonmis.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;
import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService searchWorker = Executors.newFixedThreadPool(2);
    private volatile int searchRequestId = 0;
    private volatile Future<?> activeSearchTask;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressSync = new Runnable() {
        @Override public void run() {
            syncNativeProgressToWeb();
            mainHandler.postDelayed(this, 500);
        }
    };
    private WebView web;
    private MediaController controller;
    private MediaItem pendingMediaItem;
    private ListenableFuture<MediaController> controllerFuture;
    private volatile String activeSourceUrl;
    private volatile String activeTrackTitle;
    private volatile String activeTrackArtist;
    private volatile int playbackRequestId = 0;
    private int retryCount = 0;
    private volatile boolean playbackIntended = false;
    private volatile List<NativeTrack> nativeResults = new ArrayList<>();
    private volatile int nativeTrackIndex = -1;

    private static final class NativeTrack {
        final String url, title, artist;
        NativeTrack(String url, String title, String artist) {
            this.url = url; this.title = title; this.artist = artist;
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(android.graphics.Color.BLACK);
        getWindow().setNavigationBarColor(android.graphics.Color.BLACK);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        NewPipe.init(new ExtractorDownloader());

        web = new WebView(this);
        web.setBackgroundColor(android.graphics.Color.BLACK);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // Explicitly report whether the native Android bridge is visible to this page.
                view.evaluateJavascript(
                    "(function(){var ok=!!window.UNSONMISNewPipe;if(window.onNativeAppDetected)window.onNativeAppDetected(ok);return ok;})()",
                    null
                );
                syncNativePlayerToWeb();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("unsonmis".equals(uri.getScheme()) && "search".equals(uri.getHost())) {
                    String query = uri.getQueryParameter("q");
                    if (query != null && !query.trim().isEmpty()) new NewPipeBridge().search(query);
                    return true;
                }
                return false;
            }
        });
        web.addJavascriptInterface(new NewPipeBridge(), "UNSONMISNewPipe");
        setContentView(web);
        web.clearCache(true);
        web.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_NO_CACHE);
        web.loadUrl("https://lpcdjn-hub.github.io/unsonmis/?appbuild=20261220-8");

        SessionToken token = new SessionToken(this, new android.content.ComponentName(this, PlaybackService.class));
        controllerFuture = new MediaController.Builder(this, token).buildAsync();
        controllerFuture.addListener(() -> {
            try {
                controller = controllerFuture.get();
                mainHandler.removeCallbacks(progressSync);
                mainHandler.post(progressSync);
                controller.addListener(new Player.Listener() {
                    @Override public void onPlayerError(PlaybackException error) {
                        android.util.Log.e("UNSONMIS-PLAYER", "Media3 playback failure", error);
                        runOnUiThread(() -> {
                            sendStatus("Coupure audio (" + PlaybackException.getErrorCodeName(error.errorCode) + ") · reconnexion automatique…");
                            if (playbackIntended) retryCurrentTrack();
                        });
                    }
                    @Override public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                        android.util.Log.i("UNSONMIS-PLAYER", "playWhenReady=" + playWhenReady + ", reason=" + reason);
                        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                            playbackIntended = playWhenReady;
                        }
                        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                            playbackIntended = false;
                        }
                    }
                    @Override public void onPlaybackStateChanged(int state) {
                        if (state == Player.STATE_BUFFERING) {
                            runOnUiThread(() -> sendStatus("Reconnexion au flux audio…"));
                        } else if (state == Player.STATE_READY && controller != null && controller.getPlayWhenReady()) {
                            retryCount = 0;
                            runOnUiThread(() -> sendStatus("Lecture en cours dans UNSONMIS."));
                        } else if (state == Player.STATE_ENDED && playbackIntended) {
                            runOnUiThread(() -> playNextNativeTrack(false));
                        }
                    }
                    @Override public void onIsPlayingChanged(boolean playing) {
                        runOnUiThread(() -> {
                            if (playing) sendStatus("Lecture en cours dans UNSONMIS.");
                            syncNativePlayerToWeb();
                        });
                    }
                    @Override public void onMediaItemTransition(MediaItem item, int reason) {
                        runOnUiThread(() -> syncNativePlayerToWeb());
                    }
                });
                if (pendingMediaItem != null) {
                    MediaItem item = pendingMediaItem;
                    pendingMediaItem = null;
                    startPlayback(item);
                }
            } catch (Exception e) { sendStatus("Connexion au lecteur impossible : " + safeMessage(e)); }
        }, Runnable::run);
        handleSearchIntent(getIntent());
    }

    public final class NewPipeBridge {
        @JavascriptInterface public void search(String query) {
            final String q = query == null ? "" : query.trim();
            if (q.isEmpty()) { sendStatus("Entre un artiste ou un titre."); return; }
            final int requestId = ++searchRequestId;
            sendStatus("Recherche NewPipe en cours…");
            Future<?> previousTask = activeSearchTask;
            if (previousTask != null) previousTask.cancel(true);
            final Runnable timeout = () -> {
                if (requestId == searchRequestId) {
                    searchRequestId++;
                    Future<?> task = activeSearchTask;
                    if (task != null) task.cancel(true);
                    if (web != null) web.evaluateJavascript(
                        "window.onNativeNewPipeResults && window.onNativeNewPipeResults([])", null);
                    sendStatus("Recherche expirée. Réessaie avec un titre plus court ou vérifie la connexion.");
                }
            };
            mainHandler.postDelayed(timeout, 30000);
            activeSearchTask = searchWorker.submit(() -> {
                try {
                    StreamingService service = NewPipe.getService("YouTube");
                    SearchInfo info = SearchInfo.getInfo(service, service.getSearchQHFactory().fromQuery(q));
                    JSONArray array = new JSONArray();
                    List<NativeTrack> foundTracks = new ArrayList<>();
                    for (InfoItem item : info.getRelatedItems()) {
                        if (!(item instanceof StreamInfoItem)) continue;
                        StreamInfoItem stream = (StreamInfoItem)item;
                        JSONObject row = new JSONObject();
                        row.put("title", stream.getName());
                        row.put("artist", stream.getUploaderName());
                        row.put("url", stream.getUrl());
                        array.put(row);
                        foundTracks.add(new NativeTrack(stream.getUrl(), stream.getName(), stream.getUploaderName()));
                    }
                    final String payload = array.toString();
                    runOnUiThread(() -> {
                        if (requestId != searchRequestId) return;
                        nativeResults = foundTracks;
                        nativeTrackIndex = -1;
                        mainHandler.removeCallbacks(timeout);
                        if (web != null) web.evaluateJavascript("window.onNativeNewPipeResults && window.onNativeNewPipeResults(" + JSONObject.quote(payload) + ")", null);
                        sendStatus(array.length() + " résultats trouvés · touche un titre pour écouter");
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        if (requestId != searchRequestId) return;
                        mainHandler.removeCallbacks(timeout);
                        if (web != null) web.evaluateJavascript("window.onNativeNewPipeResults && window.onNativeNewPipeResults([])", null);
                        sendStatus("Recherche indisponible : " + safeMessage(e));
                    });
                }
            });
        }

        @JavascriptInterface public void play(String url, String title, String artist) {
            activeSourceUrl = url;
            activeTrackTitle = title;
            activeTrackArtist = artist;
            List<NativeTrack> snapshot = nativeResults;
            for (int i = 0; i < snapshot.size(); i++) {
                if (snapshot.get(i).url.equals(url)) { nativeTrackIndex = i; break; }
            }
            playbackRequestId++;
            retryCount = 0;
            playbackIntended = true;
            resolveAndStart(url, title, artist, playbackRequestId, false);
        }

        @JavascriptInterface public void next() {
            runOnUiThread(() -> playNextNativeTrack(false));
        }

        @JavascriptInterface public void previous() {
            runOnUiThread(() -> playNextNativeTrack(true));
        }

        @JavascriptInterface public void pause() {
            playbackIntended = false;
            runOnUiThread(() -> { if (controller != null) controller.pause(); });
        }
        @JavascriptInterface public void resume() {
            playbackIntended = true;
            runOnUiThread(() -> { if (controller != null) controller.play(); });
        }

        @JavascriptInterface public void seekToPercent(int percent) {
            runOnUiThread(() -> {
                if (controller == null) return;
                long duration = controller.getDuration();
                if (duration <= 0) return;
                int safePercent = Math.max(0, Math.min(100, percent));
                controller.seekTo((duration * safePercent) / 100L);
            });
        }
    }


    private void playNextNativeTrack(boolean previous) {
        List<NativeTrack> snapshot = nativeResults;
        if (snapshot == null || snapshot.isEmpty()) {
            sendStatus("Fais d'abord une recherche NewPipe pour obtenir une liste de morceaux.");
            return;
        }
        int nextIndex;
        if (nativeTrackIndex < 0) nextIndex = 0;
        else nextIndex = previous
                ? (nativeTrackIndex - 1 + snapshot.size()) % snapshot.size()
                : (nativeTrackIndex + 1) % snapshot.size();
        NativeTrack track = snapshot.get(nextIndex);
        nativeTrackIndex = nextIndex;
        activeSourceUrl = track.url;
        activeTrackTitle = track.title;
        activeTrackArtist = track.artist;
        playbackRequestId++;
        retryCount = 0;
        playbackIntended = true;
        resolveAndStart(track.url, track.title, track.artist, playbackRequestId, false);
    }

    private void syncNativePlayerToWeb() {
        if (web == null || controller == null || controller.getCurrentMediaItem() == null) return;
        MediaMetadata metadata = controller.getCurrentMediaItem().mediaMetadata;
        String title = metadata.title == null ? "Musique NewPipe" : metadata.title.toString();
        String artist = metadata.artist == null ? "Artiste inconnu" : metadata.artist.toString();
        boolean playing = controller.getPlayWhenReady();
        String js = "window.onNativeTrackState && window.onNativeTrackState("
            + JSONObject.quote(title) + "," + JSONObject.quote(artist) + "," + playing + ")";
        web.evaluateJavascript(js, null);
    }

    private void syncNativeProgressToWeb() {
        if (web == null || controller == null || controller.getCurrentMediaItem() == null) return;
        long duration = controller.getDuration();
        if (duration <= 0) return;
        long position = Math.max(0L, controller.getCurrentPosition());
        String js = "window.onNativeProgress && window.onNativeProgress(" + position + "," + duration + ")";
        web.evaluateJavascript(js, null);
    }

    private MediaItem resolveAudioMediaItem(String sourceUrl, String title, String artist) throws Exception {
        StreamInfo info = StreamInfo.getInfo(sourceUrl);
        List<AudioStream> streams = info.getAudioStreams();
        if (streams == null || streams.isEmpty()) throw new IllegalStateException("Aucun flux audio disponible.");

        AudioStream best = null;
        for (AudioStream candidate : streams) {
            if (candidate.getFormat() == MediaFormat.M4A
                    && (best == null || candidate.getAverageBitrate() > best.getAverageBitrate())) {
                best = candidate;
            }
        }
        if (best == null) {
            best = streams.get(0);
            for (AudioStream candidate : streams) {
                if (candidate.getAverageBitrate() > best.getAverageBitrate()) best = candidate;
            }
        }

        Uri uri = Uri.parse(best.getContent());
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase();
        MediaItem.Builder builder = new MediaItem.Builder().setUri(uri)
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(title).setArtist(artist).build());
        if (path.endsWith(".m3u8")) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8);
        } else if (best.getFormat() != null && best.getFormat().getMimeType() != null) {
            builder.setMimeType(best.getFormat().getMimeType());
        }
        return builder.build();
    }

    private void resolveAndStart(String sourceUrl, String title, String artist, int requestId, boolean retry) {
        worker.execute(() -> {
            try {
                MediaItem item = resolveAudioMediaItem(sourceUrl, title, artist);
                runOnUiThread(() -> {
                    if (requestId != playbackRequestId) return;
                    if (controller == null) {
                        pendingMediaItem = item;
                        sendStatus("Lecteur en connexion…");
                    } else {
                        controller.setMediaItem(item);
                        controller.prepare();
                        controller.play();
                        sendStatus(retry ? "Flux actualisé · reprise de la lecture…" : "Démarrage du morceau…");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (requestId == playbackRequestId) {
                        sendStatus((retry ? "Reprise impossible : " : "Lecture impossible : ") + safeMessage(e));
                    }
                });
            }
        });
    }

    private void retryCurrentTrack() {
        if (activeSourceUrl == null || activeSourceUrl.trim().isEmpty()) return;
        if (!playbackIntended) return;
        if (retryCount >= 5) {
            sendStatus("Le flux est toujours indisponible après 5 reconnexions. Vérifie le réseau puis relance le morceau.");
            return;
        }
        retryCount++;
        final int attempt = retryCount;
        final int requestId = playbackRequestId;
        final String sourceUrl = activeSourceUrl;
        final String title = activeTrackTitle == null ? "Musique NewPipe" : activeTrackTitle;
        final String artist = activeTrackArtist == null ? "Artiste inconnu" : activeTrackArtist;
        sendStatus("Flux interrompu · reconnexion " + attempt + "/5…");
        worker.execute(() -> {
            long delayMs = Math.min(12000L, 1500L * (1L << (attempt - 1)));
            try { Thread.sleep(delayMs); } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            if (requestId == playbackRequestId && playbackIntended) {
                try {
                    MediaItem item = resolveAudioMediaItem(sourceUrl, title, artist);
                    runOnUiThread(() -> {
                        if (requestId != playbackRequestId || controller == null || !playbackIntended) return;
                        controller.setMediaItem(item);
                        controller.prepare();
                        controller.play();
                        sendStatus("Flux renouvelé · reprise de la lecture…");
                    });
                } catch (Exception e) {
                    sendStatus("Reprise impossible : " + safeMessage(e));
                }
            }
        });
    }

    private void startPlayback(MediaItem item) {
        playbackIntended = true;
        if (controller == null) { pendingMediaItem = item; return; }
        controller.setMediaItem(item);
        controller.prepare();
        controller.play();
        sendStatus("Démarrage du morceau dans le lecteur intégré…");
    }

    private void sendStatus(String message) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript("window.onNativeNewPipeStatus && window.onNativeNewPipeStatus(" + JSONObject.quote(message) + ")", null);
        });
    }

    private String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? error.getClass().getSimpleName() : message;
    }

    private String describePlaybackError(Throwable error) {
        StringBuilder details = new StringBuilder(safeMessage(error));
        Throwable cause = error.getCause();
        int depth = 0;
        while (cause != null && cause != error && depth < 5) {
            String message = safeMessage(cause);
            if (!message.equals(details.toString())) details.append(" → ").append(message);
            cause = cause.getCause();
            depth++;
        }
        return details.toString();
    }

    private void handleSearchIntent(android.content.Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri data = intent.getData();
        if ("unsonmis".equals(data.getScheme()) && "search".equals(data.getHost())) {
            String query = data.getQueryParameter("q");
            if (query != null && !query.trim().isEmpty() && web != null) {
                web.postDelayed(() -> web.evaluateJavascript("document.getElementById('newPipeHomeQuery').value=" + JSONObject.quote(query) + ";document.getElementById('newPipeHomeSearch').requestSubmit();", null), 1200);
            }
        }
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSearchIntent(intent);
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        mainHandler.removeCallbacks(progressSync);
        if (controllerFuture != null) MediaController.releaseFuture(controllerFuture);
        if (web != null) { web.removeJavascriptInterface("UNSONMISNewPipe"); web.destroy(); web = null; }
        worker.shutdownNow();
        searchWorker.shutdownNow();
        super.onDestroy();
    }
}