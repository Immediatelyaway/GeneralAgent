<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useSession } from '../../stores/session'
import type {AgentFile} from './agentFiles'
import { Plus, ShieldCheck, Wrench, X } from 'lucide-vue-next'
import UiSelect from '../../components/UiSelect.vue'
import AgentComposerBox from './AgentComposerBox.vue'
import AgentAttachmentPreview from './AgentAttachmentPreview.vue'
import AgentChatStrength from './AgentChatStrength.vue'
import { approvalModes, type AgentModel, type Approval, type ChatStrength } from './agentChat'

const session=useSession()
const props = defineProps<{
  files: AgentFile[]
  models: AgentModel[]
  working?: boolean
  blocked?: boolean
  canSend?: boolean
  landing?: boolean
  hasTools?: boolean
  canStop?: boolean
}>()
const draft = defineModel<string>('draft',{required:true})
const modelId = defineModel<string>('modelId',{required:true})
const approval = defineModel<Approval>('approval',{required:true})
const strength = defineModel<ChatStrength>('strength',{required:true})
const emit = defineEmits<{ attach: [files: File[]]; remove: [index: number]; send: []; clear: []; toolbox: []; stop: [] }>()
function pick() {
  picker.value?.click()
}
function paste(event:ClipboardEvent) {
  if (!(event.target instanceof Element) || !box.value?.isInput(event.target)) return
  if (event.defaultPrevented || props.blocked || props.working || !event.clipboardData?.files.length) return
  if (document.querySelector('[role="dialog"]') || (event.target instanceof Element && !box.value?.isInput(event.target) &&
      event.target.closest('input,textarea,select,[contenteditable]'))) return
  event.preventDefault()
  emit('attach',Array.from(event.clipboardData.files))
  box.value?.focus()
}
onMounted(()=>window.addEventListener('paste',paste))
onUnmounted(()=>window.removeEventListener('paste',paste))
const box = ref<InstanceType<typeof AgentComposerBox>>()
const picker = ref<HTMLInputElement>()
const settings = computed(()=>approvalModes.find(item=>item.value===approval.value))
function focus(example?:string) { box.value?.focus(example) }
defineExpose({ focus, pick })
function handleFiles(event: Event) {
  const input = event.target as HTMLInputElement
  emit('attach',Array.from(input.files || []))
  input.value=''
}
function drop(event: DragEvent) {
  if (!props.blocked && !props.working && event.dataTransfer?.files.length) emit('attach',Array.from(event.dataTransfer.files))
}
</script>

<template>
  <AgentComposerBox ref="box" :data-agent-account="session.user?.id" v-model="draft" :landing="landing" aria-label="智能体消息" :can-send="canSend" :can-stop="canStop" @stop="emit('stop')"
    :disabled="blocked || working" @send="emit('send')" @dragover.prevent @drop.prevent="drop"
    :placeholder="blocked ? '请先处理上方的待确认事项' : '输入消息或添加附件'">
    <template #context>
      <div v-if="files.length" class="attachment-info">
        <span>已选 {{ files.length }} 个文件</span>
        <span v-if="files.some(file=>/\.pdf$/i.test(file.name))">发送 PDF 时仅附上提取的文字</span>
        <button type="button" :disabled="working || blocked" @click="emit('clear')">清空</button>
      </div>
      <ul v-if="files.length" class="agent-composer-files" aria-label="已选附件">
        <li v-for="(file,index) in files" :key="file.name+index" :title="file.name">
          <AgentAttachmentPreview :file="file" />
          <button type="button" :aria-label="'移除 '+file.name" :disabled="blocked || working" @click="emit('remove',index)"><X :size="13" /></button>
        </li>
      </ul>
    </template>
    <template #tools>
      <button type="button" class="composer-attach" aria-label="添加聊天附件" title="添加附件" :disabled="blocked || working" @click="pick"><Plus :size="20" /></button>
      <button v-if="hasTools" type="button" class="composer-attach" aria-label="工具箱" title="工具箱" :disabled="working || blocked" @click="emit('toolbox')"><Wrench :size="17"/></button>
      <input ref="picker" type="file" hidden multiple @change="handleFiles" />
      <div class="composer-approval">
        <ShieldCheck :size="15" aria-hidden="true" />
        <UiSelect v-model="approval" aria-label="工具批准设置" :disabled="working || blocked" :title="settings?.description">
          <option v-for="mode in approvalModes" :key="mode.value" :value="mode.value">{{ mode.name }}</option>
        </UiSelect>
      </div>
      <div class="composer-model">
        <AgentChatStrength v-model="strength" v-model:model-id="modelId" :models="models" :disabled="working || blocked" clearable />
      </div>
    </template>
  </AgentComposerBox>
</template>

<style scoped>
.composer-attach { display:grid; flex:none; width:34px; height:34px; place-items:center; border-radius:50%; color:var(--muted); }
.composer-attach:hover { color:var(--text); background:var(--soft); }
.composer-approval { display:flex; gap:3px; align-items:center; color:var(--muted); }
.composer-model { margin-inline-start:auto; min-width:0; }
.composer-approval :deep(.select-trigger) { max-width:100%; min-height:32px; font-size:.84rem; padding-inline:5px; background:transparent; border-color:transparent; box-shadow:none; }
.composer-approval :deep(.select-trigger:hover) { background:var(--soft); }
.attachment-info,.local-file { display:flex; align-items:center; gap:7px; min-width:0; font-size:.81rem; color:var(--muted); }
.attachment-info { flex-wrap:wrap; padding-inline:5px; }
.attachment-info button { color:var(--accent-ink); }
.attachment-info button:hover { text-decoration:underline; }
.attachment-info button:last-child { margin-left:auto; color:var(--muted); }
.local-file { padding:3px 5px; color:var(--text); }
.local-file span { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.local-file :is(svg,small) { flex:none; color:var(--muted); }
.agent-composer-files { max-height:min(18dvh,144px); overflow:auto; overscroll-behavior:contain; display:flex; flex-wrap:wrap; gap:6px; margin:0; padding:0; list-style:none; }
.agent-composer-files li { display:flex; align-items:center; gap:2px; min-width:0; max-width:min(100%,295px); background:var(--soft); border-radius:8px; }
.agent-composer-files li > button:last-child { display:grid; flex:none; color:var(--muted); place-items:center; width:24px; height:24px; margin-inline-end:3px; border-radius:6px; }
.agent-composer-files li > button:last-child:hover { background:var(--hover); color:var(--text); }
@media(max-width:560px) {
  .composer-approval > svg { display:none; }
  .composer-model { flex:1; display:flex; justify-content:flex-end; }
  .composer-model :deep(.chat-strength-trigger) { max-width:100%; }
  .composer-model :deep(.strength-pill) { display:none; }
}
</style>
