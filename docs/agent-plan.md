# 期末复习图书推荐与学习规划 Agent —— 定稿方案与接口契约

> 本文档为本项目 Agent 开发的唯一基准约束，所有后端实现、前端对接与答辩材料均须严格遵守。

---

## 1. 目标与边界

- **选题**：期末复习图书推荐与学习规划助手（基于现有 Spring Boot 3.5.16 + MyBatis-Plus + Sa-Token + MySQL 图书管理系统）。
- **核心原则**：最小学习量、讲得清、不堆复杂技术。
- **技术选型**：原生 HTTP（`RestClient` + JDK `HttpClient`）直连 **DeepSeek**（OpenAI 兼容接口）+ **两阶段 SSE**。
- **明确不做**：Spring AI、RAG、向量数据库、多 Agent、Python 服务、数据库存聊天记录、自动借书/还书/删数据。
- **交付目标**：除现场答辩（15 分）外，其余 85 分稳拿 **≥ 80%（≥ 68 分）**。

---

## 2. 两阶段 SSE 架构（解决 JSON 与流式冲突）

一次 `POST /agent/study` 请求在服务端分为两阶段，通过同一条 SSE 流依次推给前端：

### 阶段 1：工具调用 + 严格 JSON 选书（非流式）

1. **工具调用循环（最多 3 轮）**：
   - `temperature=0.2`、`top_p=0.9`。
   - 若模型一轮返回多个 `tool_calls`，**必须全部执行**，保留各自原 `tool_call_id` 逐条追加 `role: tool` 结果后继续请求，不能只处理第 1 个。
   - 每执行一次工具，立即向前端推送 `event: status`（如“正在查询馆藏，命中 8 本候选”）。
2. **独立 JSON 汇总请求（不带 `tools`）**：
   - 工具循环结束后，单独发一次**不带 `tools`** 的请求让模型输出结构化决策。
   - 请求必须带：`response_format: {"type":"json_object"}`、合理 `max_tokens`、`temperature=0.2`、`top_p=0.9`，且 Prompt 中明确包含 `json` 字样与结构示例。
   - 先检查 `finish_reason != "length"` 且 `content` 非空（不满足允许重试 1 次，仍失败走 `event: error`）。
3. **服务端硬校验**：
   - 解析 DTO，校验枚举 `type`（`recommend | clarify | empty | reject`）、字段长度、推荐数量（2～3 本）、`bookId` 去重。
   - **`bookId` 白名单校验**：每个 `bookId` **必须存在于本轮 `search_books` 查询结果中**；书名、作者、在馆状态全以数据库为准。
   - 若为 `clarify`（追问）/ `empty`（暂无馆藏）/ `reject`（跑题拒答）：推 `event: done` 后结束流。
   - 若为 `recommend`：先推 `event: books`（前端渲染卡片），再进入阶段 2。

### 阶段 2：流式生成复习建议（真 SSE）

- 只把“用户目标 + 已校验的 2～3 本书信息”发给 DeepSeek，开启 `stream=true`、`temperature=0.4`、`top_p=0.9`。
- 使用 JDK `HttpClient` 逐行读取上游 `data: {...}`，通过 `SseEmitter` 逐段向前端推送 `event: delta`。
- 完成后推送 `event: done` 并关闭流。

---

## 3. 只读工具规范（仅 2 个）

1. **`search_books(keyword)`**
   - `keyword` **必须非空且限制长度（如 ≤ 50 字）**；为空或空白直接返回空列表（不能兜底捞全库前 20 本，避免干扰追问分支）。
   - 按空格/逗号拆词（最多 4 词），`LIKE` 匹配书名/分类/标签/简介，在馆优先，`LIMIT 20`。
   - 返回精简 `BookCandidateDTO`（不含 `userId`）。**仅本工具结果可作为 `bookId` 推荐白名单。**
2. **`list_my_borrowings()`**
   - 在 Controller 主线程中通过 `StpUtil.getLoginIdAsString()` 获取当前 `userId` 并传入，**绝不允许模型传 `userId`**。
   - 直接复用 `BorrowServiceImpl.listBorrowedBooks(userId)` 并映射为 `BookCandidateDTO`（不含 `userId`）。
   - **仅作个性化背景参考，不可自动进入推荐白名单。**

Prompt 须约束：`reason` 只能依据书名、分类、标签和简介，禁止编造未提供的信息；前端卡片可标注“AI 推荐理由”。

---

## 4. 异步与生命周期管理

- 使用**有界线程池**执行异步任务，禁止直接 `new Thread`。
- 明确配置 `SseEmitter` 超时与阶段 1 / 阶段 2 HTTP 超时。
- 在 `SseEmitter` 的 `onTimeout`、`onCompletion`、`onError` 回调中，**立即取消上游 `HttpClient` 请求并关闭流**，避免前端断开后继续计费。
- 异步线程内发生的异常必须自行 `emitter.send(error)` 并 `complete()`（`ExceptionAdvice` 无法捕获异步线程异常）。

---

## 5. 前后端接口契约（`POST /agent/study`）

### 请求规范

- **URL**：`POST /agent/study`（需登录，Header 带 `satoken`）
- **前端消费方式**：必须使用 `fetch() + ReadableStream` 手动解析 SSE（`EventSource` 不支持 POST 和自定义请求头；原生前端应在 `app.js` 集中封装 `requestStream()` 处理跨 chunk 半行、`\r\n`、多行 `data:` 与注释心跳）。
- **请求体**：
  ```json
  {
    "message": "我要复习高数，基础一般想过线",
    "history": [
      { "role": "user", "content": "..." },
      { "role": "assistant", "content": "..." }
    ]
  }
  ```
  后端只接收 `user` / `assistant` 角色，且仅保留最近 6～8 条；对话历史仅存前端内存。

### 错误分两阶段

- **预检阶段失败**（未登录 401、请求 JSON/参数不合法 400）：在进入流前被 Sa-Token 或校验拦截，返回普通 `application/json` 的 `Result{code, message, data}`。
- **已接受请求**（`Content-Type: text/event-stream`）：后续所有异常均通过 SSE `event: error` 发送。

### SSE 线格式（每条 `data` 均包装为 `Result`）

```text
event: status
data: {"code":200,"message":"操作成功","data":{"step":"search_books","text":"正在查询馆藏..."}}

event: books
data: {"code":200,"message":"操作成功","data":[{"id":"b007","name":"高等数学（上册）同济版","author":"同济大学数学系","borrowed":false,"reason":"..."}]}

event: delta
data: {"code":200,"message":"操作成功","data":{"text":"建议先复习..."}}

event: done
data: {"code":200,"message":"操作成功","data":{"type":"recommend","text":""}}

event: error
data: {"code":500,"message":"大模型服务超时，请稍后重试","data":null}
```

> **防重复拼接约定**：当 `type = "recommend"` 时，正文只来自 `delta` 拼接，`done.text` 保持为空；当 `type = "clarify | empty | reject"` 时，无 `delta`，直接读取 `done.text`。

---

## 6. 分工与最小推进步骤

- **后端 + AI + 文档（你）**：库表与演示数据 → 2 个只读工具 → 两阶段 SSE 接口 → 留存 Prompt V1→V2→V3 对比 → 架构图与 Prompt 说明书。
- **前端（队友）**：按契约实现 `fetch` 流式对接、`status` 工具提示、`books` 卡片、`delta` 逐字渲染、内存历史、图书 `tags`/`description` 编辑（注意保留原 `borrowed`/`userId`）。

**推进顺序**：
1. 扩表与 28 本演示数据（已完成脚本）。
2. 完成 2 个只读工具（修正 `searchBooks` 非空校验 + 补 `listMyBorrowings`）。
3. 实现 `DeepSeekClient`（原生 HTTP 非流式 + 流式取消句柄）与 `POST /agent/study` 两阶段 SSE。
4. 联调与 5 类必测场景（追问 / 正常推荐 / 馆藏无书 / 跑题拒答 / 异常与假 `bookId` 拦截）+ 跑通原有「后端自检」。
5. 交付 4 件套：`README.md`（启动+2人分工）、系统架构图与选型说明、`Prompt 设计说明书`（参数+V1~V3+JSON 校验）、≤3 分钟演示视频。
