package com.backscreen.wallpaper.lyricsapi;

import android.util.Log;
import com.hchen.superlyricapi.LyricListener;
import com.hchen.superlyricapi.LyricView;
import com.hchen.superlyricapi.Receiver;
import com.hchen.superlyricapi.SuperLyric;
import com.hchen.superlyricapi.model.Line;
import com.hchen.superlyricapi.model.Lyric;
import com.hchen.superlyricapi.model.Stop;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Adapts the published SuperLyric API to the app's timed text model. */
public final class LyricConnection implements AutoCloseable {
    public record Cue(String text, long start, long end) {}
    public record Track(String id, String title, String publisher, long duration, List<Cue> cues) {}

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final Consumer<Track> onChanged;
    private volatile boolean closed;
    private Lyric lastDocument;
    private String lastPublisher;

    private final LyricListener listener = new LyricListener() {
        @Override public synchronized void onLyric(LyricView view) {
            if (closed) return;
            Lyric doc = view.getLyric();
            String publisher = view.getPublisher();
            if (doc == lastDocument && java.util.Objects.equals(lastPublisher, publisher)) return;
            lastDocument = doc;
            lastPublisher = publisher;
            List<Cue> cues = new ArrayList<>(doc.getLineCount());
            for (Line line : doc.getLines()) cues.add(new Cue(line.getText(), line.getStart(), line.getEnd()));
            onChanged.accept(new Track(doc.getId(), doc.getTitle(), publisher, doc.getDuration(), List.copyOf(cues)));
        }

        @Override public synchronized void onStop(Stop stop) {
            if (closed || lastDocument == null || !lastDocument.getId().equals(stop.getId())) return;
            lastDocument = null;
            lastPublisher = null;
            onChanged.accept(null);
        }
    };

    public LyricConnection(Consumer<Track> onChanged) {
        this.onChanged = onChanged;
        worker.scheduleWithFixedDelay(this::connect, 0, 5, TimeUnit.SECONDS);
    }

    private void connect() {
        if (closed) return;
        try {
            if (!SuperLyric.isAvailable()) return;
            Receiver receiver = SuperLyric.receiver();
            if (!receiver.isRegistered(listener)) receiver.register(listener);
        } catch (RuntimeException | LinkageError error) {
            Log.w("BackScreen", "SuperLyric subscription unavailable", error);
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        worker.execute(() -> {
            try {
                SuperLyric.receiver().unregister(listener);
            } catch (RuntimeException | LinkageError error) {
                Log.w("BackScreen", "SuperLyric unsubscription unavailable", error);
            }
        });
        worker.shutdown();
    }
}
