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
| GET `/agent/session` | 获取当前用户及偏好 |
| GET `/agent/tools` | 查询当前账户可见的工具，返回 name、label、readOnly |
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

## 添加业务工具

在 `backend/src/main/java/io/generalagent/tools/CountCharacters.java` 加入下面的示例，重启服务后发送 `/count 你好`。工具由 Spring 自动发现，工具目录及首页按钮随之更新。

```java
package io.generalagent.tools;

import io.generalagent.ai.ChatTool;
import org.springframework.stereotype.Component;

@Component
public class CountCharacters implements ChatTool {
    public String name() { return "count"; }
    public String label() { return "统计字符数"; }
    public boolean readOnly() { return true; }
    public String modelDescription() { return "统计指定文本的字符数。参数是要统计的原文。"; }
    public String execute(long userId, String argument) {
        return "字符数 " + argument.codePointCount(0, argument.length());
    }
}
```

- 工具名使用小写字母开头，后续可用小写字母、数字和下划线，总长最多 40，`doc` 为保留名。重名会在启动时被拒绝。
- 默认按写操作处理。可覆写 `availableTo(long userId)` 控制可见性，执行和恢复审批时会重新校验。工具内部仍需校验具体资源归属和参数。对外部写入设置超时、幂等键和审计，不要把用户参数拼接为命令。
- 先解析 `/工具名 参数`，再尝试工具的 `matches(request)`。自然语言精确匹配会把整句作为参数，多个匹配会要求用户指定。ASK 模式逐项确认，CHANGES 下明确的只读命令直接执行。写操作需要批准。
- 如果配置 `AGENT_MODEL_TOOLS=true`，已选择模型、未附文件且本地没有匹配的普通文本请求可先进入模型筛选。只向模型发送本次请求及本用户可用、明确提供 `modelDescription()` 的工具说明。每轮最多提议一个工具。模型建议必须先经用户批准，回复正文和附件不会被解析成命令。供应商不支持 JSON 或模型返回无效建议时回到普通问答。审批仅限当前待处理项。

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
