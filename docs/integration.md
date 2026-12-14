# 接入 GeneralAgent

先按[本机启动步骤](../README.md)验证基础对话，再根据宿主选择接入方式。所有客户端使用同一套 HTTP 接口，用户身份由服务端确定。

## 嵌入聊天窗口

将前端构建产物部署到同一站点，例如在 `frontend` 执行 `npm run build -- --base=/assistant/`，将 `dist` 映射到 `/assistant/`，并把该前缀下的前端路由回退至它的 `index.html`。在站点根路径为 `/api/v1/` 配置同源代理。只把 iframe 放进业务页即可，无需在宿主加载 Vue。

```html
<iframe src="/assistant/embed" title="智能助手"
        style="width:100%;height:100%;min-height:480px;border:0"></iframe>
```

开发环境使用 `/embed`。此视图隐藏外层导航和聊天列表，创建会话或分支不改变宿主页地址。登录由站点处理，请确保浏览器允许同源嵌入。不要把登录令牌或业务数据放进 URL。刷新会回到新聊天，已保存的会话可在完整界面查看。

## Vue 组件

需要定制交互时，把 `frontend/src` 的源码作为独立目录接入，依赖和 Vite 配置见 [package.json](../frontend/package.json) 及 [vite.config.ts](../frontend/vite.config.ts)。复用宿主的 Vue、Pinia 和 Vue Router 实例。在挂载前引入 `styles/index.css`、`styles/touch.css`，注意全局 CSS 重置。使用 [App.vue](../frontend/src/App.vue) 中的通知区和 [main.ts](../frontend/src/main.ts) 中的路由。仅使用侧栏时也应保留模型设置和聊天链接的路由。

```vue
<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {AgentPage, useAgentSession, setAgentApiBase} from './general-agent/index'

const props = defineProps<{recordId: string; summary: string}>()
const session = useAgentSession()
const failed = ref(false)
// 自定义同源代理时在应用启动处调用一次，默认就是 /api/v1。
setAgentApiBase('/api/v1')
onMounted(() => session.load().catch(() => { failed.value = true }))
</script>

<template>
  <p v-if="failed">请检查登录状态</p>
  <AgentPage v-else-if="session.user" :key="props.recordId" embedded
    welcome="关于当前记录，有什么问题？" :context="props.summary" />
</template>
```

`context` 只在用户勾选「附带当前页面内容」后随消息作为文本附件提交。该选项在上下文变化时会复位。只传当前用户有权查看的最小必要信息。切换用户时销毁旧实例、清理会话状态并重新加载，避免共享聊天草稿。需要监听新聊天 ID 时绑定 `@chat`。完整设置页为 `AgentSettings`，可单独取用 `ProviderSettings`、`ModelUsagePanel`、`AgentThread`、`AgentComposer`，见[全部导出项](../frontend/src/index.ts)。

## HTTP 协议

前缀为 `/api/v1`。请求和响应使用 JSON，成功时正文位于 `data`，204 没有正文。错误可能包含 `code`、`message`、`requestId`。以字符串保存所有资源 ID。每个登录用户维护独立的会话和 Cookie，写请求应先读取 `GET /auth/csrf`，用响应的 `data.headerName` 作为请求头名称，`data.token` 作为值，并带上相同的 Cookie。

| 请求 | 作用 |
| --- | --- |
| GET `/agent/session` | 获取当前用户、偏好与本机原生调度开关 codexAvailable |
| GET `/agent/tools` | 查询当前账户可见的工具，返回 name、label、readOnly、category、description、example、acceptsInput |
| GET `/agent/models` | 从 items 选取有权限的文本模型，vision 表示图像能力 |
| POST `/agent/chats` | 用 `{"title":"工单咨询","approval":"CHANGES"}` 创建聊天，需要问答时另传 modelId |
| POST `/agent/chats/{id}/turns` | 提交 `{"text":"/time","attachments":[]}`，202 表示已入队 |
| GET `/agent/chats/{id}` | 取得 chat、messages、pending、activeTaskId，chat.busy 表示尚未完成 |
| GET `/tasks/{activeTaskId}/events` | SSE 事件，包括 AGENT_TEXT_DELTA 和 AGENT_TEXT_RESET。按 sequence 去重，重置时清除旧增量 |
| POST `/agent/chats/{id}/resolve` | 显示待审批操作后，提交 `{"pendingId":"待处理项的ID","decision":"approve"}` 或选择 decline |
| POST `/tasks/{activeTaskId}/cancel` | 请求中止当前任务。外部已提交的操作由接入方处理 |

创建或更新聊天时可传 `strength`，例如 `{"strength":"DEEP"}`。五档依次为 FAST（极速）、LIGHT（轻量）、BALANCED（均衡，默认）、PRECISE（精细）和 DEEP（深入）。该参数通过回答提示词调整细节和核对程度，不要求模型支持专有推理参数。新聊天输入框通过 `PATCH /agent/session` 保存 `agentStrength` 和 `agentModelId`，已有聊天单独保存强度。

等待期间可以轮询会话，也可订阅 SSE，反向代理应关闭事件缓冲。出现 pending 时停下来等用户选择。任务终止或断线后重新获取会话快照，不要因超时重发写操作。参照 [SDK](../sdk/README.md) 和 [Node 示例](../examples/node.mjs)。

附件使用 `{"name":"example.txt","kind":"TEXT","content":"原文"}`。图片使用 IMAGE，DOCX 使用 FILE，二者 content 都是纯 Base64。Vue 端会先提取 PDF 文字。每次最多 200 个文件，单个 4 MiB，合计 12 MiB。模型输入另有限制，附件文本合计 60000 字符，图像合计 2 MiB。不要把密钥、登录 Cookie 或无关页面内容当作附件传递。

## 多步任务与审批

- 组合命令通过现有 `/turns` 提交。`/flow /column 金额 @file |> /stats |> /note 本月统计` 将单个附件中的金额列交给统计工具，最后请求保存笔记。各步用两侧带空白的 `|>` 分开。先解析 2 至 6 个命令，再绑定数据。首步可在末尾使用 `@file` 或 `@last`，后续各步自动接收上一项输出。附件、历史回答和工具结果只作为数据。写操作只能放在最后一步。执行出错即停止该组合。
- `AGENT_MODEL_TOOLS=true` 时，已选模型、未命中本地命令的请求可以进入调度。支持纯文本或单个文本类附件，图片或多附件请求仍走普通问答。模型接收本次目标、强度、已授权并提供 `modelDescription()` 的工具说明和示例，以及本次已完成步骤的参数、结果摘要和澄清记录。工具结果最多反馈 4000 字符。模型可用 `@previous` 引用上一项成功且未截断的输出。工具调用和澄清合计最多 12 步。不可用的 JSON 提议允许纠正一次，普通模型首轮无法规划时回到普通问答，后续无法规划或重复提议时停止。成功写入后允许再次发起相同查询来验证结果。
- 对于单个附件，调度器先提供文件类型提示。首个工具须支持只读输入并使用 `@file`，审批显示命令和附件名。批准后服务端才将附件绑定到工具，最多 60000 字符。模型后续能看到工具返回的内容。普通问答和未能规划而回到问答的情况仍按原有方式将附件发往模型。敏感数据请使用明确的本地组合命令，并注意聊天历史的可见范围。
- `pending.kind` 为 `APPROVAL` 时，向用户展示完整的 `description` 和可选项。`pending.data.modelProposed` 为真时同时展示 `purpose`、`step`，说明结果可能发往所选模型。模型提出的每一步都要审批。`QUESTION` 时展示问题并收集回答。`/resolve` 的 `decision` 为批准选项值、澄清文本或 `decline`。每次处理后重新等候，可能连续出现多次待处理项。
- 除上述附件引用外，审批命令含展开后的参数最多 4000 字符。支持输入且可直接执行的只读工具上限为 60000 字符，工具可另设限制。`TOOL` 消息的 `details` 包含 `name`、`readOnly`、`step`、`stage`、`elapsedMs`、`result` 及 `truncated`。订阅方可在 `AGENT_CHAT_CHANGED` 后重取快照。服务端保存执行记录和检查点，遇到已记录的中断步骤将停止重放。外部写入仍需宿主保证幂等性。

### 执行计划与恢复

`pending.data.plan` 与 `TOOL` 消息中的 `details.plan` 是计划快照。每项包含 `step` 和 `status`，状态使用 `pending`、`in_progress`、`completed`。最多一项为当前步骤。前端可订阅当前任务的 `AGENT_PLAN_UPDATED`，用 `payload.plan` 替换计划，断线后重新读取会话。`pending.data.choices` 仅为澄清问题提供建议，保留自由输入。选中后需要用户提交。审批只能提交服务端给出的选项。

调度器可在提议中附加 `next`（最多五个后续目标）或在问题中附加 `choices`（两到三个候选回答）。服务端根据实际结果推进状态。旧记录在发给模型时缩短至每字段 600 字符，保留最近两条记录和数据绑定所需的原始结果。`@previous` 取最近一次工具结果，忽略中间的澄清。

服务端使用 `callId` 关联步骤和检查点。工作进程中断后，如果同一任务重新领取，且原审批、调度配置、可用工具及最后执行记录均能核对，模型可以从已保存的结果继续规划。无法核对、普通组合命令中断或任务主动取消时不会自动重放已记录的操作。外部写入在记录提交前中断仍需宿主做幂等处理。

### 原生 Codex 调度

仅用于本机演示用户。普通模型由 `AGENT_MODEL_TOOLS` 控制，原生入口独立启用。参考了用户提供的 OpenAI Codex 源码中的 `codex-rs/core/src/session/turn.rs`、`codex-rs/protocol/src/plan_tool.rs`、`codex-rs/core/src/tools/handlers/plan_spec.rs` 及 `sdk/typescript/src/exec.ts`。这里采用独立实现的 Java 调度层和 CLI 进程适配器。仓库不内置 Codex 源码或二进制。

1. 在启动后端的环境中设置 `AGENT_CODEX_BIN` 为可信的原生可执行文件绝对路径，`AGENT_CODEX_API_KEY` 由本机秘密管理方式提供。可选 `AGENT_CODEX_MODEL`。重启服务后读取 `GET /agent/session`，仅在 `codexAvailable` 为真时显示该入口。该字段检查本地配置，不验证密钥额度。
2. 通过 `/turns` 提交 `/codex 任务目标`，也可用 [SDK 示例](../examples/codex.mjs)。只接收单个文本类附件。请求与工具目录、后续澄清和必要的执行记录经 CLI 发往 OpenAI Responses 接口。每次规划启动独立临时会话，单次限时 90 秒。不复用桌面登录，费用不进入普通模型用量统计。缺少配置或原生调用失败时不会转交其他模型。
3. `CodexPlanner` 通过标准输入传入目标，从 JSONL 读取完成事件，仅采纳完整轮次的最终回答。使用临时工作目录和独立的 `CODEX_HOME`，只读模式，关闭 shell、联网搜索、应用和多智能体。CLI 只负责返回决策。`pending.data.planner` 为 `codex` 时，审批界面应向用户说明数据流向。所有 GeneralAgent 工具都经过已有的权限校验和逐步审批。
4. 用 `GA_TEST_CODEX="$(command -v codex)" mvn test` 在 backend 目录启用真实 CLI 协议测试。测试使用本地模拟 Responses 服务和临时凭据。测试版本为 Codex CLI 0.177.3。

## 添加业务工具

在 `backend/src/main/java/io/generalagent/tools/CountCharacters.java` 加入下面的示例，重启服务后发送 `/char_count 你好`。工具由 Spring 自动发现，工具目录及工具箱随之更新。

```java
package io.generalagent.tools;

import io.generalagent.ai.ChatTool;
import org.springframework.stereotype.Component;

@Component
public class CountCharacters implements ChatTool {
    public String name() { return "char_count"; }
    public String label() { return "统计字符数"; }
    public boolean readOnly() { return true; }
    public boolean acceptsInput() { return true; }
    public String category() { return "示例"; }
    public String example() { return "你好"; }
    public String modelDescription() { return "统计指定文本的字符数。参数是要统计的原文。"; }
    public String execute(long userId, String argument) {
        return "字符数 " + argument.codePointCount(0, argument.length());
    }
}
```

- 工具名使用小写字母开头，后续可用小写字母、数字和下划线，总长最多 40，`doc`、`flow` 和 `codex` 为保留名。重名会在启动时被拒绝。
- 默认按写操作处理。可覆写 `availableTo(long userId)` 控制可见性，执行和恢复审批时会重新校验。工具内部仍需校验具体资源归属和参数。对外部写入设置超时、幂等键和审计，不要把用户参数拼接为命令。
- 先解析 `/工具名 参数`，再尝试工具的 `matches(request)`。自然语言精确匹配会把整句作为参数，多个匹配会要求用户指定。ASK 模式逐项确认，CHANGES 下明确的只读命令直接执行。写操作需要批准。
- `category()` 和 `example()` 提供搜索分类与安全的示例参数，`modelDescription()` 为空时不对模型公开。`acceptsInput()` 默认关闭。打开后，`bindInput(prefix, data)` 默认在前缀后追加文本。资源名等目标应由前缀显式指定，在自定义绑定中校验，禁止从不可信正文提取操作指令。
- `usesLastAnswer(request)` 可为明确引用上条回复的精确匹配启用数据绑定。`documentOutput()` 可把最终输出标记为可下载文档。参数不合法时抛出 `ChatTool.InputError` 并给出可公开的纠正提示。

## 接入宿主登录

默认演示模式会初始化账户 1，限本机测试。实际接入使用专用空库，并设置 `SPRING_PROFILES_ACTIVE=host`。该模式不会创建演示用户，要求宿主提供 [HostSecurity](../backend/src/main/java/io/generalagent/HostSecurity.java) 实现。以应用已有的 Spring Security 身份服务为例，在扫描范围内注册如下配置。

```java
@Bean
HostSecurity hostLogin(AuthenticationProvider existingProvider) {
    return http -> http.authenticationProvider(existingProvider)
            .httpBasic(basic -> basic.realmName("GeneralAgent"));
}
```

此处的 `AuthenticationProvider` 由宿主提供。使用单点登录时改为已有的会话过滤器。框架统一要求已登录，保留 CSRF，不要信任浏览器直接传入的用户标识。认证成功后的 `Principal.getName()` 应为十进制正整数 ID。接入方负责在首次访问前创建对应的 `sys_user(id)`。多个租户接入时为租户和用户组合分配全局唯一 ID，或者使用独立的服务和库。不要在已有业务库上直接运行示例迁移。

身份接入测试见 [HostIntegrationTest](../backend/src/test/java/io/generalagent/HostIntegrationTest.java)。它使用模拟登录身份和临时数据库。上线前还需验证宿主自己的身份提供方、权限和代理设置。
