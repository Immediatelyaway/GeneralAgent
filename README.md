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
3. 点击左下角用户图标，进入[模型设置](http://127.0.0.1:5173/settings/ai?view=provider)，填写 OpenAI 兼容服务的 API 根地址和密钥，测试并启用文本模型。回到新聊天，在输入框选择模型和思考强度。新聊天中的选择会自动记住。支持本机 Ollama，详见下表。
4. 试试附带文本、DOCX、带文字层的 PDF 或图片提问。图片需要开启视觉能力。输入 `/doc 根据下列要点撰写会议纪要……` 可生成 Markdown 和 Word 文档。对话和附件会保存在数据库中，相关内容会发送给所选模型。
5. 在仓库根目录用 `node --env-file=.env examples/node.mjs` 测试 SDK。它会以演示身份创建会话、查询时间，并汇总一份示例 CSV 的金额列。

停用时按 Ctrl+C 关闭两个开发进程，在仓库根目录执行 `docker compose down`。再次启动保留原来的 `.env` 和数据库卷。

## 工具箱与多步任务

在聊天输入框旁打开工具箱，按任务、分类或命令搜索。点选工具只填入示例，编辑后发送。以下命令无需配置模型。带 `@file` 的示例需附一个可提取文字的文件，`@last` 引用当前会话上一条回答或生成的文档。

| 任务 | 示例 |
| --- | --- |
| 汇总 CSV 的金额列 | `/flow /column 金额 @file \|> /stats` |
| 去掉空行、去重并排序 | `/flow /clean @file \|> /unique \|> /sort` |
| 下载上一条答复的 Word 或 Markdown | `/export @last` |
| 提取 JSON 中第一项的名称 | `/json /items/0/name {"items":[{"name":"样品"}]}` |
| 换算单位、日期和时区 | `/convert 3.5 km m`、`/date 2026-10-01 +30`、`/zone Asia/Shanghai 2026-05-01T10:00Z` |
| 本机保存、检索和查看笔记 | 「把上次结果保存成笔记」、`/notes 会议`、`/lookup 1` |
| 本机管理待办或搜索已结束的聊天 | `/todo 整理周报`、`/todos`、`/done 1`、`/findchat 周报` |

组合流程支持 2 至 6 步，后一步自动接收前一步的输出。写入只能放在最后，执行前会显示完整命令并等待批准。展开工具记录可检查结果摘要和耗时。个人助理工具仅对本机演示用户开放，笔记和待办单独存储，删除聊天不会删除它们。编号请以实际查询结果为准。

开启 [模型调度](docs/integration.md#多步任务与审批) 后，选择模型并试试「找出整理周报的待办，确认是哪一条后标记完成」。也可以附一份 CSV，要求「统计金额列的合计和中位数」。模型可根据已批准步骤的结果继续选择工具或询问缺少的信息。步骤结果可能发给所选模型。停止任务不会撤销已完成的写入。

### 计划与 Codex 调度

在聊天里试试 `/flow /calc 22+8 |> /todo 整理清单`。执行计划会显示已完成、当前和待执行的步骤。批准前可查看实际写入内容，刷新后可以继续，结束后展开用时可查看记录。模型调度每轮最多 12 次操作和澄清，支持写入后再查询核实。

本机还可显式使用 `/codex 帮我找出周报待办并核对完成情况`。此入口使用独立的 Codex CLI 和 OpenAI API 凭据。启用后会把本轮目标、工具目录、澄清和继续任务所需的工具记录发送给 OpenAI，可能产生 API 费用。普通模型和本地组合流程可独立使用。详见 [Codex 接入和测试](docs/integration.md#原生-codex-调度)。

## macOS 桌面版

桌面客户端使用系统 WebKit，和网页版共用本机的账户、会话和模型配置。需要上面的后端环境、运行中的 Docker 和 Xcode 命令行工具。首次构建或代码更新后，在仓库根目录执行下列命令。请先停止旧版后端。

```sh
(cd frontend && npm ci && npm run build)
(cd backend && mvn clean package -DskipTests)
sh desktop/build.sh
./desktop/start.command
```

以后可双击 `desktop/start.command` 启动服务和应用，无需运行 Vite。若已有新版服务运行，可直接打开 `desktop/dist/GeneralAgent.app`。登录密码见本机 `.env` 的 `AGENT_DEMO_PASSWORD`。⌘N 回到新聊天，⌘, 进入设置，⌘R 刷新。退出窗口后服务可继续给网页使用，在启动终端按 Ctrl+C 停止。应用仅做本机签名。

启动脚本新启动的服务默认使用 `desktop/Workspace`。如果复用已运行的后端，以该进程的配置为准。工作目录对连接到同一服务的本机演示客户端可用。普通后端默认不开启工作目录，host 模式禁用这组工具。

- `/files` 列出最多 50 个文件。支持工作目录顶层的 txt、md、csv、json、log，文件名以字母、数字或下划线开头。
- `/write 记录.md 今天完成了原型` 经批准新建文件，不覆盖已有内容。写入命令全长最多 4000 字符，文件名不含空格。
- `/read 记录.md` 读取不超过 8 KiB 的 UTF-8 文本。结果会保存在会话中，后续问答可能将其作为历史发给模型。请只放入允许处理的资料。
- `/grep 待办` 在工作目录中按关键词搜索。`/compare 旧版.txt 新版.txt` 按行对比两个文件。
- 大文件、PDF、图片或目录外的资料可通过附件选择器手动添加。模型提出的工具操作均须确认，未开放任意系统命令。

## 服务端配置

| 环境变量 | 作用 |
| --- | --- |
| `AGENT_DEMO_PASSWORD` | 本机演示登录密码，至少 16 位。宿主模式下不使用 |
| `AGENT_WORKSPACE` | 可选的本机专用工作目录，指定已存在的绝对路径。不要设为主目录或项目根目录 |
| `AGENT_DB_PORT` | 本机 MySQL 端口，默认 13316。端口被占用时在根目录 .env 中设置其他空闲端口，重新加载环境后启动数据库和后端。显式设置 DB_URL 时以该地址为准 |
| `DB_URL`、`DB_USER`、`DB_PASSWORD` | 默认专用空库为 127.0.0.1:13316/general_agent，用户名 general_agent。首次启动由 Flyway 建表 |
| `AI_ENCRYPTION_KEY` | 模型凭据加密密钥，32 字节、Base64 编码。请分开备份，丢失会导致原有密钥无法解密 |
| `AI_LOCAL_OLLAMA_URL` | 可选，例如 `http://127.0.0.1:11434/v1`。地址从服务端访问 |
| `AI_ALLOWED_PRIVATE_HOSTS` | 私网模型服务的主机白名单，只在明确需要时配置 |
| `AGENT_MODEL_TOOLS` | 默认为 false。打开后可让模型按步骤选择工具、澄清及汇总。每个模型提议的操作均须审批，多步调度会增加模型调用 |
| `AGENT_CODEX_BIN`、`AGENT_CODEX_API_KEY` | 均为可选。设置可信的 Codex 可执行文件绝对路径和独立的 OpenAI API 密钥，供本机演示账户显式使用 `/codex`。宿主模式禁用 |
| `AGENT_CODEX_MODEL` | 可选的原生 Codex 模型标识，留空使用 CLI 默认值 |
| `SPRING_PROFILES_ACTIVE=host` | 禁用演示用户，启用宿主提供的 [HostSecurity](backend/src/main/java/io/generalagent/HostSecurity.java) |

本机演示默认使用 HTTP Basic，服务端只监听 127.0.0.1:8180。生产环境请配置宿主身份、专用数据存储、HTTPS 和同源 API 代理，避免把演示账户暴露到公网。前端构建产物位于 `frontend/dist`，需提供路由回退以及支持流式输出的代理。

## 验证

```sh
(cd backend && mvn test)
(cd frontend && npm ci && npm test && npm run build)
(cd sdk && npm test)
```

服务端测试启动临时 MySQL 和模拟模型服务，覆盖会话隔离、附件传递、工作流与模型调度、权限撤销和重复批准。SDK 测试验证 CSRF、超时与取消等待、暂停审批和错误信息。无需真实模型密钥。
