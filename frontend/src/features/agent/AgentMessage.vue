<script setup lang="ts">
import { computed, ref } from 'vue'
import AgentAttachmentPreview from './AgentAttachmentPreview.vue'
import AgentDocumentCard from './AgentDocumentCard.vue'
import AgentUserMessage from './AgentUserMessage.vue'
import AgentMarkdown from './AgentMarkdown.vue'
import type { ChatMessage } from './agentChat'

const props = defineProps<{ message: ChatMessage; chatId?: string; working?: boolean }>()
const allFiles = ref(false)
const shownFiles = computed(()=>allFiles.value ? props.message.attachments : props.message.attachments?.slice(0,6))
const document = computed(() => {
  const details = props.message.details as {document?: {markdown: string; title: string}} | undefined
  return details?.document
})
</script>

<template>
  <AgentUserMessage v-if="message.role==='USER'" :text="message.text">
    <ul v-if="message.attachments?.length" class="agent-message-files" aria-label="附件">
      <li v-for="(file,index) in shownFiles" :key="file.name+index">
        <AgentAttachmentPreview v-if="chatId" :chat-id="chatId" :message-id="message.id" :index="index" :attachment="file" />
        <span v-else>{{ file.name }}</span>
      </li>
    </ul>
    <button v-if="message.attachments && message.attachments.length>6" type="button" class="file-toggle" :aria-expanded="allFiles" @click="allFiles=!allFiles">
      {{ allFiles ? '收起附件' : '显示全部 '+message.attachments.length+' 个附件' }}
    </button>
  </AgentUserMessage>
  <details v-else-if="message.role==='TOOL'" class="tool">
    <summary>工具调用</summary>
    <p>{{ message.text }}</p>
  </details>
  <div v-else class="agent-answer-message">
    <AgentMarkdown v-if="message.text" :text="message.text" />
    <AgentDocumentCard v-if="document?.markdown && chatId" :chat-id="chatId" :message-id="message.id" :title="document.title" :markdown="document.markdown" />
  </div>
</template>
<style scoped>
.tool { color:var(--muted); margin-block:10px; }
.tool summary,.file-toggle { cursor:pointer; }
.tool p { white-space:pre-wrap; overflow-wrap:anywhere }
.file-toggle { font-size:.85rem; color:var(--muted); }

.agent-message-files { max-height:25dvh; overflow:auto; display:flex; justify-content:flex-end; flex-wrap:wrap; max-width:100%; gap:6px; padding:0; margin:0; list-style:none; }
.agent-message-files li { min-width:0; max-width:100%; }
.agent-answer-message { min-width:0; }
</style>
