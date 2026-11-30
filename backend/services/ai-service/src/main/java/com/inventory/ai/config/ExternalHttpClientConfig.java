package com.inventory.ai.config;

import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.boot.web.reactive.function.client.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import reactor.netty.http.client.HttpClient;

import java.net.http.HttpClient.Builder;
import java.time.Duration;

/**
 * 外部 HTTP 客户端超时配置。
 *
 * <p>Spring AI 1.1.8 的 DeepSeek 与 OpenAI 自动配置从容器获取
 * RestClient/WebClient Builder，本配置统一限制连接和响应等待时间。</p>
 */
@Configuration
public class ExternalHttpClientConfig {

    /** 为同步 DeepSeek、DashScope Embedding 与 qwen3-rerank 调用设置连接、读取超时。 */
    @Bean
    public RestClientCustomizer aiRestClientTimeoutCustomizer(
            @Value("${availability.ai.connect-timeout:3s}") Duration connectTimeout,
            @Value("${availability.ai.read-timeout:10s}") Duration readTimeout) {
        return restClientBuilder -> {
            Builder httpClientBuilder = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(connectTimeout);
            JdkClientHttpRequestFactory requestFactory =
                    new JdkClientHttpRequestFactory(httpClientBuilder.build());
            // 0 表示无限读取超时，保留连接超时避免连接阶段无限阻塞。
            requestFactory.setReadTimeout(Math.toIntExact(readTimeout.toMillis()));
            restClientBuilder.requestFactory(requestFactory);
        };
    }

    /** 为流式 DeepSeek 调用设置连接、响应超时。 */
    @Bean
    public WebClientCustomizer aiWebClientTimeoutCustomizer(
            @Value("${availability.ai.connect-timeout:3s}") Duration connectTimeout,
            @Value("${availability.ai.read-timeout:10s}") Duration readTimeout) {
        return webClientBuilder -> {
            HttpClient httpClient = HttpClient.create()
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS,
                            Math.toIntExact(connectTimeout.toMillis()));
            // Reactor Netty 不设置 responseTimeout 即无限等待响应。
            if (!readTimeout.isZero()) {
                httpClient = httpClient.responseTimeout(readTimeout);
            }
            webClientBuilder.clientConnector(new ReactorClientHttpConnector(httpClient));
        };
    }
}
