import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { api } from '../../api/http'
import { useSession } from '../../stores/session'

export type Approval = 'ASK' | 'CHANGES'
export type ChatStrength = typeof import('../settings/preferenceOptions').strengthOptions[number]['value']
export const approvalModes = [
  { value:'ASK', name:'逐项确认', description:'每次调用工具前询问。' },
  { value:'CHANGES', name:'修改前确认', description:'查询自动执行。修改资料前先展示操作清单。' },
] as const

export interface AgentChat {
  id: string
  title: string
  groupId?: string | null
  favorited: boolean
  modelId?: string | null
  approval: Approval
  strength?: ChatStrength
  updatedAt: string
  busy?: boolean
}
export interface AgentGroup { id: string; name: string }
export interface ChatMessage {
  id: string
  role: 'USER' | 'ASSISTANT' | 'TOOL'
  text: string
  details?: unknown
  attachments?: { name: string; size: number; kind?: string }[]
  createdAt: string
}
export interface PlanStep {step:string; status:'pending'|'in_progress'|'completed'}
export interface ChatPrompt {
  id: string
  kind: 'APPROVAL' | 'QUESTION'
  tool?: string
  title: string
  description?: string
  options?: { value: string; label: string }[]
  data?: {modelProposed?:boolean; planner?:'codex'|'model'; purpose?:string; step?:number; plan?:PlanStep[]; choices?:string[]}
}
export interface ChatDetail {
  chat: AgentChat
  messages: ChatMessage[]
  pending?: ChatPrompt | null
  activeTaskId?: string | null
}
export interface AgentModel {
  id: string
  label: string
  vision?: boolean
}
export interface ChatAttachment {
  name: string
  size: number
  kind?: 'TEXT' | 'FILE'
  content?: string
}
export type ChatChanges = Partial<Pick<AgentChat,'title'|'groupId'|'favorited'|'modelId'|'approval'|'strength'>>

export const chatUrl = (id: string) => '/agent/chats/' + id
export const chatPage = (id: string) => '/agent/' + id

export const useAgentChats = defineStore('agent-chats', () => {
  const session = useSession()
  const chats = ref<AgentChat[]>([])
  const groups = ref<AgentGroup[]>([])
  const loading = ref(false)
  const models = ref<AgentModel[]>([])
  let accountGeneration = 0
  let indexRequest = 0
  let modelRequest = 0

  watch(() => session.user?.id, () => {
    accountGeneration++
    indexRequest++
    modelRequest++
    loading.value=false
    chats.value = []
    groups.value = []
    models.value = []
  })

  const sortedChats = computed(() => [...chats.value].sort((first,second) => second.updatedAt.localeCompare(first.updatedAt)))

  async function loadIndex() {
    const account = accountGeneration
    const current = ++indexRequest
    loading.value = true
    try {
      const [found, groupList] = await Promise.all([
        api<AgentChat[]>('/agent/chats'),
        api<AgentGroup[]>('/agent/groups'),
      ])
      if (account !== accountGeneration || current !== indexRequest) return
      chats.value = found
      groups.value = groupList
    } finally {
      if (account === accountGeneration && current === indexRequest) loading.value = false
    }
  }
  async function loadModels() {
    const account = accountGeneration
    const request = ++modelRequest
    const result = await api<{items: { id:string; name:string; provider:string; label?:string; vision?:boolean }[]}>('/agent/models')
    if (account !== accountGeneration || request !== modelRequest) return
    models.value = result.items.map(model => ({
      id:model.id, label:model.label || model.provider+' · '+model.name, vision:model.vision,
    }))
  }

  function updateIndex(chat: AgentChat) {
    const index = chats.value.findIndex(item => item.id===chat.id)
    if (index>=0) chats.value[index] = chat
    else chats.value.push(chat)
  }
  async function create(changes: ChatChanges) {
    const chat = await api<AgentChat>('/agent/chats', { method:'POST', body:changes })
    updateIndex(chat)
    return chat
  }
  async function update(id: string, changes: ChatChanges) {
    const chat = await api<AgentChat>(chatUrl(id), { method:'PATCH', body:changes })
    updateIndex(chat)
    return chat
  }
  async function removeChat(id: string) {
    await api(chatUrl(id), { method:'DELETE' })
    chats.value = chats.value.filter(chat => chat.id!==id)
  }
  async function saveGroup(name: string, id?: string) {
    const group = await api<AgentGroup>('/agent/groups' + (id ? '/' + id : ''), {
      method:id ? 'PATCH' : 'POST', body:{name},
    })
    groups.value = [...groups.value.filter(item => item.id!==group.id),group].sort((first,second)=>first.name.localeCompare(second.name,'zh'))
    return group
  }
  async function removeGroup(id: string) {
    await api('/agent/groups/' + id, { method:'DELETE' })
    groups.value = groups.value.filter(group => group.id!==id)
    chats.value = chats.value.map(chat => chat.groupId===id ? {...chat,groupId:null} : chat)
  }

  return { chats:sortedChats, groups, loading, models, loadIndex, loadModels,
    updateIndex, create, update, removeChat, saveGroup, removeGroup }
})
