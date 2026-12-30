package com.spring.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 学习规划 Agent 对话请求体。
 */
@Data
@Schema(description = "学习规划 Agent 对话请求")
public class AgentStudyRequest {

    @Schema(description = "用户本轮输入", example = "我要复习高数，基础一般想过线")
    @NotBlank(message = "请输入你想学习或复习的内容")
    @Size(max = 500, message = "单次输入不能超过500字")
    private String message;

    @Schema(description = "前端内存保存的最近对话历史（只认 user/assistant）")
    @Valid
    private List<ChatHistoryItem> history;

    @Data
    @Schema(description = "历史对话条目")
    public static class ChatHistoryItem {

        @Schema(description = "角色：仅支持 user 或 assistant", example = "user")
        private String role;

        @Schema(description = "消息正文")
        @Size(max = 1000, message = "单条历史消息过长")
        private String content;
    }
}
