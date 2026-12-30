package com.spring.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.spring.agent.StudyAgentService;
import com.spring.dto.AgentStudyRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 期末复习学习规划 Agent 接口。
 */
@Tag(name = "学习规划 Agent")
@RestController
@RequestMapping("/agent")
public class AgentController {

    @Autowired
    private StudyAgentService studyAgentService;

    /**
     * 两阶段 SSE 接口：
     * - 未登录或参数校验失败：由 Sa-Token / ExceptionAdvice 返回普通 JSON Result（401 / 400）
     * - 校验通过进入流：持续推送 status / books / delta / done / error（每条 data 均包装为 Result）
     */
    @Operation(summary = "期末复习推荐与规划（SSE 流式）")
    @PostMapping(value = "/study", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter study(@RequestBody @Valid AgentStudyRequest request) {
        // 必须在进入异步线程前从 Sa-Token 主线程上下文获取当前登录用户 ID
        String userId = StpUtil.getLoginIdAsString();
        return studyAgentService.startStudySession(userId, request);
    }
}
