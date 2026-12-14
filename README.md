# GeneralAgent

GeneralAgent 为已有系统提供模型设置、会话管理、流式问答和可扩展的工具执行。可以直接嵌入聊天界面，也可以只用 HTTP API 自己搭建界面。前端使用 Vue 3，后端使用 Java 21、Spring Boot 和 MySQL 8.4。

| 你想做什么 | 从这里开始 |
| --- | --- |
| 在现有网页侧栏中加入助手 | 同源嵌入 [`/embed`](docs/integration.md#嵌入聊天窗口) |
| 在 Vue 项目中复用设置、对话、消息或输入框 | [组件入口](frontend/src/index.ts) 和 [Vue 接入示例](docs/integration.md#vue-组件) |
| 在 React、原生网页、Node.js 中调用 | [无运行时依赖的 JavaScript 客户端和类型声明](sdk/README.md) |
| 从其他语言调用 | [HTTP 约定及事件流](docs/integration.md#http-协议) |
| 让智能体调用业务系统 | [注册工具](docs/integration.md#添加业务工具) 和 [授权边界](docs/integration.md#接入宿主登录) |

## 本机运行

需要 JDK 21、Maven 3.9、Node.js 22、Docker Compose v2 和 OpenSSL。以下命令适用于 macOS、Linux 或 WSL。先在仓库根目录打开两个终端。

**终端一启动数据库和服务端**

```sh
sh scripts/init-env.sh
set -a
. ./.env
set +a
docker compose up -d --wait && (cd backend && mvn spring-boot:run)
```

**终端二启动前端**

```sh
cd frontend
npm ci
npm run dev
```

1. 打开 [聊天页](http://127.0.0.1:5173/agent)。演示用户名为 `1`，密码为本机 `.env` 的 `AGENT_DEMO_PASSWORD`。若端口被占用，使用 Vite 输出的地址。
2. 发送 `/time` 或「现在几点」即可测试工具。选择「逐项确认」可以体验拒绝或批准操作。新建对话、搜索、收藏、分组、分支和删除都会写入本机数据库。
3. 打开 [模型设置](http://127.0.0.1:5173/settings/ai?view=provider)，填写 OpenAI 兼容服务的 API 根地址和密钥，测试并启用文本模型。刷新模型，选择默认模型与思考强度，保存后新建聊天。支持本机 Ollama，详见下表。
4. 试试附带文本、DOCX、带文字层的 PDF 或图片提问。图片需要开启视觉能力。输入 `/doc 根据下列要点撰写会议纪要……` 可生成 Markdown 和 Word 文档。对话和附件会保存在数据库中，相关内容会发送给所选模型。
5. 在仓库根目录用 `node --env-file=.env examples/node.mjs` 测试 SDK。它会以演示身份创建会话、调用时间工具、等待并输出结果。

停用时按 Ctrl+C 关闭两个开发进程，在仓库根目录执行 `docker compose down`。再次启动保留原来的 `.env` 和数据库卷。

## 服务端配置

| 环境变量 | 作用 |
| --- | --- |
| `AGENT_DEMO_PASSWORD` | 本机演示登录密码，至少 16 位。宿主模式下不使用 |
| `AGENT_DB_PORT` | 本机 MySQL 端口，默认 13316。端口被占用时在根目录 .env 中设置其他空闲端口，重新加载环境后启动数据库和后端。显式设置 DB_URL 时以该地址为准 |
| `DB_URL`、`DB_USER`、`DB_PASSWORD` | 默认专用空库为 127.0.0.1:13316/general_agent，用户名 general_agent。首次启动由 Flyway 建表 |
| `AI_ENCRYPTION_KEY` | 模型凭据加密密钥，32 字节、Base64 编码。请分开备份，丢失会导致原有密钥无法解密 |
| `AI_LOCAL_OLLAMA_URL` | 可选，例如 `http://127.0.0.1:11434/v1`。地址从服务端访问 |
| `AI_ALLOWED_PRIVATE_HOSTS` | 私网模型服务的主机白名单，只在明确需要时配置 |
| `AGENT_MODEL_TOOLS` | 默认为 false。打开后可让模型为普通文本请求提议一个工具，仍须用户确认。筛选会增加模型调用，详见接入指南 |
| `SPRING_PROFILES_ACTIVE=host` | 禁用演示用户，启用宿主提供的 [HostSecurity](backend/src/main/java/io/generalagent/HostSecurity.java) |

本机演示默认使用 HTTP Basic，服务端只监听 127.0.0.1:8180。生产环境请配置宿主身份、专用数据存储、HTTPS 和同源 API 代理，避免把演示账户暴露到公网。前端构建产物位于 `frontend/dist`，需提供路由回退以及支持流式输出的代理。

## 验证

```sh
(cd backend && mvn test)
(cd frontend && npm ci && npm test && npm run build)
(cd sdk && npm test)
```

服务端测试启动临时 MySQL 和模拟模型服务，覆盖会话隔离、附件传递、模型选工具、权限撤销和重复批准。SDK 测试验证 CSRF、超时与取消等待、暂停审批和错误信息。无需真实模型密钥。
