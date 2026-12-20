package fr.unsonmis.app;

import android.app.Activity;
import android.os.Bundle;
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

public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WebView web;
    private MediaController controller;
    private MediaItem pendingMediaItem;
    private ListenableFuture<MediaController> controllerFuture;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(android.graphics.Color.BLACK);
        getWindow().setNavigationBarColor(android.graphics.Color.BLACK);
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
        web.loadUrl("https://lpcdjn-hub.github.io/unsonmis/?appbuild=20261219-7");

        SessionToken token = new SessionToken(this, new android.content.ComponentName(this, PlaybackService.class));
        controllerFuture = new MediaController.Builder(this, token).buildAsync();
        controllerFuture.addListener(() -> {
            try {
                controller = controllerFuture.get();
                controller.addListener(new Player.Listener() {
                    @Override public void onPlayerError(PlaybackException error) {
                        runOnUiThread(() -> sendStatus("Erreur audio : " + safeMessage(error)));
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
            sendStatus("Recherche NewPipe en cours…");
            worker.execute(() -> {
                try {
                    StreamingService service = NewPipe.getService("YouTube");
                    SearchInfo info = SearchInfo.getInfo(service, service.getSearchQHFactory().fromQuery(q));
                    JSONArray array = new JSONArray();
                    for (InfoItem item : info.getRelatedItems()) {
                        if (!(item instanceof StreamInfoItem)) continue;
                        StreamInfoItem stream = (StreamInfoItem)item;
                        JSONObject row = new JSONObject();
                        row.put("title", stream.getName());
                        row.put("artist", stream.getUploaderName());
                        row.put("url", stream.getUrl());
                        array.put(row);
                    }
                    final String payload = array.toString();
                    runOnUiThread(() -> {
                        if (web != null) web.evaluateJavascript("window.onNativeNewPipeResults && window.onNativeNewPipeResults(" + JSONObject.quote(payload) + ")", null);
                        sendStatus(array.length() + " résultats trouvés · touche un titre pour écouter");
                    });
                } catch (Exception e) { sendStatus("Recherche indisponible : " + safeMessage(e)); }
            });
        }

        @JavascriptInterface public void play(String url, String title, String artist) {
            worker.execute(() -> {
                try {
                    StreamInfo info = StreamInfo.getInfo(url);
                    List<AudioStream> streams = info.getAudioStreams();
                    if (streams == null || streams.isEmpty()) throw new IllegalStateException("Aucun flux audio disponible.");
                    // Prefer M4A/AAC: it is supported by virtually all Android devices.
                    // Fall back to the highest-bitrate stream when AAC is unavailable.
                    AudioStream best = null;
                    for (AudioStream candidate : streams) {
                        if (candidate.getFormat() == MediaFormat.M4A) {
                            best = candidate;
                            break;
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
                    MediaItem item = builder.build();
                    final String selectedFormat = best.getFormat() == null ? "format inconnu" : best.getFormat().getMimeType();
                    final int selectedBitrate = best.getAverageBitrate();
                    runOnUiThread(() -> {
                        if (controller == null) { pendingMediaItem = item; sendStatus("Lecteur en connexion · " + selectedFormat); }
                        else {
                            sendStatus("Flux audio obtenu · " + selectedFormat + (selectedBitrate > 0 ? " · " + selectedBitrate + " kbit/s" : ""));
                            startPlayback(item);
                        }
                    });
                } catch (Exception e) { sendStatus("Lecture impossible : " + safeMessage(e)); }
            });
        }

        @JavascriptInterface public void pause() { runOnUiThread(() -> { if (controller != null) controller.pause(); }); }
        @JavascriptInterface public void resume() { runOnUiThread(() -> { if (controller != null) controller.play(); }); }
    }


    private void syncNativePlayerToWeb() {
        if (web == null || controller == null || controller.getCurrentMediaItem() == null) return;
        MediaMetadata metadata = controller.getCurrentMediaItem().mediaMetadata;
        String title = metadata.title == null ? "Musique NewPipe" : metadata.title.toString();
        String artist = metadata.artist == null ? "Artiste inconnu" : metadata.artist.toString();
        boolean playing = controller.isPlaying();
        String js = "window.onNativeTrackState && window.onNativeTrackState("
            + JSONObject.quote(title) + "," + JSONObject.quote(artist) + "," + playing + ")";
        web.evaluateJavascript(js, null);
    }

    private void startPlayback(MediaItem item) {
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
        if (controllerFuture != null) MediaController.releaseFuture(controllerFuture);
        if (web != null) { web.removeJavascriptInterface("UNSONMISNewPipe"); web.destroy(); web = null; }
        worker.shutdownNow();
        super.onDestroy();
    }
}