package fr.unsonmis.newpipe;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.localization.Localization;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@SpringBootApplication
public class NewPipeApplication {
    public static void main(String[] args) {
        NewPipe.init(new JdkDownloader());
        NewPipe.setupLocalization(Localization.DEFAULT);
        SpringApplication.run(NewPipeApplication.class, args);
    }

    @Bean
    org.springframework.web.servlet.config.annotation.WebMvcConfigurer corsConfigurer() {
        String allowed = System.getenv().getOrDefault("UNSONMIS_ORIGIN", "https://lpcdjn-hub.github.io");
        return new org.springframework.web.servlet.config.annotation.WebMvcConfigurer() {
            @Override
            public void addCorsMappings(org.springframework.web.servlet.config.annotation.CorsRegistry registry) {
                registry.addMapping("/api/newpipe/**").allowedOrigins(allowed)
                    .allowedMethods("GET", "OPTIONS").allowedHeaders("Content-Type").maxAge(3600);
            }
        };
    }

    static final class JdkDownloader extends Downloader {
        private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(12))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

        @Override
        public Response execute(Request request) throws java.io.IOException {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(request.url()))
                    .timeout(Duration.ofSeconds(18));
                request.headers().forEach((key, values) -> values.forEach(value -> builder.header(key, value)));
                if ("POST".equalsIgnoreCase(request.httpMethod())) {
                    builder.POST(HttpRequest.BodyPublishers.ofByteArray(
                        request.dataToSend() == null ? new byte[0] : request.dataToSend()));
                } else if ("HEAD".equalsIgnoreCase(request.httpMethod())) {
                    builder.method("HEAD", HttpRequest.BodyPublishers.noBody());
                } else {
                    builder.GET();
                }
                HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                Map<String, List<String>> headers = response.headers().map();
                return new Response(response.statusCode(), "", headers, response.body(),
                    response.uri().toString());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException("Extractor request interrupted", e);
            } catch (IllegalArgumentException e) {
                throw new java.io.IOException("Invalid upstream URL", e);
            }
        }
    }
}