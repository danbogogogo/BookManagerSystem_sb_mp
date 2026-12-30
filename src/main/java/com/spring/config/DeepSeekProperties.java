package com.spring.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * DeepSeek API 配置绑定（对应 application.yml 中的 deepseek.*）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "deepseek")
public class DeepSeekProperties {

    /** DeepSeek API Key，从环境变量 DEEPSEEK_API_KEY 读取 */
    private String apiKey;

    /** 接口基地址，默认 https://api.deepseek.com */
    private String baseUrl = "https://api.deepseek.com";

    /** 模型名称，默认 deepseek-chat */
    private String model = "deepseek-chat";

    /** 阶段 1（工具调用 + JSON 选书）单次 HTTP 超时时间（秒） */
    private int stage1TimeoutSeconds = 30;

    /** 阶段 2（SSE 流式生成复习建议）HTTP 超时时间（秒） */
    private int stage2TimeoutSeconds = 60;
}
