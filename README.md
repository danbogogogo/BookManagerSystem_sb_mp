# BookManagerSystem_sb_mp 图书管理系统

Spring Boot + MyBatis-Plus + Sa-Token 的练手项目：图书增删改查、借书还书、用户管理，
前端是 `src/main/resources/static` 下的原生 HTML/JS（无框架、无构建），前后端一起打成一个 jar。

## 功能

- 登录 / 退出（Sa-Token，token 放请求头 `satoken`）
- 图书：分页查询、新增、编辑、删除、借书、还书
- 用户：列表、新增、编辑、删除；借书上限校验、借阅计数
- 两种角色展示不同界面：普通用户看不到「用户管理」页签和图书增删改按钮（后端 `@SaCheckRole` 兜底）
- 接口文档：Knife4j / Swagger（`/doc.html`）
- 「后端自检」页签：一键跑一遍增删改借还的冒烟测试，跑完自动清理

## 技术栈

| 组件 | 版本 |
| --- | --- |
| JDK | 17 |
| Spring Boot | 3.5.16 |
| MyBatis-Plus | 3.5.18 |
| Sa-Token | 1.46.0 |
| MySQL | 8.0 |
| springdoc / Knife4j | 2.8.16 / 4.4.0 |

## 快速开始（3 步）

准备工作：装好 **JDK 17** 和 **MySQL 8.0**。Maven 不用自己装——仓库里带了 Maven Wrapper，
第一次运行 `mvnw` 会自动下载 Maven（已有 Maven 也可以直接用 `mvn`）。

### 1. 建库建表 + 初始数据

```bash
mysql -uroot -p < db/init.sql
```

没有命令行客户端就用 Navicat / DataGrip 打开 `db/init.sql` 全文执行。
脚本会创建 `mybatis_pra` 库、`user` / `book` 两张表和几个初始账号、6 本示例图书。

### 2. 改数据库配置

`src/main/resources/application.yml` 里改成你自己的 MySQL 账号密码（默认写的是 `root` / `123456`）：

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/mybatis_pra?...
    username: root
    password: 你的密码
```

### 3. 启动

```bash
# Windows
mvnw.cmd spring-boot:run
# macOS / Linux
./mvnw spring-boot:run
```

（已经装了 Maven 的话，`mvn spring-boot:run` 等价。想直接打包：`mvnw.cmd -DskipTests package` 然后 `java -jar target\BookManagerSystem_sb_mp-0.0.1-SNAPSHOT.jar`。）

浏览器打开 <http://localhost:8080>。

用 IDEA：`File → Open` 选 `pom.xml`（以项目方式打开），等 Maven 依赖下载完，
运行 `com.spring.bookmanagersystem_sb_mp.BookManagerSystemSbMpApplication`。

## 初始账号

| 账号 | 密码 | 角色 | 能看到什么 |
| --- | --- | --- | --- |
| `admin` | `123456` | 管理员 | 全部：图书增删改、用户管理、后端自检 |
| `user1` | `123456` | 普通用户 | 图书列表 + 借书/还书 + 我的借阅 |
| `user2` | `123456` | 普通用户 | 同上 |

## 接口文档

启动后访问：

- Knife4j：<http://localhost:8080/doc.html>
- Swagger UI：<http://localhost:8080/swagger-ui.html>

调试时先调 `POST /doLogin`（`userId`、`password`）拿 token，之后的请求在 header 里带 `satoken: <token>`。

## 约定与坑

- **统一响应**：HTTP 状态码恒 200，业务结果看响应体 `{code, message, data}`（200 成功，400 业务错误，401 未登录，403 无权限）。
- **token 存在内存里**：重启后端后旧 token 全部失效，前端会收到 401 自动退回登录页，属正常现象。
- **密码是明文存储**：练习项目故意简化，不要照搬到生产。
- **端口占用**：8080 被占用时改 `application.yml` 里的 `server.port`（或加启动参数 `--server.port=8081`）。
- **新增静态文件**：`spring.web.resources` 缓存已关；如果新增了 JS/CSS，记得确认 `SaTokenConfig` 的放行列表覆盖到它，否则会被登录拦截。
- 数据库连接串带上 `serverTimezone=Asia/Shanghai`，否则时间字段可能差 8 小时。
