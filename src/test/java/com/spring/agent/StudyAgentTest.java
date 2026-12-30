package com.spring.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.spring.Service.AgentToolService;
import com.spring.bookmanagersystem_sb_mp.BookManagerSystemSbMpApplication;
import com.spring.dto.BookCandidateDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Agent 全链路自动化测试（只 Mock DeepSeekClient，不花 API 费用，走真实 MySQL 与 Sa-Token）。
 */
@SpringBootTest(classes = BookManagerSystemSbMpApplication.class)
@AutoConfigureMockMvc
class StudyAgentTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AgentToolService agentToolService;

    @MockitoBean
    private DeepSeekClient deepSeekClient;

    private String userToken;

    @BeforeEach
    void setUp() throws Exception {
        Mockito.reset(deepSeekClient);
        // 用真实库里的普通用户 seed-user-001 登录拿到 satoken
        String loginResp = mockMvc.perform(post("/doLogin")
                        .param("userId", "seed-user-001")
                        .param("password", "123456"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        JsonNode root = objectMapper.readTree(loginResp);
        assertEquals(200, root.path("code").asInt(), "测试账号 seed-user-001 登录失败：" + loginResp);
        userToken = root.path("data").asText();
        assertFalse(userToken.isBlank());
    }

    @Test
    void testToolServiceRules() {
        assertTrue(agentToolService.searchBooks("").isEmpty(), "空关键词必须返回空列表");
        assertTrue(agentToolService.searchBooks("   ").isEmpty(), "空白关键词必须返回空列表");

        List<BookCandidateDTO> mathBooks = agentToolService.searchBooks("高数");
        assertFalse(mathBooks.isEmpty(), "高数应能从真实库召回候选书");
        assertTrue(mathBooks.size() <= 20, "粗召回最多 20 本");

        // 超长关键词不崩溃
        List<BookCandidateDTO> longResult = agentToolService.searchBooks("高数".repeat(40));
        assertNotNull(longResult);
    }

    @Test
    void testPreCheckFailuresReturnNormalJson() throws Exception {
        // 1. 未登录返回普通 JSON 401
        String unauthBody = mockMvc.perform(post("/agent/study")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"我要复习高数\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertEquals(401, objectMapper.readTree(unauthBody).path("code").asInt());

        // 2. 空 message 参数预检返回普通 JSON 400
        String badParamBody = mockMvc.perform(post("/agent/study")
                        .header("satoken", userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertEquals(400, objectMapper.readTree(badParamBody).path("code").asInt());
    }

    @Test
    void testRecommendFlowWithParallelToolsAndSseStream() throws Exception {
        // 第 1 次调阶段 1：返回并行两个 tool_calls（search_books + list_my_borrowings）
        ObjectNode toolRoundResp = buildToolCallResponse(
                toolCall("call_1", "search_books", "{\"keyword\":\"高数\"}"),
                toolCall("call_2", "list_my_borrowings", "{}")
        );
        // 第 2 次调阶段 1（带工具结果）：不再调工具
        ObjectNode stopToolResp = buildTextResponse("准备进入汇总");
        // 第 3 次（独立无 tools JSON 汇总）：选出真实存在的 b007 和 b009
        ObjectNode jsonSummaryResp = buildTextResponse(
                "{\"type\":\"recommend\",\"text\":\"\",\"books\":["
                        + "{\"bookId\":\"b007\",\"reason\":\"打牢高数微积分核心概念\"},"
                        + "{\"bookId\":\"b009\",\"reason\":\"考前刷题梳理高频考点\"}"
                        + "]}"
        );

        when(deepSeekClient.chatCompletion(any()))
                .thenReturn(toolRoundResp, stopToolResp, jsonSummaryResp);

        // 阶段 2 流式输出
        doAnswer(inv -> {
            Consumer<String> onDelta = inv.getArgument(1);
            Runnable onComplete = inv.getArgument(2);
            onDelta.accept("第一周先过");
            onDelta.accept("同济高数上册例题。");
            onComplete.run();
            return new DeepSeekClient.StreamHandle();
        }).when(deepSeekClient).streamChatCompletion(any(), any(), any(), any());

        String sseText = performSse("{\"message\":\"我要复习高数，基础一般想过线\"}");

        assertTrue(sseText.contains("event:status"), "应推送 status 事件：" + sseText);
        assertTrue(sseText.contains("event:books"), "应推送 books 事件：" + sseText);
        assertTrue(sseText.contains("高等数学（上册）同济版"), "书名应来自真实数据库：" + sseText);
        assertTrue(sseText.contains("event:delta"), "应推送 delta 事件：" + sseText);
        assertTrue(sseText.contains("第一周先过"), sseText);
        assertTrue(sseText.contains("event:done"), "应推送 done 事件：" + sseText);
        assertTrue(sseText.contains("\"type\":\"recommend\""), sseText);
        assertTrue(sseText.contains("\"text\":\"\""), "recommend 时 done.text 应为空：" + sseText);

        // 第 3 次汇总请求不得携带 tools，且必须开启 response_format=json_object
        var captor = org.mockito.ArgumentCaptor.forClass(ObjectNode.class);
        verify(deepSeekClient, times(3)).chatCompletion(captor.capture());
        ObjectNode summaryReq = captor.getAllValues().get(2);
        assertFalse(summaryReq.has("tools"), "独立 JSON 汇总请求不得携带 tools");
        assertEquals("json_object", summaryReq.path("response_format").path("type").asText());
    }

    @Test
    void testClarifyFlowSkipsBooksAndDelta() throws Exception {
        ObjectNode noToolResp = buildTextResponse("需要追问");
        ObjectNode clarifyJson = buildTextResponse(
                "{\"type\":\"clarify\",\"text\":\"请问你学心理学是为了兴趣入门，还是为了专业课考试备考？\",\"books\":[]}"
        );
        when(deepSeekClient.chatCompletion(any())).thenReturn(noToolResp, clarifyJson);

        String sseText = performSse("{\"message\":\"我想学心理学\"}");

        assertFalse(sseText.contains("event:books"), "追问不应推送 books：" + sseText);
        assertFalse(sseText.contains("event:delta"), "追问不应推送 delta：" + sseText);
        assertTrue(sseText.contains("\"type\":\"clarify\""), sseText);
        verify(deepSeekClient, never()).streamChatCompletion(any(), any(), any(), any());
    }

    @Test
    void testRejectFakeBookIdAndRetry() throws Exception {
        ObjectNode toolRoundResp = buildToolCallResponse(
                toolCall("call_1", "search_books", "{\"keyword\":\"高数\"}")
        );
        ObjectNode stopToolResp = buildTextResponse("done");
        // 第 1 次汇总故意编造不存在的 bookId
        ObjectNode badJson = buildTextResponse(
                "{\"type\":\"recommend\",\"text\":\"\",\"books\":["
                        + "{\"bookId\":\"fake_999\",\"reason\":\"瞎编的书\"},"
                        + "{\"bookId\":\"b007\",\"reason\":\"真书\"}"
                        + "]}"
        );
        // 重试一次后仍编造假 ID -> 应触发 event:error
        ObjectNode stillBadJson = buildTextResponse(
                "{\"type\":\"recommend\",\"text\":\"\",\"books\":["
                        + "{\"bookId\":\"fake_888\",\"reason\":\"还是瞎编\"}"
                        + "]}"
        );

        when(deepSeekClient.chatCompletion(any()))
                .thenReturn(toolRoundResp, stopToolResp, badJson, stillBadJson);

        String sseText = performSse("{\"message\":\"我要复习高数\"}");

        assertFalse(sseText.contains("event:books"), "假 bookId 绝对不能发给前端：" + sseText);
        assertTrue(sseText.contains("event:error"), "重试仍失败应推送 error 事件：" + sseText);
        assertTrue(sseText.contains("推荐结果校验失败"), sseText);
    }

    private String performSse(String jsonBody) throws Exception {
        MvcResult mvcResult = mockMvc.perform(post("/agent/study")
                        .header("satoken", userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonBody))
                .andExpect(request().asyncStarted())
                .andReturn();
        mvcResult.getAsyncResult(10_000);

        return mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private ObjectNode buildToolCallResponse(ObjectNode... calls) {
        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode choices = objectMapper.createArrayNode();
        ObjectNode choice = objectMapper.createObjectNode();
        ObjectNode msg = objectMapper.createObjectNode();
        msg.put("role", "assistant");
        ArrayNode toolCalls = objectMapper.createArrayNode();
        for (ObjectNode c : calls) {
            toolCalls.add(c);
        }
        msg.set("tool_calls", toolCalls);
        choice.set("message", msg);
        choice.put("finish_reason", "tool_calls");
        choices.add(choice);
        root.set("choices", choices);
        return root;
    }

    private ObjectNode toolCall(String id, String name, String argsJson) {
        ObjectNode call = objectMapper.createObjectNode();
        call.put("id", id);
        call.put("type", "function");
        ObjectNode fn = objectMapper.createObjectNode();
        fn.put("name", name);
        fn.put("arguments", argsJson);
        call.set("function", fn);
        return call;
    }

    private ObjectNode buildTextResponse(String content) {
        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode choices = objectMapper.createArrayNode();
        ObjectNode choice = objectMapper.createObjectNode();
        ObjectNode msg = objectMapper.createObjectNode();
        msg.put("role", "assistant");
        msg.put("content", content);
        choice.set("message", msg);
        choice.put("finish_reason", "stop");
        choices.add(choice);
        root.set("choices", choices);
        return root;
    }
}
