# AGENTS.md —— 这个项目给 AI 的长期规则

> 参考《告别古法编程：我的 AI coding 工作流》整理。每次开新会话，AI 先读这个文件再动手。
> 目标：这是练手项目，重点是**看懂每一处改动**，不是堆功能。

## 项目是什么

Spring Boot 3.5.16 + Java 17 + MyBatis-Plus 3.5.18 + MySQL(`mybatis_pra`) + Sa-Token 1.46，
前端是同源静态页（原生 JS，无框架无构建），放 `src/main/resources/static/`。
访问 `http://localhost:8080/`。

## 硬约束（改代码前必须遵守）

1. **响应格式统一**：所有接口和异常都返回 `Result{code,message,data}`，HTTP 状态恒为 200，
   业务状态看 `code`（200 成功 / 400 业务或参数错 / 401 未登录 / 404 不存在 / 500 服务端异常）。
   新增接口必须遵守，否则前端要改解析逻辑。
2. **前端只用一套请求封装**：`app.js` 里的 `request()`。业务代码不要直接写 `fetch`。
3. **`Book.borrowed` 是基本类型 boolean**，`updateById` 会把它一并写库。
   编辑图书时必须把原 `borrowed` / `userId` 一起 PUT 回去，否则已借出的书会被改成「在馆」。
4. **Sa-Token 拦截 `/**`**：`resources/static` 下新增文件后，要同步加进 `SaTokenConfig` 白名单，
   否则首页会 401 白屏。
5. 借阅规则（每人上限 5 本、并发防双借）在 `BorrowServiceImpl` 里，前端不要重复实现。

## 目录

```
src/main/java/com/spring/
  controller/   接口层（Result / ExceptionAdvice / BusinessException）
  Service/      业务层（BorrowServiceImpl 有事务和并发控制）
  mapper/       MyBatis-Plus BaseMapper
  pojo/         Book / User
  config/       SaTokenConfig（含静态资源白名单）
src/main/resources/
  application.yml
  static/       index.html / app.js / style.css
```

## 开发流程（每一步都要用户看得懂）

1. **需求先对齐**：模糊需求要先用问题卡片问清边界，不要直接开写。
   影响功能范围、业务规则、关键设计的决定由**用户**拍板；细节 AI 自行处理。
2. **先出计划**：说明要改哪几个文件、为什么、怎么验证，等用户确认再动手。
3. **小步实现**：一次只做一个可验收的小步，不顺手重构无关代码。
4. **验证分级**：改完先跑 `mvn compile`（或让用户启动），再点页面「后端自检」跑一遍。
   改动越大，回归范围越大。
5. **每次改动后提交 git**，提交信息写清改了什么、为什么。

## 验证手段（现成的，不用另写脚本）

- **登录页「检测后端连接」**：登录进不去时用，判断是后端没起、拦截器配错、还是接口不存在。
- **主界面「后端自检」**：会真实走一遍 新增→查→改→借→重复借(应失败)→还→删，跑完自动清理。
  哪一行红就是哪个接口/哪条业务规则坏了，说明里是后端返回的原话。
- **接口文档**：`http://localhost:8080/doc.html`。

## 已知未处理（别当成 bug）

- 密码明文存储、明文比对，未加密。
- 没有角色权限：任何登录用户都能删图书、删用户。
- 图书列表没有分页，全量返回。
- 没有借阅历史表，只记录「当前借出」，归还后不留痕。
- 没有独立的注册接口，注册走 `POST /user`。
