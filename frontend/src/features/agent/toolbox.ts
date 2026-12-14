export interface CatalogTool {
  name:string
  label:string
  category?:string
  description?:string
  example?:string
  readOnly:boolean
  acceptsInput?:boolean
}

const recipes=[
  {label:'汇总 CSV 金额', example:'/column 金额 @file |> /stats', description:'提取附件中的「金额」列，计算合计、均值和中位数。'},
  {label:'CSV 导出文档', example:'/table @file |> /export', description:'将 CSV 转为 Markdown 表格，生成可下载的文档。'},
  {label:'清理并排序名单', example:'/clean @file |> /unique |> /sort', description:'删除空行、去重并排序。'},
  {label:'整理链接清单', example:'/links @file |> /write 链接.txt', description:'从附件提取链接，去重后保存到工作目录。'},
  {label:'汇总并保存笔记', example:'/stats 25, 38, 12 |> /note 本周统计', description:'统计数字列表，将结果另存为笔记。'},
  {label:'分析高频项', example:'/column 类别 @file |> /frequency', description:'统计 CSV 附件中「类别」列的高频项。'},
]

export function catalog(tools:CatalogTool[]):CatalogTool[] {
  const items=[...tools]
  for (const recipe of recipes) {
    const steps=recipe.example.split(' |> ').map(step=>tools.find(t=>t.name===step.slice(1).split(' ')[0]))
    if (steps.every((t,i)=>t && (i===0 || t.acceptsInput) && (i===steps.length-1 || t.readOnly))) {
      items.push({...recipe,name:'flow',category:'组合流程',readOnly:steps.every(t=>t?.readOnly)})
    }
  }
  return items
}

export function filterTools(tools:CatalogTool[],query:string,category:string) {
  const term=query.trim().replace(/^\//,'').toLowerCase()
  return tools.filter(tool=>(!category || (tool.category || '扩展')===category) &&
    [tool.name,tool.label,tool.description,tool.category,tool.example].join(' ').toLowerCase().includes(term))
}
