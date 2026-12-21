package com.itxia.kb;

import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

@Component
@Profile("vector")
class QdrantWikiIndex {
    private final RestClient rest;
    private final String collection;
    private final int dimensions;
    private final double minScore;

    QdrantWikiIndex(@Value("${itxia.wiki-vector.url}") URI url,
                    @Value("${itxia.wiki-vector.api-key}") String apiKey,
                    @Value("${itxia.wiki-vector.collection}") String collection,
                    @Value("${itxia.wiki-vector.dimensions}") int dimensions,
                    @Value("${itxia.wiki-vector.min-score}") double minScore) {
        if (!collection.matches("[A-Za-z0-9_-]+") || dimensions < 1
                || !Double.isFinite(minScore) || minScore < -1 || minScore > 1) {
            throw new IllegalArgumentException("请检查 Wiki 向量集合名称、维度与相似度阈值");
        }
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(3));
        var builder = RestClient.builder().baseUrl(url.toString()).requestFactory(factory);
        if (!apiKey.isBlank()) {
            builder.defaultHeader("api-key", apiKey);
        }
        this.rest = builder.build();
        this.collection = collection;
        this.dimensions = dimensions;
        this.minScore = minScore;
    }

    void ensureCollection() {
        try {
            validateCollection(collectionInfo());
        } catch (HttpClientErrorException.NotFound missing) {
            try {
                rest.put().uri("/collections/{collection}", collection).contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("vectors", Map.of("size", dimensions, "distance", "Cosine")))
                        .retrieve().toBodilessEntity();
            } catch (HttpClientErrorException.Conflict alreadyCreated) {
                // Another application instance created the collection concurrently.
            }
            validateCollection(collectionInfo());
        }
    }

    private JsonNode collectionInfo() {
        return rest.get().uri("/collections/{collection}", collection).retrieve().body(JsonNode.class);
    }

    private void validateCollection(JsonNode info) {
        JsonNode vectors = info.path("result").path("config").path("params").path("vectors");
        if (vectors.path("size").asInt() != dimensions || !"Cosine".equals(vectors.path("distance").asString(""))) {
            throw new IllegalStateException("Qdrant 集合 " + collection + " 需要 " + dimensions + " 维 Cosine 向量");
        }
    }

    Map<Long, IndexedVersion> versions(List<Long> ids) {
        JsonNode result = rest.post().uri("/collections/{collection}/points", collection)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("ids", ids, "with_payload", true, "with_vector", false))
                .retrieve().body(JsonNode.class).path("result");
        Map<Long, IndexedVersion> versions = new HashMap<>();
        for (JsonNode point : result) {
            JsonNode payload = point.path("payload");
            versions.put(point.path("id").asLong(), new IndexedVersion(payload.path("code").asString(""),
                    payload.path("version").asInt()));
        }
        return versions;
    }

    void upsert(WikiSearch.IndexableArticle article, float[] vector) {
        checkVector(vector);
        var point = Map.of("id", article.id(), "vector", vector,
                "payload", Map.of("code", article.articleCode(), "version", article.currentVersion()));
        rest.put().uri("/collections/{collection}/points?wait=true&ordering=strong", collection)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("points", List.of(point)))
                .retrieve().toBodilessEntity();
    }

    List<IndexedVersion> search(float[] vector, int limit) {
        checkVector(vector);
        JsonNode result = rest.post().uri("/collections/{collection}/points/query", collection)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("query", vector, "limit", limit, "with_payload", true, "score_threshold", minScore))
                .retrieve().body(JsonNode.class).path("result").path("points");
        return result.valueStream().map(point -> new IndexedVersion(
                point.path("payload").path("code").asString(""), point.path("payload").path("version").asInt())).toList();
    }

    private void checkVector(float[] vector) {
        if (vector.length != dimensions) {
            throw new IllegalStateException("Embedding 返回 " + vector.length + " 维，配置要求 " + dimensions + " 维");
        }
    }

    record IndexedVersion(String code, int version) {}
}
