package fr.unsonmis.newpipe;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/newpipe")
public class NewPipeController {
    private static final int MAX_RESULTS = 8;
    private static final Map<String, Long> RATE = new ConcurrentHashMap<>();

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("ok", true, "service", "UNSONMIS NewPipe", "extractor", "0.27.1");
    }

    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam String q, HttpServletRequest request) {
        rateLimit(request);
        String query = q == null ? "" : q.trim();
        if (query.length() < 2 || query.length() > 120) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La recherche doit contenir 2 à 120 caractères.");
        }

        List<Map<String, Object>> results = new ArrayList<>();
        for (StreamingService service : NewPipe.getServices()) {
            if (results.size() >= MAX_RESULTS) break;
            try {
                SearchInfo info = SearchInfo.getInfo(service, service.getSearchQHFactory().fromQuery(query));
                for (InfoItem item : info.getRelatedItems()) {
                    if (results.size() >= MAX_RESULTS) break;
                    String url = stringValue(item, "getUrl");
                    if (!isHttpUrl(url)) continue;
                    String title = stringValue(item, "getName");
                    String artist = stringValue(item, "getUploaderName");
                    if (artist.isBlank()) artist = stringValue(item, "getUploaderName");
                    String thumbnail = firstImage(item);
                    long seconds = numberValue(item, "getDuration");
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("title", title.isBlank() ? "Titre inconnu" : title);
                    row.put("artist", artist.isBlank() ? service.getServiceInfo().getName() : artist);
                    row.put("service", service.getServiceInfo().getName());
                    row.put("duration", seconds > 0 ? formatDuration(seconds) : "");
                    row.put("thumbnail", thumbnail);
                    row.put("url", url);
                    row.put("webUrl", url);
                    results.add(row);
                }
            } catch (Exception ignored) {
                // A failed source must not prevent results from other supported sources.
            }
        }
        return Map.of("items", results);
    }

    @GetMapping("/stream")
    public Map<String, Object> stream(@RequestParam String url, HttpServletRequest request) {
        rateLimit(request);
        if (url == null || url.length() > 2048 || !isHttpUrl(url)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Adresse de média invalide.");
        }
        try {
            // NewPipe only resolves URLs belonging to one of its registered services.
            StreamingService service = NewPipe.getServiceByUrl(url);
            StreamInfo info = StreamInfo.getInfo(service, url);
            for (AudioStream audio : info.getAudioStreams()) {
                String streamUrl = audio.getUrl();
                if (isHttpUrl(streamUrl)) return Map.of("streamUrl", streamUrl);
            }
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucun flux audio direct disponible.");
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "La source ne fournit pas de flux audio pour le moment.");
        }
    }

    private static void rateLimit(HttpServletRequest request) {
        String key = Optional.ofNullable(request.getRemoteAddr()).orElse("unknown");
        long now = Instant.now().getEpochSecond();
        RATE.entrySet().removeIf(entry -> now - entry.getValue() > 120);
        long previous = RATE.getOrDefault(key, 0L);
        if (now - previous < 2) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Patiente quelques secondes.");
        RATE.put(key, now);
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                && uri.getHost() != null && !uri.getHost().isBlank() && uri.getUserInfo() == null;
        } catch (Exception e) { return false; }
    }

    private static String stringValue(Object target, String method) {
        Object value = invoke(target, method);
        return value == null ? "" : value.toString();
    }

    private static long numberValue(Object target, String method) {
        Object value = invoke(target, method);
        return value instanceof Number n ? n.longValue() : -1;
    }

    private static Object invoke(Object target, String method) {
        try { Method m = target.getClass().getMethod(method); return m.invoke(target); }
        catch (Exception e) { return null; }
    }

    @SuppressWarnings("unchecked")
    private static String firstImage(Object item) {
        Object value = invoke(item, "getThumbnails");
        if (!(value instanceof List<?> images) || images.isEmpty()) return "";
        Object url = invoke(images.get(0), "getUrl");
        return url == null ? "" : url.toString();
    }

    private static String formatDuration(long seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}