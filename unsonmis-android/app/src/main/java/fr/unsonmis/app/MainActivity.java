package fr.unsonmis.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import org.schabi.newpipe.extractor.InfoItem;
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
    private LinearLayout results;
    private TextView status;
    private EditText search;
    private MediaController controller;
    private ListenableFuture<MediaController> controllerFuture;
    private final int red = Color.rgb(220, 30, 45);
    private final int gold = Color.rgb(255, 202, 24);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        NewPipe.init(new ExtractorDownloader());
        buildScreen();
        handleSearchIntent(getIntent());
        SessionToken token = new SessionToken(this, new android.content.ComponentName(this, PlaybackService.class));
        controllerFuture = new MediaController.Builder(this, token).buildAsync();
        controllerFuture.addListener(() -> {
            try { controller = controllerFuture.get(); }
            catch (Exception e) { showStatus("Le lecteur n'a pas pu démarrer."); }
        }, Runnable::run);
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSearchIntent(intent);
    }

    private void handleSearchIntent(android.content.Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri data = intent.getData();
        if ("unsonmis".equals(data.getScheme()) && "search".equals(data.getHost())) {
            String query = data.getQueryParameter("q");
            if (query != null && !query.trim().isEmpty()) {
                search.setText(query.trim());
                search.setSelection(search.length());
                search();
            }
        }
    }

    private void buildScreen() {
        LinearLayout page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(20, 26, 20, 18); page.setBackgroundColor(Color.rgb(8,8,10));
        TextView logo = new TextView(this); logo.setText("UNSONMIS"); logo.setTextColor(Color.WHITE); logo.setTextSize(30); logo.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD_ITALIC)); logo.setGravity(Gravity.CENTER); page.addView(logo);
        TextView tagline = new TextView(this); tagline.setText("On n’arrête pas un peuple qui danse"); tagline.setTextColor(gold); tagline.setGravity(Gravity.CENTER); tagline.setPadding(0,4,0,22); page.addView(tagline);
        TextView heading = new TextView(this); heading.setText("🎧  Explorer la musique"); heading.setTextColor(Color.WHITE); heading.setTextSize(21); heading.setTypeface(null,Typeface.BOLD); page.addView(heading);
        search = new EditText(this); search.setSingleLine(true); search.setHint("Artiste, morceau ou DJ set…"); search.setHintTextColor(0xff999999); search.setTextColor(Color.WHITE); search.setPadding(14,8,14,8); search.setBackgroundTintList(android.content.res.ColorStateList.valueOf(gold)); page.addView(search);
        Button find = new Button(this); find.setText("RECHERCHER"); find.setTextColor(Color.WHITE); find.setBackgroundTintList(android.content.res.ColorStateList.valueOf(red)); page.addView(find); find.setOnClickListener(v -> search());
        search.setOnEditorActionListener((v, action, event) -> { search(); return true; });
        status = new TextView(this); status.setTextColor(0xffdddddd); status.setPadding(0,14,0,8); page.addView(status);
        ScrollView scroll = new ScrollView(this); results = new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL); scroll.addView(results); page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView footer = new TextView(this); footer.setText("LECTURE EN ARRIÈRE-PLAN · FAVORIS À VENIR"); footer.setTextColor(gold); footer.setGravity(Gravity.CENTER); footer.setPadding(0,16,0,4); page.addView(footer);
        setContentView(page);
    }

    private void search() {
        String query = search.getText().toString().trim();
        if (query.isEmpty()) { showStatus("Entre un artiste, un titre ou un DJ set."); return; }
        showStatus("Recherche en cours…"); results.removeAllViews();
        worker.execute(() -> {
            try {
                StreamingService service = NewPipe.getService("YouTube");
                SearchInfo info = SearchInfo.getInfo(service, service.getSearchQHFactory().fromQuery(query));
                List<StreamInfoItem> found = new ArrayList<>();
                for (InfoItem item : info.getRelatedItems()) if (item instanceof StreamInfoItem) found.add((StreamInfoItem)item);
                runOnUiThread(() -> {
                    showStatus(found.size() + " résultats trouvés");
                    for (StreamInfoItem item : found) addResult(item);
                });
            } catch (Exception e) { runOnUiThread(() -> showStatus("Recherche indisponible : " + safeMessage(e))); }
        });
    }

    private void addResult(StreamInfoItem item) {
        Button row = new Button(this); row.setAllCaps(false); row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL); row.setText(item.getName() + "\n" + item.getUploaderName()); row.setTextColor(Color.WHITE); row.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff202024));
        row.setOnClickListener(v -> play(item)); results.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }

    private void play(StreamInfoItem item) {
        showStatus("Préparation de « " + item.getName() + " »…");
        worker.execute(() -> {
            try {
                StreamInfo info = StreamInfo.getInfo(item.getUrl());
                List<AudioStream> streams = info.getAudioStreams();
                if (streams == null || streams.isEmpty()) throw new IllegalStateException("Aucun flux audio disponible pour ce contenu.");
                AudioStream audio = streams.get(0);
                for (AudioStream candidate : streams) if (candidate.getAverageBitrate() > audio.getAverageBitrate()) audio = candidate;
                String streamUrl = audio.getContent();
                runOnUiThread(() -> {
                    if (controller == null) { showStatus("Le lecteur démarre encore. Réessaie dans quelques secondes."); return; }
                    controller.setMediaItem(new MediaItem.Builder().setUri(streamUrl).setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(item.getName()).setArtist(item.getUploaderName()).build()).build());
                    controller.prepare(); controller.play(); showStatus("Lecture en cours : " + item.getName());
                });
            } catch (Exception e) { runOnUiThread(() -> showStatus("Lecture impossible : " + safeMessage(e))); }
        });
    }

    private String safeMessage(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
    private void showStatus(String text) { if (status != null) status.setText(text); }
    @Override protected void onDestroy() {
        if (controllerFuture != null) MediaController.releaseFuture(controllerFuture);
        worker.shutdownNow(); super.onDestroy();
    }
}
