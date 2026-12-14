# GeneralAgent JavaScript SDK

适用于现代浏览器及 Node.js 22，提供 ES 模块和 TypeScript 类型。可在应用内直接引用 `sdk/index.js`，也可运行 `npm install /path/to/GeneralAgent/sdk` 后从 `@immediatelyaway/general-agent` 导入。无需安装 Vue。此包从仓库本地接入。

```js
import { createAgentClient } from '@immediatelyaway/general-agent'

const client = createAgentClient({ baseUrl: '/api/v1' })
const chat = await client.createChat({ approval: 'CHANGES' })
await client.send(chat.id, '/time')
const result = await client.wait(chat.id)
if (result.pending) {
  console.log(result.pending.title, result.pending.description, result.pending.options)
} else {
  console.log(result.messages.at(-1)?.text)
}
```

- `session()`、`tools()` 和 `models()` 查询当前账户、工具及对话模型。要使用模型，在创建聊天时明确传入可用的 `modelId`。所有 ID 按字符串传递。
- `send(id, text, attachments)` 提交一轮，`chat(id)` 查看快照。`wait(id, { signal, timeoutMs, intervalMs })` 默认每 600 毫秒轮询，最多等待 120 秒。遇到待确认操作立即返回。中止等待不会取消任务，若需停止任务请显式调用 `cancel(activeTaskId)`。
- 先向用户显示待确认操作和选项。用户选择后调用 `resolve(chat.id, result.pending.id, selectedValue)`，然后重新 `wait(chat.id)`。客户端不会自动批准，也不会重试写入。
- 浏览器可通过 `new EventSource(client.eventsUrl(activeTaskId))` 接收流式增量。结束时关闭连接，再读取会话快照。
- 登录由宿主负责。浏览器使用同源会话；其他运行环境请通过 `createAgentClient({baseUrl, fetch})` 传入为当前用户维护登录态和 Cookie 的 fetch 函数。参照[本机 Node 演示](../examples/node.mjs)。禁止跨账户共享 Cookie 或在网页中写入服务端秘密。
- 请求失败抛出 `AgentError`，可检查 `status`、`code`、`requestId`。详见[类型声明](index.d.ts)。

## 提交组合流程

`flow` 与 `send` 使用同一个会话和提交端点。下面的两步会从 CSV 提取金额并计算统计值。

```js
await client.flow(chat.id, [
  {name:'column', argument:'金额 @file'},
  {name:'stats'}
], [{kind:'TEXT', name:'items.csv', content:'项目,金额\n书,45\n笔,5'}])
const report = await client.wait(chat.id)
console.log(report.pending ?? report.messages.at(-1))
```

通过 `tools()` 取得当前用户可用工具，组合 2 至 6 步。后续工具必须支持 `acceptsInput`，写操作只能是最后一步。包含 `|>` 的原始文本请作为附件传入。遇到 `QUESTION` 向用户展示问题，调用 `resolve` 传入用户回答。审批和澄清后都应再次等待并检查 `pending`，直到任务完成。详见[多步任务与审批](../docs/integration.md#多步任务与审批)。

### 原生 Codex 入口

确认 `(await client.session()).codexAvailable` 后，可用 `client.codex(chat.id, goal, attachments)` 显式选择独立 Codex 服务。目标及继续规划所需的结果会发送至 OpenAI。示例见 [codex.mjs](../examples/codex.mjs)。`wait` 返回后检查 `pending.data.plan` 和 `pending.data.choices`，展示实际操作，收到用户决定后再调用 `resolve`。当前任务可订阅 `AGENT_PLAN_UPDATED`。详见[接入说明](../docs/integration.md#原生-codex-调度)。
