package fr.unsonmis.app;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** HTTP transport for NewPipe Extractor with gzip decoding. */
public final class ExtractorDownloader extends Downloader {
    @Override public Response execute(final Request request) throws IOException, ReCaptchaException {
        final HttpURLConnection connection = (HttpURLConnection) new URL(request.url()).openConnection();
        connection.setRequestMethod(request.httpMethod());
        connection.setConnectTimeout(25000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");
        connection.setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7");
        connection.setRequestProperty("Referer", "https://www.youtube.com/");
        connection.setRequestProperty("Origin", "https://www.youtube.com");
        connection.setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.8");
        connection.setRequestProperty("Accept-Encoding", "gzip");
        for (Map.Entry<String, List<String>> header : request.headers().entrySet()) {
            if (header.getKey() == null) continue;
            for (String value : header.getValue()) {
                if (!"accept-encoding".equalsIgnoreCase(header.getKey())) {
                    connection.addRequestProperty(header.getKey(), value);
                }
            }
        }

        byte[] body = request.dataToSend();
        if (body != null && body.length > 0) {
            connection.setDoOutput(true);
            connection.getOutputStream().write(body);
            connection.getOutputStream().close();
        }

        int code = connection.getResponseCode();
        InputStream input = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
        String encoding = connection.getHeaderField("Content-Encoding");
        if (input != null && encoding != null && encoding.toLowerCase().contains("gzip")) {
            input = new GZIPInputStream(input);
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (input != null) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            input.close();
        }

        Response response = new Response(code, connection.getResponseMessage(),
                connection.getHeaderFields(), output.toString("UTF-8"),
                connection.getURL().toString());
        connection.disconnect();
        return response;
    }
}
