export interface Chat {
  id: string
  title: string
  modelId: string | null
  groupId: string | null
  approval: 'CHANGES' | 'ASK' | 'AUTO'
  strength: 'FAST' | 'LIGHT' | 'BALANCED' | 'PRECISE' | 'DEEP'
  favorited: boolean
  busy: boolean
  updatedAt: string
}
export interface Message {
  id: string
  role: 'USER' | 'ASSISTANT' | 'TOOL'
  text: string
  details?: unknown
  createdAt: string
  attachments?: {name:string; size:number; kind:string}[]
}
export interface PlanStep {
  step: string
  status: 'pending' | 'in_progress' | 'completed'
}
export interface Conversation {
  chat: Chat
  messages: Message[]
  activeTaskId: string | null
  pending: null | {
    id: string
    title: string
    description: string
    kind: 'APPROVAL' | 'QUESTION'
    tool: string
    data?: {modelProposed?:boolean; planner?:'codex'|'model'; purpose?:string; step?:number; plan?:PlanStep[]; choices?:string[]}
    options: {value:string; label:string}[]
  }
}
export interface Attachment { name: string; kind: 'TEXT' | 'IMAGE' | 'FILE'; content: string }
export interface CatalogTool {
  name:string
  label:string
  readOnly:boolean
  category:string
  description:string
  example:string
  acceptsInput:boolean
}
export interface AgentClient {
  session(): Promise<{id:string; codexAvailable?:boolean; preferences:Record<string, unknown>}>
  tools(): Promise<CatalogTool[]>
  models(): Promise<{id:string; name:string; provider:string; vision:boolean}[]>
  listChats(query?: string): Promise<Chat[]>
  createChat(settings?: Partial<Omit<Chat,'id'|'updatedAt'|'busy'>>): Promise<Chat>
  chat(chatId: string, signal?: AbortSignal): Promise<Conversation>
  send(chatId: string, text: string, attachments?: Attachment[]): Promise<Conversation>
  codex(chatId:string, goal:string, attachments?:Attachment[]): Promise<Conversation>
  flow(chatId: string, steps: {name:string; argument?:string}[], attachments?:Attachment[]): Promise<Conversation>
  resolve(chatId: string, pendingId: string, decision: string): Promise<Conversation>
  cancel(taskId: string): Promise<Record<string, unknown>>
  eventsUrl(taskId: string): string
  wait(chatId: string, options?: {signal?:AbortSignal; timeoutMs?:number; intervalMs?:number}): Promise<Conversation>
}
export class AgentError extends Error {
  status: number
  code?: string
  requestId?: string
}
export function createAgentClient(options?: {baseUrl?:string; fetch?:typeof fetch}): AgentClient
