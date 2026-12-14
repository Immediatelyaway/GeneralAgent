<script setup lang="ts">
import { defaultAgentStrength } from '../settings/preferenceOptions'
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { BookOpenText, Workflow, SquarePen, CircleAlert, FolderOpen, LoaderCircle, ShieldCheck, Star, Trash2 } from 'lucide-vue-next'
import { api, apiPath, errorText } from '../../api/http'
import UiButton from '../../components/UiButton.vue'
import UiDialog from '../../components/UiDialog.vue'
import UiSelect from '../../components/UiSelect.vue'
import { useNotices } from '../../stores/notices'
import { useSession } from '../../stores/session'
import AgentPlan from './AgentPlan.vue'
import AgentToolbox from './AgentToolbox.vue'
import type { CatalogTool } from './toolbox'
import AgentComposer from './AgentComposer.vue'
import AgentProgress from './AgentProgress.vue'
import { quickActions } from './actions'
import AgentThread from './AgentThread.vue'
import type { TaskEvent } from '../../types/model'
import { collectAgentFiles, packAgentFiles, type AgentFile } from './agentFiles'
import { chatPage, chatUrl, useAgentChats,
  type AgentChat, type PlanStep, type Approval, type ChatDetail, type ChatStrength } from './agentChat'

const props = withDefaults(defineProps<{
  embedded?: boolean
  context?: string
  welcome?: string
}>(), {welcome:'需要帮助吗？'})
const emit = defineEmits<{ chat: [id: string] }>()
const embeddedChatId = ref('')
const shareContext = ref(false)
watch(() => props.context, () => { shareContext.value=false })
const route = useRoute()
const router = useRouter()
const store = useAgentChats()
const notices = useNotices()
const session = useSession()
const viewport = ref<HTMLElement>()
const composer = ref<InstanceType<typeof AgentComposer>>()
const chatId = computed(() => props.embedded ? embeddedChatId.value : typeof route.params.chatId==='string' ? route.params.chatId : '')
const detail = ref<ChatDetail>()
const partial = ref('')
const loading = ref(false)
const active = ref(false)
const failed = ref('')
const operationError = ref('')
const draft = ref('')
const files = ref<AgentFile[]>([])
const chatModelSelection = ref('')
const newChatModelChoice = ref<string>()
const checkingRememberedModel = ref(Boolean(session.preferences.preferences.agentModelId))
const rememberedModel = computed(() => store.models.find(model=>model.id===session.preferences.preferences.agentModelId)?.id ?? '')
const modelSelection = computed(() => chatId.value ? chatModelSelection.value : newChatModelChoice.value ?? rememberedModel.value)
const approval = ref<Approval>('CHANGES')
const strength = ref<ChatStrength>('BALANCED')
const question = ref('')
const managing = ref(false)
const deleting = ref(false)
const titleEdit = ref('')
const groupEdit = ref('')
const serverTools = ref<CatalogTool[]>([])
const tools=computed<CatalogTool[]>(()=>session.user?.codexAvailable ? [
  {name:'codex',label:'Codex 调度',category:'任务',description:'将本轮目标交给独立的 Codex 模型。工具调用逐步确认。',example:'统计待办并按优先级提出建议',readOnly:false},
  ...serverTools.value
] : serverTools.value)
const livePlan=ref<PlanStep[]>([])
const toolboxOpen = ref(false)
const stopping = ref(false)
let interval: number | undefined
let stream: EventSource | undefined
let request: AbortController | undefined
let readToken = 0
let stale = false
let updatingStrength = Promise.resolve()

const pending = computed(() => detail.value?.pending || undefined)
const showWelcome = computed(() => !loading.value && !failed.value && !active.value &&
  !detail.value?.chat.busy && !detail.value?.messages.length && !pending.value)
const canSend = computed(() => !loading.value && !failed.value && !active.value && !detail.value?.chat.busy && !pending.value &&
  !!(chatId.value || !checkingRememberedModel.value) &&
  (!modelSelection.value || store.models.some(model=>model.id===modelSelection.value)) && !!(draft.value.trim() || files.value.length))
const groupName = computed(() => store.groups.find(group=>group.id===(detail.value?.chat.groupId || (!props.embedded && route.query.group)))?.name)
const tailActivity = computed(()=>{
  const last = detail.value?.messages.at(-1)
  return detail.value?.chat.busy && last?.role==='TOOL' ? last.id : undefined
})

function openBranch(chat:AgentChat) {
  store.updateIndex(chat)
  if(props.embedded)embeddedChatId.value=chat.id
  else void router.push(chatPage(chat.id))
}
watch([()=>route.hash,()=>detail.value?.chat.id],async ([hash])=>{
  if(props.embedded || !/^#reply-\d+$/.test(hash))return
  await nextTick()
  document.getElementById(hash.slice(1))?.scrollIntoView({block:'center'})
},{flush:'post'})
function atBottom() { return !viewport.value || viewport.value.scrollHeight-viewport.value.scrollTop-viewport.value.clientHeight<120 }
function scrollDown() { void nextTick(() => viewport.value?.scrollTo({top:viewport.value.scrollHeight})) }
function clearRefresh() { window.clearTimeout(interval); interval=undefined }
function schedule(delay = stream?.readyState===EventSource.OPEN ? 2400 : 900) {
  clearRefresh()
  if (!stale && chatId.value && detail.value?.chat.busy) {
    interval=window.setTimeout(()=>void refresh(),delay)
  }
}
watch(() => detail.value?.chat.busy ? detail.value.activeTaskId : undefined, id => {
  stream?.close()
  stream=undefined
  livePlan.value=[]
  partial.value=''
  if (!id || stale) return
  const events=stream=new EventSource(apiPath('/tasks/'+id+'/events'))
  let sequence=0
  events.onmessage=message=>{
    if (stream!==events || detail.value?.activeTaskId!==id) return
    const event=JSON.parse(message.data) as TaskEvent
    if (event.sequence<=sequence) return
    sequence=event.sequence
    if (event.type==='AGENT_PLAN_UPDATED' && Array.isArray(event.payload?.plan)) {
      const jump=atBottom()
      livePlan.value=event.payload.plan as PlanStep[]
      if (jump) scrollDown()
    } else if (event.type==='AGENT_TEXT_DELTA' && typeof event.payload?.delta==='string') {
      const jump=atBottom()
      partial.value+=event.payload.delta
      if (jump) scrollDown()
    } else if (event.type==='AGENT_TEXT_RESET') {
      partial.value=''
    } else if (event.type==='AGENT_CHAT_CHANGED' || /^TASK_(SUCCEEDED|FAILED|CANCELLED)$/.test(event.type)) schedule(45)
  }
  events.onerror=()=>{ if (stream===events) schedule(320) }
}, {flush:'sync'})
function apply(result: ChatDetail) {
  if (result.chat.id!==chatId.value) return
  const jump = atBottom()
  detail.value = result
  store.updateIndex(result.chat)
  if (!active.value) {
    chatModelSelection.value = result.chat.modelId || ''
    approval.value = result.chat.approval || 'CHANGES'
    strength.value = result.chat.strength || 'BALANCED'
  }
  if (jump) scrollDown()
  schedule()
}
async function refresh(reset = false) {
  const id = chatId.value
  clearRefresh()
  request?.abort()
  if (!id) return
  const read = ++readToken
  const controller = request = new AbortController()
  if (reset) loading.value = true
  try {
    const result = await api<ChatDetail>(chatUrl(id), {signal:controller.signal})
    if (stale || controller.signal.aborted || read!==readToken || chatId.value!==id) return
    failed.value = ''
    apply(result)
  } catch (failure) {
    if (!stale && !controller.signal.aborted && read===readToken) failed.value = errorText(failure)
  } finally {
    if (read===readToken) loading.value=false
    if (read===readToken && !controller.signal.aborted) schedule()
  }
}
watch(chatId, () => {
  toolboxOpen.value=false
  request?.abort()
  clearRefresh()
  readToken++
  detail.value=undefined
  loading.value=false
  failed.value=''
  operationError.value=''
  draft.value=''
  files.value=[]
  question.value=''
  chatModelSelection.value=''
  newChatModelChoice.value=undefined
  approval.value='CHANGES'
  strength.value=defaultAgentStrength(session.preferences.preferences)
  if (chatId.value) void refresh(true)
}, {immediate:true})
watch(() => store.chats.find(item=>item.id===chatId.value), chat=>{
  if(chat && detail.value?.chat.id===chat.id) {
    detail.value.chat.title=chat.title
    detail.value.chat.favorited=chat.favorited
  }
})
watch(() => pending.value?.id,() => { question.value='' })
onMounted(async () => {
  try { serverTools.value = await api('/agent/tools') }
  catch (error) { notices.failed(error) }
})
watch(embeddedChatId,id=>emit('chat',id))
onMounted(() => { void store.loadModels().catch(notices.failed).finally(()=>{ checkingRememberedModel.value=false }) })
onUnmounted(() => { stale=true; request?.abort(); stream?.close(); clearRefresh() })

function attach(selected: File[]) {
  const result=collectAgentFiles(files.value,selected)
  files.value=result.files
  operationError.value=result.error
}
function prefill(action: { prompt: string; pickFile?: boolean }) {
  draft.value=action.prompt
  void nextTick(()=>composer.value?.focus())
  if (action.pickFile) composer.value?.pick()
}
function insertTool(tool:CatalogTool) {
  const existing=draft.value.trim()
  const keep=existing && !/^\/\w*$/.test(existing)
  if (keep && tool.name==='flow') {
    notices.show('请先保存或清空草稿，再选组合流程。')
    return
  }
  const input=keep ? existing : tool.acceptsInput && files.value.length===1 && !['write','column'].includes(tool.name)
    ? '@file' : tool.example || ''
  draft.value='/'+tool.name+' '+input
  requestAnimationFrame(()=>composer.value?.focus(keep ? undefined : input))
  if (!files.value.length && (input.endsWith('@file') || input.includes('@file |>'))) {
    notices.show('请用 + 添加一个附件，再发送命令。')
  }
}
async function stopTask() {
  const id=detail.value?.activeTaskId
  if (!id || stopping.value) return
  stopping.value=true
  try {
    await api('/tasks/'+id+'/cancel',{method:'POST'})
    if (detail.value?.activeTaskId===id) schedule(50)
  } catch (error) { notices.failed(error) }
  finally { stopping.value=false }
}
async function send() {
  if (!canSend.value) return
  active.value=true
  operationError.value=''
  const selectedFiles = [...files.value]
  const previousText = draft.value
  const requested = draft.value.trim()
  const text = requested || '总结附件'
  const context = shareContext.value ? props.context?.trim() : ''
  const chosenModel = modelSelection.value
  let id = chatId.value
  const startingRoute = route.fullPath
  try {
    const attachments=await packAgentFiles(selectedFiles)
    if (context) {
      attachments.push({name:'页面上下文.txt',kind:'TEXT',size:new Blob([context]).size,content:context})
    }
    await updatingStrength
    const created = !id
    if (created) {
      const groupId = !props.embedded && typeof route.query.group==='string' ? route.query.group : undefined
      const title=Array.from(text.replace(/\s+/g,' ')).slice(0,60).join('')
      id=(await store.create({title,groupId,approval:approval.value,modelId:chosenModel || null,strength:strength.value})).id
      if (!stale && route.fullPath===startingRoute) {
        if (props.embedded) embeddedChatId.value=id
        else await router.replace(chatPage(id))
      }
    }
    const result=await api<ChatDetail>(chatUrl(id)+'/turns', {method:'POST',body:{text,attachments}})
    if (!stale && chatId.value===id) {
      request?.abort()
      loading.value=false
      chatModelSelection.value=result.chat.modelId || ''
      approval.value=result.chat.approval || 'CHANGES'
      strength.value=result.chat.strength || strength.value
      draft.value=''
      files.value=[]
      apply(result)
      scrollDown()
    } else store.updateIndex(result.chat)
  } catch (failure) {
    operationError.value=errorText(failure)
    if (chatId.value===id) {
      draft.value=previousText
      files.value=selectedFiles
    }
  } finally {
    active.value=false
    schedule()
  }
}
async function setModel(model: string) {
  const current=detail.value?.chat
  const account=session.user?.id
  if (current) {
    if ((current.modelId || '')===model) return
    chatModelSelection.value=model
    active.value=true
    try {
      const chat = await store.update(current.id,{modelId:model || null})
      if (detail.value?.chat.id===chat.id) detail.value={...detail.value,chat}
    } catch (failure) {
      if (detail.value?.chat.id===current.id) chatModelSelection.value=current.modelId || ''
      notices.failed(failure)
      return
    } finally { active.value=false }
  } else newChatModelChoice.value=model
  if (account && account===session.user?.id) {
    void session.save({preferences:{agentModelId:model}}).catch(notices.failed)
  }
}
async function setApproval(mode: Approval) {
  const current=detail.value?.chat
  if (!current || current.approval===mode) return
  active.value=true
  try {
    const chat = await store.update(current.id,{approval:mode})
    if (detail.value?.chat.id===chat.id) detail.value={...detail.value,chat}
  } catch (failure) { approval.value=current.approval; notices.failed(failure) }
  finally { active.value=false }
}
function setStrength(value: ChatStrength) {
  strength.value=value
  const id = detail.value?.chat.id
  if (!id) {
    updatingStrength=updatingStrength.then(async ()=>{
      if (strength.value===value) await session.save({preferences:{agentStrength:value}})
    }).catch(notices.failed)
    return
  }
  updatingStrength=updatingStrength.then(async ()=>{
    if (id!==chatId.value || strength.value!==value || detail.value?.chat.strength===value) return
    try {
      const chat=await store.update(id,{strength:value})
      if (detail.value?.chat.id===id) detail.value={...detail.value,chat}
    } catch (failure) {
      if (detail.value?.chat.id===id && strength.value===value) strength.value=detail.value.chat.strength || 'BALANCED'
      notices.failed(failure)
    }
  })
}
async function resolve(decision: string) {
  const action = pending.value
  const id = chatId.value
  if (!action || !id || active.value || !decision.trim()) return
  operationError.value=''
  active.value=true
  try {
    const result=await api<ChatDetail>(chatUrl(id)+'/resolve',{method:'POST',body:{pendingId:action.id,decision:decision.trim()}})
    if (id===chatId.value) apply(result)
    else store.updateIndex(result.chat)
  } catch (failure) { operationError.value=errorText(failure) }
  finally { active.value=false; schedule() }
}
function openManage() {
  const chat=detail.value?.chat
  if (!chat) return
  titleEdit.value=chat.title
  groupEdit.value=chat.groupId || 'recent'
  deleting.value=false
  managing.value=true
}
async function saveChanges() {
  const chat=detail.value?.chat
  if (!chat || active.value || !titleEdit.value.trim()) return
  active.value=true
  try {
    const updated=await store.update(chat.id,{title:titleEdit.value.trim(),groupId:groupEdit.value==='recent' ? null : groupEdit.value})
    if (detail.value?.chat.id===chat.id) detail.value={...detail.value,chat:updated}
    managing.value=false
  } catch (failure) { notices.failed(failure) }
  finally { active.value=false }
}
async function removeChat() {
  const chat=detail.value?.chat
  if (!chat || active.value || chat.busy || pending.value) return
  active.value=true
  try {
    await store.removeChat(chat.id)
    managing.value=false
    if (chatId.value===chat.id) {
      if (props.embedded) embeddedChatId.value=''
      else await router.replace('/agent')
    }
  } catch (failure) { notices.failed(failure) }
  finally { active.value=false }
}
async function favoriteChat() {
  const chat=detail.value?.chat
  if (!chat || active.value) return
  active.value=true
  try {
    const updated=await store.update(chat.id,{favorited:!chat.favorited})
    if (detail.value?.chat.id===chat.id) detail.value={...detail.value,chat:updated}
  } catch (failure) { notices.failed(failure) }
  finally { active.value=false }
}
</script>

<template>
  <section class="agent-page" :class="{'agent-page-start':showWelcome,'agent-embedded':!!embedded}" aria-label="智能体">
    <header v-if="!showWelcome || detail" class="agent-page-heading">
      <div class="agent-heading-title">
        <p v-if="groupName" class="muted">{{ groupName }}</p>
        <h1>{{ detail?.chat.title || '新聊天' }}</h1>
      </div>
      <div v-if="detail" class="agent-heading-actions">
        <UiButton v-if="embedded" variant="icon" aria-label="新聊天" title="新聊天" :disabled="active || detail.chat.busy || !!pending" @click="embeddedChatId=''; shareContext=false">
          <SquarePen :size="17" />
        </UiButton>
        <UiButton variant="icon" :aria-label="detail.chat.favorited ? '取消收藏聊天' : '收藏聊天'" :aria-pressed="detail.chat.favorited"
          :class="{favorite:detail.chat.favorited}" :disabled="active" @click="favoriteChat"><Star :size="17" :fill="detail.chat.favorited ? 'currentColor' : 'none'" /></UiButton>
        <UiButton variant="icon" aria-label="整理聊天" title="重命名或移动到文件夹" :disabled="active" @click="openManage"><FolderOpen :size="17" /></UiButton>
      </div>
    </header>

    <div v-if="!showWelcome" ref="viewport" class="agent-viewport">
      <div class="agent-thread">
        <p v-if="loading" class="agent-inline-status" role="status"><LoaderCircle :size="16" /> 正在读取聊天…</p>
        <div v-if="failed" class="agent-inline-error" role="alert"><CircleAlert :size="16" /> {{ failed }} <button type="button" class="bare-link" @click="refresh()">重试</button></div>

        <AgentThread v-if="detail?.messages.length" :messages="detail.messages" :chat-id="chatId" :pending="!!pending" @branch="openBranch" :working="detail.chat.busy" :partial="partial" />
        <AgentPlan :plan="pending?.data?.plan ?? livePlan"/>
        <AgentProgress v-if="(detail?.chat.busy || (!detail && active)) && !partial">{{ tailActivity ? '正在核对工具结果' : '正在处理任务' }}</AgentProgress>

        <section v-if="pending" class="agent-prompt" aria-label="待你处理">
          <div class="agent-prompt-title">
            <component :is="pending.kind==='APPROVAL' ? ShieldCheck : BookOpenText" :size="18" aria-hidden="true" />
            <h2>{{ pending.title }}</h2>
          </div>
          <p v-if="pending.data?.modelProposed && pending.data?.purpose && (pending.data.plan?.length ?? 0)<2">{{ pending.data.purpose }}</p>
          <p v-if="pending.description" dir="auto" class="operation-preview">{{ pending.description }}</p>
          <small v-if="pending.data?.modelProposed" class="muted">{{pending.kind==='QUESTION' ? '回答会发送给' : '批准后会执行此步骤，结果可能发送给'}}{{pending.data.planner==='codex'?'独立的 Codex 模型':'所选模型'}}。请勿提供密码或密钥。</small>
          <div v-if="pending.options?.length" class="agent-prompt-actions">
            <UiButton v-for="option in pending.options" :key="option.value" :variant="option.value==='approve' ? 'primary' : 'default'"
              :disabled="active" @click="resolve(option.value)">{{ option.label }}</UiButton>
          </div>
          <div v-else-if="pending.kind==='APPROVAL'" class="agent-prompt-actions">
            <UiButton :disabled="active" @click="resolve('decline')">拒绝</UiButton>
            <UiButton :disabled="active" variant="primary" @click="resolve('approve')">批准</UiButton>
          </div>
          <form v-else class="agent-answer" @submit.prevent="resolve(question)">
            <div v-if="pending.data?.choices?.length" class="suggestions">
              <UiButton v-for="item in pending.data.choices" :key="item" type="button" :disabled="active" :aria-pressed="question===item" @click="question=item">{{ item }}</UiButton>
            </div>
            <input v-model="question" required maxlength="2000" aria-label="回答智能体" placeholder="输入回答" />
            <UiButton type="button" :disabled="active" @click="resolve('decline')">停止</UiButton>
            <UiButton type="submit" variant="primary" :disabled="active || !question.trim()">提交回答</UiButton>
          </form>
        </section>
      </div>
    </div>

    <footer class="agent-composer-region">
      <div v-if="showWelcome" class="agent-welcome">
        <p v-if="groupName && !detail" class="muted">{{ groupName }}</p>
        <component :is="detail ? 'h2' : 'h1'">{{ welcome }}</component>
      </div>
      <p v-if="operationError" class="agent-inline-error agent-composer-note" role="alert"><CircleAlert :size="16" /> {{ operationError }}</p>
      <label v-if="context?.trim()" class="host-context">
        <input type="checkbox" v-model="shareContext" :disabled="active || detail?.chat.busy" />
        附带当前页面内容（{{ context.length }} 字）
      </label>
      <small v-if="draft.trimStart().startsWith('/codex ') && session.user?.codexAvailable" class="muted">本轮使用独立 Codex 模型，目标会发往 OpenAI，工具调用逐步确认。</small>
      <AgentComposer ref="composer" v-model:draft="draft" :model-id="modelSelection" :approval="approval" :strength="strength" :files="files"
        :has-tools="!!tools.length" @toolbox="toolboxOpen=true" :can-stop="!!(detail?.activeTaskId && detail.chat.busy)" @stop="stopTask"
        :models="store.models" :working="active || detail?.chat.busy || loading" :blocked="!!pending || !!failed" :can-send="canSend" :landing="showWelcome"
        @update:model-id="setModel" @update:approval="approval=$event; setApproval($event)"
        @update:strength="setStrength" @attach="attach" @clear="files=[]; operationError=''" @remove="files.splice($event,1)" @send="send" />
      <section v-if="showWelcome" class="agent-suggestions" aria-label="试试这些任务">
        <div class="agent-quick-actions">
          <button v-for="action in quickActions" :key="action.title" type="button" @click="prefill(action)">
            <component :is="action.icon" :size="17" aria-hidden="true" />
            {{ action.title }}
          </button>
          <button v-if="tools.length" type="button" @click="toolboxOpen=true">
            <Workflow :size="17" aria-hidden="true"/> 工具箱 · {{ tools.length }}
          </button>
        </div>
      </section>
    </footer>
  </section>

  <AgentToolbox v-model="toolboxOpen" :tools="tools" :draft="draft" @insert="insertTool" />
  <UiDialog v-model="managing" :busy="active" :title="deleting ? '删除聊天' : '整理聊天'">
    <template v-if="deleting">
      <p>删除「{{ detail?.chat.title }}」及其消息记录？删除后无法恢复。</p>
      <div class="dialog-footer"><UiButton :disabled="active" @click="deleting=false">取消</UiButton><UiButton :disabled="active" variant="danger" @click="removeChat">删除聊天</UiButton></div>
    </template>
    <form v-else class="form-stack" @submit.prevent="saveChanges">
      <label>聊天名称<input v-model="titleEdit" required maxlength="120" /></label>
      <label>聊天文件夹
        <UiSelect v-model="groupEdit" aria-label="聊天文件夹">
          <option value="recent">最近聊天</option>
          <option v-for="group in store.groups" :key="group.id" :value="group.id">{{ group.name }}</option>
        </UiSelect>
      </label>
      <div class="dialog-footer">
        <UiButton v-if="!detail?.chat.busy && !pending" variant="danger" :disabled="active" @click="deleting=true"><Trash2 :size="15" /> 删除聊天</UiButton>
        <UiButton type="submit" variant="primary" :disabled="active || !titleEdit.trim()">保存</UiButton>
      </div>
    </form>
  </UiDialog>
</template>

<style scoped>
.agent-page { min-width:0; height:100%; min-height:0; display:grid; grid-template-rows:auto minmax(0,1fr) auto; --agent-width:780px; }
.agent-page-heading { display:flex; align-items:center; gap:10px; padding:9px 30px; padding-inline-start:var(--agent-heading-start,30px); min-height:71px; }
.agent-heading-title { min-width:0; }
.agent-heading-title p { margin:0; font-size:.75rem; }
.agent-heading-title h1 { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; margin:0; font-size:1rem; font-weight:670; }
.agent-heading-actions { display:flex; flex:none; gap:3px; margin-inline-start:auto; }
.agent-heading-actions .favorite { color:#a16b08; }
[data-theme="dark"] .agent-heading-actions .favorite { color:#f1ba52; }
.agent-viewport { overflow:auto; overscroll-behavior:contain; min-height:0; background:var(--page); }
.agent-thread,.agent-composer-region { width:min(100%,var(--agent-width)); margin-inline:auto; padding-inline:clamp(10px,2.4vw,22px); }
.agent-thread { padding-block:clamp(18px,4vh,38px) 20px; font-size:.98rem; }
.agent-composer-region { padding-block:8px max(12px,env(safe-area-inset-bottom)); min-width:0; }
.agent-page-start { display:flex; flex-direction:column; overflow:auto; }
.agent-page-start .agent-composer-region { margin-block:auto; padding-block:clamp(56px,8vh,80px); }
.agent-welcome { margin:0 0 20px; text-align:center; }
.agent-welcome p { font-size:.83rem; margin:0 0 5px; }
.agent-welcome :is(h1,h2) { font-size:clamp(1.7rem,4vw,2.4rem); font-weight:670; line-height:1.2; margin:0; }
.agent-suggestions { margin-top:14px; }
.agent-quick-actions { display:flex; flex-wrap:wrap; gap:6px; }
.agent-quick-actions button { display:flex; gap:6px; padding:5px 10px; min-height:34px; align-items:center; color:var(--muted); background:var(--soft); border-radius:8px; font-size:.84rem; }
.agent-quick-actions button:hover { background:var(--accent-wash); color:var(--accent-ink); }
.agent-quick-actions svg { flex:none; }
.agent-quick-actions button[aria-expanded="true"] svg { transform:rotate(180deg); }
.agent-inline-status,.agent-inline-error { display:flex; align-items:center; gap:7px; margin:8px 0; color:var(--muted); font-size:.84rem; }
.agent-inline-error { color:var(--danger); }
.agent-inline-status > svg,.agent-inline-error > svg { flex:none; }
.agent-prompt { margin-top:14px; border-radius:10px; padding:12px; background:var(--soft); }
.agent-prompt-title { display:flex; align-items:center; gap:7px; color:var(--accent-ink); }
.agent-prompt-title svg { flex:none; }
.agent-prompt-title h2 { font-size:.94rem; margin:0; }
.agent-prompt p { white-space:pre-wrap; overflow-wrap:anywhere; margin:5px 0; }
.operation-preview { max-height:32dvh; overflow:auto; unicode-bidi:plaintext; }
.agent-prompt-actions,.agent-answer { display:flex; flex-wrap:wrap; gap:6px; align-items:center; margin-top:9px; }
.suggestions { display:flex;gap:6px;flex-wrap:wrap;flex-basis:100%; }
.suggestions button { white-space:normal;overflow-wrap:anywhere;height:auto;text-align:left;max-width:100% }
.suggestions button[aria-pressed=true] { color:var(--on-accent);background:var(--accent-fill) }
.agent-answer input { flex:1; min-width:140px; }
.agent-composer-note { margin:0 0 5px; }
@media(max-width:540px) { .agent-page-heading { padding-inline:var(--agent-heading-start,14px) 14px; } }
.agent-embedded .agent-page-heading,.agent-embedded .agent-composer-region { padding:12px; }
.agent-embedded .agent-welcome h1 { font-size:1.1rem; }
.agent-embedded.agent-page-start .agent-composer-region { margin-block:auto 0; }
.host-context { display:flex; align-items:center; gap:6px; font-size:.84rem; color:var(--muted); margin-bottom:8px; }
</style>
