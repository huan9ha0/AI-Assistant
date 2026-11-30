package com.inventory.ai.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;

/**
 * 知识检索专用 Elasticsearch 客户端。
 *
 * <p>用于 BM25 关键词检索，与 Spring AI 的 ElasticsearchVectorStore 共用同一个
 * 知识索引（inventory-knowledge），字段约定为 id、content、metadata 与 embedding。</p>
 */
@Configuration
public class KnowledgeElasticsearchConfig {

    /**
     * 创建带认证的 Elasticsearch 客户端。
     */
    @Bean(destroyMethod = "close")
    public ElasticsearchClient knowledgeElasticsearchClient(
            @Value("${spring.elasticsearch.uris:http://localhost:9200}") String uris,
            @Value("${spring.elasticsearch.username:}") String username,
            @Value("${spring.elasticsearch.password:}") String password,
            @Value("${availability.elasticsearch.connect-timeout:3s}") Duration connectTimeout,
            @Value("${availability.elasticsearch.socket-timeout:10s}") Duration socketTimeout,
            @Value("${availability.elasticsearch.connection-request-timeout:1s}") Duration connectionRequestTimeout) {
        HttpHost[] hosts = Arrays.stream(uris.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(URI::create)
                .map(uri -> new HttpHost(uri.getHost(), uri.getPort(), uri.getScheme()))
                .toArray(HttpHost[]::new);
        RestClientBuilder builder = RestClient.builder(hosts);
        if (username != null && !username.isBlank()) {
            BasicCredentialsProvider credentials = new BasicCredentialsProvider();
            credentials.setCredentials(AuthScope.ANY,
                    new UsernamePasswordCredentials(username, password == null ? "" : password));
            builder.setHttpClientConfigCallback(callback -> callback.setDefaultCredentialsProvider(credentials));
        }
        builder.setRequestConfigCallback(callback -> callback
                .setConnectTimeout(timeoutMillis(connectTimeout))
                .setSocketTimeout(timeoutMillis(socketTimeout))
                .setConnectionRequestTimeout(timeoutMillis(connectionRequestTimeout)));
        RestClient restClient = builder.build();
        return new ElasticsearchClient(new RestClientTransport(restClient, new JacksonJsonpMapper()));
    }

    /** 转换 RestClient 所需的毫秒超时值。 */
    private int timeoutMillis(Duration timeout) {
        return Math.toIntExact(timeout.toMillis());
    }
}
