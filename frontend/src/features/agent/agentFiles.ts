import { apiPath } from '../../api/http'
import { chatUrl, type ChatAttachment } from './agentChat'

const textExtensions = /\.(txt|md|markdown|json|jsonl|csv|tsv|srt|vtt|log|ya?ml|xml|html|css|[cm]?[jt]sx?|py|sql|ini|toml)$/i
const maxFileBytes = 4 * 1024 * 1024
const maxAttachmentBytes = 12 * 1024 * 1024
export const maxAgentFiles = 200
export type AgentFile = File
export const isTextFile = (file: File) => file.type.startsWith('text/') || textExtensions.test(file.name)

export function collectAgentFiles(current: AgentFile[], selected: AgentFile[]) {
  const files = [...current]
  const errors = new Set<string>()
  let total = current.reduce((sum,file)=>sum+file.size,0)
  for (const file of selected) {
    if (files.length>=maxAgentFiles) {
      errors.add('每条消息最多添加 200 个文件。')
      break
    }
    if (!file.size || file.name.length>240 || /[\\/\p{Cc}]/u.test(file.name)) {
      errors.add('已跳过空文件或文件名无效的附件。')
      continue
    }
    if (!isTextFile(file) && !/\.(png|jpg|jpeg|gif|webp|pdf|docx)$/i.test(file.name)) {
      errors.add('只支持文本、图片、PDF 或 DOCX。')
      continue
    }
    const size = file.size
    if (size>maxFileBytes || total+size>maxAttachmentBytes) {
      errors.add('附件每个最多 4 MiB，合计最多 12 MiB。')
      continue
    }
    files.push(file)
    total+=size
  }
  const skipped=selected.length-(files.length-current.length)
  return {files,error:skipped ? skipped+' 个文件未添加。'+[...errors].join('') : ''}
}

function base64(file: File) {
  return new Promise<string>((resolve,reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result).split(',',2)[1])
    reader.onerror = () => reject(reader.error)
    reader.readAsDataURL(file)
  })
}

async function pack(file: AgentFile):Promise<ChatAttachment> {
  const metadata = {name:file.name, size:file.size}
  if (/\.pdf$/i.test(file.name)) {
    const { openAttachmentPdf, normalizePdfText }=await import('./pdfText')
    const job=openAttachmentPdf(new Uint8Array(await file.arrayBuffer()))
    try {
      const pdf=await job.promise
      if (pdf.numPages>800) throw new Error('PDF 超过 800 页，请拆分后添加。')
      const pages:string[]=[]
      let size=0, readable=false
      for(let i=1;i<=pdf.numPages;i++) {
        const page=await pdf.getPage(i)
        try {
          const items=await page.getTextContent()
          const body=items.items.map(item=>'str' in item ? normalizePdfText(item.str)+(item.hasEOL?'\n':'') : '').join('').trim()
          if(body) readable=true
          const text='第 '+i+' 页\n'+(body || '（本页未提取到文字）')+'\n\n'
          size+=new Blob([text]).size
          if(size>maxFileBytes) throw new Error('提取的 PDF 文字超过 4 MiB，请拆分文件。')
          pages.push(text)
        } finally { page.cleanup() }
      }
      if(!readable) throw new Error('「'+file.name+'」没有文字层，请先进行文字识别。')
      return {name:file.name.slice(0,235)+'.txt',kind:'TEXT',size,content:pages.join('')}
    } finally { await job.destroy() }
  }
  if (isTextFile(file)) return { ...metadata, kind:'TEXT', content:await file.text() }
  return { ...metadata, kind:'FILE', content:await base64(file) }
}

export async function packAgentFiles(files: AgentFile[]) {
  const attachments: ChatAttachment[]=[]
  let total=0
  // Decode PDFs sequentially to keep the mobile webview within its memory budget.
  for (const file of files) {
    const item=await pack(file)
    total+=item.size || 0
    if(total>maxAttachmentBytes) throw new Error('附件内容超过 12 MiB，请分批发送。')
    attachments.push(item)
  }
  return attachments
}

export function messageFileUrl(chat: string, message: string, path: string) {
  return apiPath(chatUrl(chat) + '/messages/' + message + '/' + path)
}
