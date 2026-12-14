import { BookOpenText, FileText, Pencil } from 'lucide-vue-next'

export const quickActions = [
  {title:'总结附件',icon:FileText,prompt:'请提取这份附件的主要观点。',pickFile:true},
  {title:'改写文字',icon:Pencil,prompt:'请帮我润色下面的文字：'},
  {title:'解释概念',icon:BookOpenText,prompt:'请用一个例子解释：'},
  {title:'生成文档',icon:FileText,prompt:'/doc 请根据以下要点写一份文档：'},
]
