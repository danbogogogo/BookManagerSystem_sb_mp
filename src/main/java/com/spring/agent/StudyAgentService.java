package com.spring.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.spring.Service.AgentToolService;
import com.spring.config.DeepSeekProperties;
import com.spring.controller.BusinessException;
import com.spring.controller.Result;
import com.spring.controller.ResultCode;
import com.spring.dto.AgentBookVO;
import com.spring.dto.AgentStudyRequest;
import com.spring.dto.BookCandidateDTO;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 期末复习图书推荐与学习规划 Agent 核心服务（两阶段 SSE）：
 * - 阶段 1（非流式，temperature=0.2）：执行只读工具循环 + 独立无 tools 的 JSON 汇总 + bookId 白名单校验
 * - 阶段 2（流式 SSE，temperature=0.4）：基于已校验的真实书单逐段生成复习建议
 */
@Service
public class StudyAgentService {

    private static final Logger log = LoggerFactory.getLogger(StudyAgentService.class);

    private static final int MAX_HISTORY_ITEMS = 8;
    private static final int MAX_TOOL_ROUNDS = 3;
    private static final long SSE_TIMEOUT_MS = 95_000L;

    /** Prompt V1：阶段 1 工具调用阶段系统提示词 */
    private static final String STAGE1_TOOL_SYSTEM_PROMPT = """
            你是高校图书馆的「期末复习图书推荐与学习规划助手」。
            你的职责：根据学生的学习/复习需求，先调用馆藏工具查询真实图书，再从查到的真实图书中做筛选。

            规则：
            1. 如果用户需求明显跑题（如查天气、写代码、闲聊无关话题），不要调用工具，直接准备拒答。
            2. 如果用户的需求过于宽泛、缺少关键信息（例如只说“我想学心理学”但没说入门兴趣还是考试备考），不要盲目查库推荐，准备简短追问。
            3. 需求明确时，必须调用 search_books(keyword) 查询馆藏（keyword 须具体、非空、不超过50字，可按核心学科词搜索）；需要了解用户已借书目避免重复推荐时，可同时调用 list_my_borrowings()。
            4. 严禁编造数据库中不存在的书名或 bookId。
            """;

    /** Prompt V1：阶段 1 独立 JSON 汇总指令（必须包含 json 字样与结构示例） */
    private static final String STAGE1_JSON_SUMMARY_PROMPT = """
            现在工具查询已完成。请综合前面的对话和工具返回结果，严格输出一个合法的 json 对象（不要输出 markdown 代码块，不要附加解释）。

            json 字段说明：
            - type：必须是 "recommend"、"clarify"、"empty"、"reject" 之一。
              - "recommend"：从 search_books 返回的真实图书中挑选 2 到 3 本最匹配的书（若候选只有 1 本则选 1 本）。
              - "clarify"：用户目标不明确，需要追问 1 个关键问题。
              - "empty"：馆藏中没有相关图书（search_books 返回为空或均不相关）。
              - "reject"：用户提问与学习/复习/选书无关。
            - text：当 type 为 clarify / empty / reject 时填写给用户的简短中文回复（不超过 300 字）；当 type 为 recommend 时留空字符串 ""。
            - books：仅当 type 为 recommend 时填写数组，每项包含：
              - bookId：必须原样抄自 search_books 返回结果中的 id 字段（禁止使用 list_my_borrowings 里的书充当搜索推荐，除非它也在 search_books 结果里）。
              - reason：基于该书的书名、分类、标签和简介写一段简短匹配理由（不超过 120 字，禁止编造未提供的信息）。

            合法 json 示例：
            {"type":"recommend","text":"","books":[{"bookId":"b007","reason":"经典微积分教材，适合打牢极限与导数基础"}]}
            """;

    /** Prompt V1：阶段 2 流式复习建议系统提示词 */
    private static final String STAGE2_SUGGESTION_PROMPT = """
            你是高校图书馆的「期末复习学习规划助手」。
            书单已经由系统从馆藏核验通过，你现在的任务是根据用户的学习目标和这几本已确认的图书，给出简短、可执行的分阶段复习建议（200～350字，分 2～3 点说明先看哪本、怎么配合练习）。
            严格禁止再推荐或提及书单以外的其他书名，直接输出正文即可，不要输出 JSON。
            """;

    private final DeepSeekClient deepSeekClient;
    private final DeepSeekProperties properties;
    private final AgentToolService agentToolService;
    private final ObjectMapper objectMapper;

    /** 有界线程池：隔离异步 SSE 任务，不直接 new Thread */
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            4,
            8,
            60L,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32),
            r -> {
                Thread t = new Thread(r, "study-agent-worker");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy()
    );

    public StudyAgentService(
            DeepSeekClient deepSeekClient,
            DeepSeekProperties properties,
            AgentToolService agentToolService,
            ObjectMapper objectMapper
    ) {
        this.deepSeekClient = deepSeekClient;
        this.properties = properties;
        this.agentToolService = agentToolService;
        this.objectMapper = objectMapper;
    }

    @PreDestroy
    public void shutdownExecutor() {
        executor.shutdownNow();
    }

    /**
     * 启动一次两阶段 SSE 推荐流程。
     * 注意：userId 必须在 Controller 主线程从 Sa-Token 获取后传入，不能在异步线程调用 StpUtil。
     */
    public SseEmitter startStudySession(String userId, AgentStudyRequest request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean finished = new AtomicBoolean(false);
        AtomicReference<DeepSeekClient.StreamHandle> streamHandleRef = new AtomicReference<>();

        emitter.onTimeout(() -> {
            cancelUpstream(streamHandleRef);
            sendErrorAndComplete(emitter, finished, ResultCode.ERROR.getCode(), "请求处理超时，请稍后重试");
        });
        emitter.onCompletion(() -> {
            finished.set(true);
            cancelUpstream(streamHandleRef);
        });
        emitter.onError(ex -> {
            finished.set(true);
            cancelUpstream(streamHandleRef);
        });

        try {
            executor.execute(() -> runSessionAsync(userId, request, emitter, finished, streamHandleRef));
        } catch (RejectedExecutionException e) {
            sendErrorAndComplete(emitter, finished, ResultCode.ERROR.getCode(), "当前咨询人数较多，请稍后再试");
        }
        return emitter;
    }

    private void runSessionAsync(
            String userId,
            AgentStudyRequest request,
            SseEmitter emitter,
            AtomicBoolean finished,
            AtomicReference<DeepSeekClient.StreamHandle> streamHandleRef
    ) {
        try {
            // ---------------- 阶段 1：工具调用 + 严格 JSON 决策 ----------------
            sendEvent(emitter, finished, streamHandleRef, "status",
                    Map.of("step", "thinking", "text", "正在分析你的学习需求..."));

            List<ObjectNode> messages = buildInitialMessages(request);
            // 本轮唯一推荐白名单：只记录 search_books 真实查到的书
            Map<String, BookCandidateDTO> searchWhitelist = new LinkedHashMap<>();

            runToolCallingRounds(userId, messages, searchWhitelist, emitter, finished, streamHandleRef);
            if (finished.get()) {
                return;
            }

            sendEvent(emitter, finished, streamHandleRef, "status",
                    Map.of("step", "ranking", "text", "正在结合馆藏筛选最匹配的书单..."));

            Stage1Decision decision = requestAndValidateDecision(messages, searchWhitelist);
            if (finished.get()) {
                return;
            }

            // 非推荐分支（追问 / 无馆藏 / 跑题拒答）：直接推送 done 结束
            if (!"recommend".equals(decision.type())) {
                sendEvent(emitter, finished, streamHandleRef, "done",
                        Map.of("type", decision.type(), "text", decision.text()));
                completeSafely(emitter, finished);
                return;
            }

            // 推荐分支：先推送已核验的真实图书卡片（books 事件）
            sendEvent(emitter, finished, streamHandleRef, "books", decision.books());

            // ---------------- 阶段 2：真流式生成复习建议 ----------------
            sendEvent(emitter, finished, streamHandleRef, "status",
                    Map.of("step", "generating", "text", "正在生成复习建议..."));

            ObjectNode stage2Body = buildStage2StreamBody(request, decision.books());
            CountDownLatch streamLatch = new CountDownLatch(1);

            DeepSeekClient.StreamHandle handle = deepSeekClient.streamChatCompletion(
                    stage2Body,
                    deltaText -> sendEvent(emitter, finished, streamHandleRef, "delta", Map.of("text", deltaText)),
                    () -> {
                        try {
                            // 契约规定：recommend 时正文只来自 delta，done.text 留空避免前端重复拼接
                            sendEvent(emitter, finished, streamHandleRef, "done",
                                    Map.of("type", "recommend", "text", ""));
                            completeSafely(emitter, finished);
                        } finally {
                            streamLatch.countDown();
                        }
                    },
                    err -> {
                        try {
                            log.warn("阶段 2 流式调用失败", err);
                            sendErrorAndComplete(emitter, finished, ResultCode.ERROR.getCode(),
                                    "生成复习建议时连接异常：" + safeMsg(err));
                        } finally {
                            streamLatch.countDown();
                        }
                    }
            );

            streamHandleRef.set(handle);
            if (finished.get()) {
                handle.cancel();
                return;
            }

            streamLatch.await(properties.getStage2TimeoutSeconds() + 5L, TimeUnit.SECONDS);
            if (!finished.get()) {
                handle.cancel();
                sendErrorAndComplete(emitter, finished, ResultCode.ERROR.getCode(), "生成复习建议超时，请稍后重试");
            }
        } catch (BusinessException e) {
            sendErrorAndComplete(emitter, finished, ResultCode.PARAM_ERROR.getCode(), e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cancelUpstream(streamHandleRef);
            sendErrorAndComplete(emitter, finished, ResultCode.ERROR.getCode(), "请求已中断");
        } catch (Exception e) {
            log.error("StudyAgent 执行异常", e);
            sendErrorAndComplete(emitter, finished, ResultCode.ERROR.getCode(), "服务繁忙，请稍后重试");
        }
    }

    /**
     * 阶段 1 前半段：最多执行 3 轮 Function Calling，支持同一轮返回多个并行 tool_calls。
     */
    private void runToolCallingRounds(
            String userId,
            List<ObjectNode> messages,
            Map<String, BookCandidateDTO> searchWhitelist,
            SseEmitter emitter,
            AtomicBoolean finished,
            AtomicReference<DeepSeekClient.StreamHandle> streamHandleRef
    ) {
        ArrayNode toolsDef = buildToolsDefinition();

        for (int round = 0; round < MAX_TOOL_ROUNDS && !finished.get(); round++) {
            ObjectNode reqBody = objectMapper.createObjectNode();
            reqBody.put("model", properties.getModel());
            reqBody.put("temperature", 0.2);
            reqBody.put("top_p", 0.9);
            reqBody.put("max_tokens", 1024);
            reqBody.set("tools", toolsDef);
            reqBody.set("messages", toArrayNode(messages));

            JsonNode resp = deepSeekClient.chatCompletion(reqBody);
            JsonNode messageNode = extractFirstMessage(resp);

            JsonNode toolCalls = messageNode.path("tool_calls");
            if (!toolCalls.isArray() || toolCalls.isEmpty()) {
                // 模型已经决定不再调工具（例如准备追问/拒答，或已准备好直接总结）
                break;
            }

            // 原样把 assistant(tool_calls) 追加进上下文
            if (messageNode.isObject()) {
                messages.add((ObjectNode) messageNode.deepCopy());
            }

            // 必须执行本轮返回的全部 tool_calls 并按各自 tool_call_id 回填
            for (JsonNode toolCall : toolCalls) {
                String callId = toolCall.path("id").asText();
                String funcName = toolCall.path("function").path("name").asText();
                String argsJson = toolCall.path("function").path("arguments").asText("{}");

                String toolResultJson = executeSingleTool(
                        userId, funcName, argsJson, searchWhitelist, emitter, finished, streamHandleRef);

                ObjectNode toolMsg = objectMapper.createObjectNode();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", callId);
                toolMsg.put("content", toolResultJson);
                messages.add(toolMsg);
            }
        }
    }

    private String executeSingleTool(
            String userId,
            String funcName,
            String argsJson,
            Map<String, BookCandidateDTO> searchWhitelist,
            SseEmitter emitter,
            AtomicBoolean finished,
            AtomicReference<DeepSeekClient.StreamHandle> streamHandleRef
    ) {
        try {
            if ("search_books".equals(funcName)) {
                JsonNode args = parseToolArgs(argsJson);
                String keyword = args == null ? "" : args.path("keyword").asText("").trim();
                if (keyword.isEmpty()) {
                    return objectMapper.writeValueAsString(Map.of("error", "keyword 不能为空，请提供具体学科或书名关键词"));
                }

                sendEvent(emitter, finished, streamHandleRef, "status",
                        Map.of("step", "search_books", "text", "正在查询馆藏「" + truncate(keyword, 20) + "」..."));

                List<BookCandidateDTO> found = agentToolService.searchBooks(keyword);
                for (BookCandidateDTO book : found) {
                    searchWhitelist.put(book.getId(), book);
                }

                sendEvent(emitter, finished, streamHandleRef, "status",
                        Map.of("step", "search_books_done", "text", "已从馆藏召回 " + found.size() + " 本候选图书"));

                return objectMapper.writeValueAsString(found);
            }

            if ("list_my_borrowings".equals(funcName)) {
                sendEvent(emitter, finished, streamHandleRef, "status",
                        Map.of("step", "list_my_borrowings", "text", "正在查看你当前的借阅记录..."));

                // 注意：借阅记录只作背景参考，不写入 searchWhitelist
                List<BookCandidateDTO> borrowings = agentToolService.listMyBorrowings(userId);
                return objectMapper.writeValueAsString(borrowings);
            }

            return objectMapper.writeValueAsString(Map.of("error", "未知工具：" + funcName));
        } catch (Exception e) {
            return "{\"error\":\"工具参数解析或执行失败，请检查参数\"}";
        }
    }

    /**
     * 阶段 1 后半段：单独发送不带 tools 的 JSON 汇总请求，校验格式与 bookId 白名单（失败重试 1 次）。
     */
    private Stage1Decision requestAndValidateDecision(
            List<ObjectNode> baseMessages,
            Map<String, BookCandidateDTO> searchWhitelist
    ) {
        List<ObjectNode> summaryMessages = new ArrayList<>(baseMessages);
        ObjectNode summaryHint = objectMapper.createObjectNode();
        summaryHint.put("role", "system");
        summaryHint.put("content", STAGE1_JSON_SUMMARY_PROMPT);
        summaryMessages.add(summaryHint);

        String lastFailureReason = "模型未返回有效内容";

        for (int attempt = 0; attempt < 2; attempt++) {
            ObjectNode reqBody = objectMapper.createObjectNode();
            reqBody.put("model", properties.getModel());
            reqBody.put("temperature", 0.2);
            reqBody.put("top_p", 0.9);
            reqBody.put("max_tokens", 800);
            ObjectNode respFormat = objectMapper.createObjectNode();
            respFormat.put("type", "json_object");
            reqBody.set("response_format", respFormat);
            reqBody.set("messages", toArrayNode(summaryMessages));

            JsonNode resp = deepSeekClient.chatCompletion(reqBody);
            JsonNode choice = resp.path("choices").isArray() && !resp.path("choices").isEmpty()
                    ? resp.path("choices").get(0)
                    : objectMapper.createObjectNode();
            String finishReason = choice.path("finish_reason").asText("");
            String content = choice.path("message").path("content").asText("").trim();

            if ("length".equals(finishReason) || content.isEmpty()) {
                lastFailureReason = "length".equals(finishReason) ? "输出被截断" : "模型返回内容为空";
                appendRetryFeedback(summaryMessages, content, lastFailureReason);
                continue;
            }

            try {
                return parseAndValidateDecision(content, searchWhitelist);
            } catch (IllegalArgumentException e) {
                lastFailureReason = e.getMessage();
                appendRetryFeedback(summaryMessages, content, lastFailureReason);
            }
        }

        throw new BusinessException("推荐结果校验失败（" + lastFailureReason + "），请换个问法再试");
    }

    private Stage1Decision parseAndValidateDecision(String jsonText, Map<String, BookCandidateDTO> searchWhitelist) {
        JsonNode root;
        try {
            root = objectMapper.readTree(jsonText);
        } catch (Exception e) {
            throw new IllegalArgumentException("输出不是合法 json");
        }
        if (!root.isObject()) {
            throw new IllegalArgumentException("json 根节点必须是对象");
        }

        String type = root.path("type").asText("").trim();
        if (!Set.of("recommend", "clarify", "empty", "reject").contains(type)) {
            throw new IllegalArgumentException("非法的 type：" + type);
        }

        if (!"recommend".equals(type)) {
            String text = root.path("text").asText("").trim();
            if (text.isEmpty()) {
                throw new IllegalArgumentException("非推荐分支必须提供回复 text");
            }
            return new Stage1Decision(type, truncate(text, 400), List.of());
        }

        // recommend 分支严格校验
        if (searchWhitelist.isEmpty()) {
            throw new IllegalArgumentException("尚未查询到任何馆藏图书，不能直接推荐");
        }
        JsonNode booksNode = root.path("books");
        if (!booksNode.isArray() || booksNode.isEmpty()) {
            throw new IllegalArgumentException("recommend 分支的 books 不能为空");
        }

        int minExpected = searchWhitelist.size() >= 2 ? 2 : 1;
        if (booksNode.size() < minExpected || booksNode.size() > 3) {
            throw new IllegalArgumentException("推荐数量需在 " + minExpected + "～3 本之间");
        }

        Set<String> seenIds = new HashSet<>();
        List<AgentBookVO> verifiedBooks = new ArrayList<>();
        for (JsonNode item : booksNode) {
            String bookId = item.path("bookId").asText("").trim();
            String reason = item.path("reason").asText("").trim();
            if (bookId.isEmpty() || !seenIds.add(bookId)) {
                throw new IllegalArgumentException("存在空或重复的 bookId");
            }
            BookCandidateDTO realBook = searchWhitelist.get(bookId);
            if (realBook == null) {
                throw new IllegalArgumentException("推荐了不在本轮搜索白名单中的 bookId：" + bookId);
            }
            if (reason.isEmpty()) {
                throw new IllegalArgumentException("每本推荐图书必须说明匹配理由");
            }
            verifiedBooks.add(AgentBookVO.from(realBook, truncate(reason, 150)));
        }

        return new Stage1Decision("recommend", "", verifiedBooks);
    }

    private void appendRetryFeedback(List<ObjectNode> summaryMessages, String badContent, String reason) {
        if (!badContent.isEmpty()) {
            ObjectNode assistantMsg = objectMapper.createObjectNode();
            assistantMsg.put("role", "assistant");
            assistantMsg.put("content", badContent);
            summaryMessages.add(assistantMsg);
        }
        ObjectNode fixHint = objectMapper.createObjectNode();
        fixHint.put("role", "user");
        fixHint.put("content", "你刚才的输出未通过校验（原因：" + reason + "）。请严格按前面的 json 格式重新输出一次合法 json，bookId 必须原样取自 search_books 返回的 id。");
        summaryMessages.add(fixHint);
    }

    private ObjectNode buildStage2StreamBody(AgentStudyRequest request, List<AgentBookVO> verifiedBooks) throws IOException {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", properties.getModel());
        body.put("temperature", 0.4);
        body.put("top_p", 0.9);
        body.put("max_tokens", 900);
        body.put("stream", true);

        ArrayNode msgs = objectMapper.createArrayNode();
        ObjectNode sys = objectMapper.createObjectNode();
        sys.put("role", "system");
        sys.put("content", STAGE2_SUGGESTION_PROMPT);
        msgs.add(sys);

        ObjectNode user = objectMapper.createObjectNode();
        user.put("role", "user");
        user.put("content", "学生需求：" + request.getMessage().trim()
                + "\n\n已核验的推荐馆藏书单（请只围绕这些书给复习建议）：\n"
                + objectMapper.writeValueAsString(verifiedBooks));
        msgs.add(user);

        body.set("messages", msgs);
        return body;
    }

    private List<ObjectNode> buildInitialMessages(AgentStudyRequest request) {
        List<ObjectNode> msgs = new ArrayList<>();
        ObjectNode sys = objectMapper.createObjectNode();
        sys.put("role", "system");
        sys.put("content", STAGE1_TOOL_SYSTEM_PROMPT);
        msgs.add(sys);

        // 仅保留最近 8 条，且只信任 user / assistant 角色
        List<AgentStudyRequest.ChatHistoryItem> history = request.getHistory();
        if (history != null && !history.isEmpty()) {
            List<AgentStudyRequest.ChatHistoryItem> validHistory = history.stream()
                    .filter(item -> item != null
                            && ("user".equals(item.getRole()) || "assistant".equals(item.getRole()))
                            && item.getContent() != null && !item.getContent().isBlank())
                    .toList();
            int fromIndex = Math.max(0, validHistory.size() - MAX_HISTORY_ITEMS);
            for (int i = fromIndex; i < validHistory.size(); i++) {
                AgentStudyRequest.ChatHistoryItem item = validHistory.get(i);
                ObjectNode msg = objectMapper.createObjectNode();
                msg.put("role", item.getRole());
                msg.put("content", truncate(item.getContent().trim(), 800));
                msgs.add(msg);
            }
        }

        ObjectNode current = objectMapper.createObjectNode();
        current.put("role", "user");
        current.put("content", request.getMessage().trim());
        msgs.add(current);
        return msgs;
    }

    private ArrayNode buildToolsDefinition() {
        ArrayNode tools = objectMapper.createArrayNode();

        // 工具 1：search_books
        ObjectNode searchTool = objectMapper.createObjectNode();
        searchTool.put("type", "function");
        ObjectNode searchFn = objectMapper.createObjectNode();
        searchFn.put("name", "search_books");
        searchFn.put("description", "按关键词查询图书馆真实馆藏，最多返回20本候选图书");
        ObjectNode searchParams = objectMapper.createObjectNode();
        searchParams.put("type", "object");
        ObjectNode searchProps = objectMapper.createObjectNode();
        ObjectNode keywordProp = objectMapper.createObjectNode();
        keywordProp.put("type", "string");
        keywordProp.put("description", "非空搜索关键词，如学科、书名或标签，可用空格分隔，不超过50字");
        searchProps.set("keyword", keywordProp);
        searchParams.set("properties", searchProps);
        ArrayNode required = objectMapper.createArrayNode();
        required.add("keyword");
        searchParams.set("required", required);
        searchFn.set("parameters", searchParams);
        searchTool.set("function", searchFn);
        tools.add(searchTool);

        // 工具 2：list_my_borrowings
        ObjectNode borrowTool = objectMapper.createObjectNode();
        borrowTool.put("type", "function");
        ObjectNode borrowFn = objectMapper.createObjectNode();
        borrowFn.put("name", "list_my_borrowings");
        borrowFn.put("description", "查询当前登录用户自己正在借阅的图书（无需传入任何用户ID）");
        ObjectNode borrowParams = objectMapper.createObjectNode();
        borrowParams.put("type", "object");
        borrowParams.set("properties", objectMapper.createObjectNode());
        borrowTool.set("function", borrowFn);
        borrowFn.set("parameters", borrowParams);
        tools.add(borrowTool);

        return tools;
    }

    private JsonNode extractFirstMessage(JsonNode resp) {
        JsonNode choices = resp.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new BusinessException("大模型未返回有效结果");
        }
        return choices.get(0).path("message");
    }

    private JsonNode parseToolArgs(String argsJson) {
        if (argsJson == null || argsJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(argsJson);
        } catch (Exception e) {
            return null;
        }
    }

    private ArrayNode toArrayNode(List<ObjectNode> list) {
        ArrayNode arr = objectMapper.createArrayNode();
        list.forEach(arr::add);
        return arr;
    }

    private void sendEvent(
            SseEmitter emitter,
            AtomicBoolean finished,
            AtomicReference<DeepSeekClient.StreamHandle> streamHandleRef,
            String eventName,
            Object payload
    ) {
        if (finished.get()) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(Result.ok(payload));
            emitter.send(SseEmitter.event().name(eventName).data(json));
        } catch (IOException | IllegalStateException e) {
            finished.set(true);
            cancelUpstream(streamHandleRef);
        }
    }

    private void sendErrorAndComplete(SseEmitter emitter, AtomicBoolean finished, int code, String message) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(Result.error(code, message));
            emitter.send(SseEmitter.event().name("error").data(json));
        } catch (Exception ignored) {
        } finally {
            try {
                emitter.complete();
            } catch (Exception ignored) {
            }
        }
    }

    private void completeSafely(SseEmitter emitter, AtomicBoolean finished) {
        if (finished.compareAndSet(false, true)) {
            try {
                emitter.complete();
            } catch (Exception ignored) {
            }
        }
    }

    private void cancelUpstream(AtomicReference<DeepSeekClient.StreamHandle> ref) {
        DeepSeekClient.StreamHandle handle = ref.get();
        if (handle != null) {
            handle.cancel();
        }
    }

    private static String safeMsg(Throwable err) {
        if (err == null || err.getMessage() == null || err.getMessage().isBlank()) {
            return "请稍后重试";
        }
        return truncate(err.getMessage(), 120);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen) + "...";
    }

    private record Stage1Decision(String type, String text, List<AgentBookVO> books) {
    }
}
