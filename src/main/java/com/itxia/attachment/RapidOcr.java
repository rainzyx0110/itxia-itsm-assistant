package com.itxia.attachment;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
@Profile("ocr")
class RapidOcr implements ImageUnderstandingService {
    private final RestClient client;

    RapidOcr(@Value("${itxia.ocr.url}") URI uri) {
        if (!"http".equals(uri.getScheme()) || !("127.0.0.1".equals(uri.getHost()) || "[::1]".equals(uri.getHost()))) {
            throw new IllegalArgumentException("RapidOCR 端点必须使用环回地址");
        }
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(1));
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.client = RestClient.builder().baseUrl(uri.toString()).requestFactory(requestFactory).build();
    }

    @Override
    public String recognize(Path image) {
        Recognition result = client.post().uri("/recognize").contentType(MediaType.IMAGE_PNG)
                .body(new FileSystemResource(image)).retrieve().body(Recognition.class);
        if (result == null || result.text() == null) {
            throw new IllegalStateException("RapidOCR 返回格式无效");
        }
        return result.text();
    }

    record Recognition(String text) {}
}
