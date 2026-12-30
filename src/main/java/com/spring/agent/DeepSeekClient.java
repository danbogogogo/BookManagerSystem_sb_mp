package com.spring.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.spring.config.DeepSeekProperties;
import com.spring.controller.BusinessException;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 原生 HTTP 封装的 DeepSeek 客户端（不依赖 Spring AI）。
 * 1. chatCompletion：阶段 1 同步调用（工具调用 + JSON 选书）。
 * 2. streamChatCompletion：阶段 2 流式读取上游 SSE，并提供可取消句柄防止断开后继续计费。
 */
@Component
public class DeepSeekClient {

    private final DeepSeekProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    /** 构造方法：注入配置和 JSON 解析器，并初始化一个带 10 秒连接超时的 HTTP 客户端 */
    public DeepSeekClient(DeepSeekProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /**
     * 阶段 1：发送非流式请求(一整段弄好才发出去)，返回完整 JSON 响应节点。
     */
    //相当于加了对于用户发送信息给智能客服的约束,以及llm返回信息的约束
    //非流式要确保信息准确无误用

    public JsonNode chatCompletion(ObjectNode requestBody) {
        ensureApiKeyPresent();
        try {
            String json = objectMapper.writeValueAsString(requestBody);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(buildEndpoint()))
                    .timeout(Duration.ofSeconds(properties.getStage1TimeoutSeconds()))
                    .header("Authorization", "Bearer " + properties.getApiKey().trim())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new BusinessException("大模型请求失败（HTTP " + response.statusCode() + "）：" + truncate(response.body(), 200));
            }
            return objectMapper.readTree(response.body());
        } catch (BusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("大模型请求被中断");
        } catch (Exception e) {
            throw new BusinessException("调用大模型异常：" + e.getMessage());
        }
    }

    /**
     * 阶段 2：发送流式请求，按行读取上游 SSE 并回调文本增量。
     * 返回 StreamHandle，供 SseEmitter 在超时或断开时立即取消上游请求。
     */
    //流式是避免用户等不及,快速输出让用户看结果
    //过程:前端法请求给后端,后端用httpclient发给llm,llm响应数据(通过httpclient )后端,后端spring在通过SseEmitter 给前端
    public StreamHandle streamChatCompletion(
            ObjectNode requestBody,
            Consumer<String> onDelta,
            Runnable onComplete,
            Consumer<Throwable> onError
    ) {
        ensureApiKeyPresent();
        StreamHandle handle = new StreamHandle();

        try {
            requestBody.put("stream", true);
            String json = objectMapper.writeValueAsString(requestBody);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(buildEndpoint()))
                    .timeout(Duration.ofSeconds(properties.getStage2TimeoutSeconds()))
                    .header("Authorization", "Bearer " + properties.getApiKey().trim())
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            CompletableFuture<HttpResponse<InputStream>> future =
                    httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
            handle.attachFuture(future);

            future.whenComplete((response, throwable) -> {
                if (handle.isCancelled()) {
                    closeQuietly(response == null ? null : response.body());
                    return;
                }
                if (throwable != null) {
                    onError.accept(throwable);
                    return;
                }
                try (InputStream body = response.body()) {
                    handle.attachStream(body);
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        String errBody = new String(body.readAllBytes(), StandardCharsets.UTF_8);
                        onError.accept(new BusinessException("大模型流式请求失败（HTTP " + response.statusCode() + "）：" + truncate(errBody, 200)));
                        return;
                    }
                    readSseLines(body, handle, onDelta);
                    if (!handle.isCancelled()) {
                        onComplete.run();
                    }
                } catch (Exception e) {
                    if (!handle.isCancelled()) {
                        onError.accept(e);
                    }
                }
            });
        } catch (Exception e) {
            onError.accept(e);
        }

        return handle;
    }

    /**
     * 拆字工：一行行读取 DeepSeek 流式吐回的 SSE 数据，剥掉 "data:" 外壳，
     * 跳过空行和心跳注释，遇到 [DONE] 停下，只把正文字抠出来回调给 onDelta。
     */
    private void readSseLines(InputStream body, StreamHandle handle, Consumer<String> onDelta) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while (!handle.isCancelled() && (line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith(":")) {
                    continue;
                }
                if (!line.startsWith("data:")) {
                    continue;
                }
                String payload = line.substring(5).trim();
                if ("[DONE]".equals(payload)) {
                    break;
                }
                JsonNode chunk = objectMapper.readTree(payload);
                JsonNode choices = chunk.path("choices");
                if (choices.isArray() && !choices.isEmpty()) {
                    JsonNode deltaNode = choices.get(0).path("delta").path("content");
                    if (deltaNode.isTextual()) {
                        String text = deltaNode.asText();
                        if (!text.isEmpty()) {
                            onDelta.accept(text);
                        }
                    }
                }
            }
        }
    }

    /** 杂活：把配置的基地址拼成完整的 /chat/completions 接口网址 */
    private String buildEndpoint() {
        String base = properties.getBaseUrl() == null ? "https://api.deepseek.com" : properties.getBaseUrl().trim();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/chat/completions";
    }

    /** 杂活：发请求前先检查有没有配好 API Key，没配直接报错提示 */
    private void ensureApiKeyPresent() {
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new BusinessException("未配置 DEEPSEEK_API_KEY 环境变量，请先设置后再调用 Agent");
        }
    }

    /** 杂活：安静关掉网络输入流，避免连接一直占着资源不放 */
    private static void closeQuietly(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** 杂活：报错内容太长时截短一截，避免提示信息刷屏 */
    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text == null ? "" : text;
        }
        return text.substring(0, maxLen) + "...";
    }

    /**
     * 上游流式请求取消句柄：前端断开或 SSE 超时时调用 cancel() 立即中断连接。
     */
    public static class StreamHandle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicReference<CompletableFuture<?>> futureRef = new AtomicReference<>();
        private final AtomicReference<InputStream> streamRef = new AtomicReference<>();

        /** 绑定正在发送的异步请求句柄；如果外面已经点取消，立刻掐断它 */
        void attachFuture(CompletableFuture<?> future) {
            futureRef.set(future);
            if (cancelled.get()) {
                future.cancel(true);
            }
        }

        /** 绑定已经打开的响应水流；如果外面已经点取消，立刻关流 */
        void attachStream(InputStream stream) {
            streamRef.set(stream);
            if (cancelled.get()) {
                closeQuietly(stream);
            }
        }

        /** 查询当前请求是否已经被取消 */
        public boolean isCancelled() {
            return cancelled.get();
        }

        /** 挂断电话：标记取消状态、中断异步请求并关掉流，防止断开后继续计费 */
        public void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                CompletableFuture<?> future = futureRef.get();
                if (future != null) {
                    future.cancel(true);
                }
                closeQuietly(streamRef.get());
            }
        }
    }
}
