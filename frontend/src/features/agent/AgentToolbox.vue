<script setup lang="ts">
import { computed,ref,watch } from 'vue'
import { Calculator,Clock3,Database,Folder,NotebookPen,Search,Type,Workflow,Wrench } from 'lucide-vue-next'
import UiDialog from '../../components/UiDialog.vue'
import { catalog,filterTools,type CatalogTool } from './toolbox'
const props=defineProps<{tools:CatalogTool[]; draft:string}>()
const emit=defineEmits<{insert:[tool:CatalogTool]}>()
const open=defineModel<boolean>({required:true})
const search=ref(''), category=ref('')
const entries=computed(()=>catalog(props.tools))
const categories=computed(()=>[...new Set(entries.value.map(t=>t.category || '扩展'))].sort((a,b)=>
  a==='组合流程'?-1:b==='组合流程'?1:a.localeCompare(b,'zh')))
const icons:Record<string,typeof Wrench>={'组合流程':Workflow,'计算':Calculator,'日期时间':Clock3,'数据':Database,'文本':Type,'个人助理':NotebookPen,'工作目录':Folder}
const matches=computed(()=>filterTools(entries.value,search.value,category.value))
watch(open,value=>{
  if(value) {
    category.value=''
    search.value=/^\/\w*$/.test(props.draft)?props.draft.slice(1):''
  }
})
function choose(tool:CatalogTool){
  open.value=false
  emit('insert',tool)
}
</script>
<template>
  <UiDialog v-model="open" wide title="工具箱" description="选择工具将命令填入输入框，编辑后再发送。写入前会请你确认。">
    <template #header>
      <label class="tool-search">
        <Search :size="17" aria-hidden="true"/>
        <input type="search" v-model="search" aria-label="搜索工具" placeholder="按任务、命令或示例搜索" @keydown.enter.prevent="matches.length===1 && choose(matches[0])"/>
      </label>
      <div class="tool-filters">
        <button type="button" v-for="item in ['',...categories]" :key="item" :aria-pressed="category===item" @click="category=item">{{item || '全部'}}</button>
      </div>
    </template>
    <div class="tool-list" :key="category+search">
      <button v-for="item in matches" type="button" :key="item.name+item.label" @click="choose(item)">
        <component :is="icons[item.category || ''] || Wrench" :size="18" aria-hidden="true"/>
        <span>
          <strong>{{item.label}}</strong> <code>/{{item.name}}</code>
          <small>{{ item.description || item.category || '扩展工具' }}</small>
          <code v-if="item.example" class="example">/{{item.name}} {{item.example}}</code>
        </span>
        <small :class="{write:!item.readOnly}">{{item.readOnly?'只读':'需确认'}}</small>
      </button>
      <p v-if="!matches.length" class="muted">没有匹配的工具，请更换关键词或分类。</p>
    </div>
    <template #footer><span class="tool-tip">@file 读取单个附件 · @last 引用上一条回答 · |> 串联步骤</span></template>
  </UiDialog>
</template>
<style scoped>
.tool-search{display:flex;align-items:center;gap:8px;border:1px solid var(--border);border-radius:10px;padding:0 10px;color:var(--muted)}
.tool-search:focus-within{border-color:var(--accent-fill)}
.tool-search input[type=search]:enabled{border:0;outline:none;box-shadow:none;padding:8px 0;flex:1;min-width:0;background:none;color:var(--text)}
.tool-filters{display:flex;gap:4px;flex-wrap:wrap;margin:12px 0 4px}
.tool-filters button{padding:5px 9px;font-size:.8rem;border-radius:8px;color:var(--muted)}
.tool-filters button:hover,.tool-list button:hover{background:var(--hover)}
.tool-filters button[aria-pressed=true]{color:var(--on-accent);background:var(--accent-fill)}
.tool-tip{color:var(--muted);font-size:.8rem;margin-right:auto}
.tool-list{height:min(44dvh,460px);overflow:auto;overscroll-behavior:contain}
.tool-list button{display:grid;grid-template-columns:20px 1fr auto;align-items:start;gap:10px;width:100%;padding:12px 10px;text-align:left;border-radius:10px}
.tool-list button>span{min-width:0;overflow-wrap:anywhere;font-size:.92rem}
.tool-list svg{color:var(--muted);margin-top:3px}
.tool-list small{display:block;color:var(--muted);font-size:.8rem;line-height:1.55}
.tool-list code{color:var(--muted);font-size:.78rem}
.tool-list .example{display:block;white-space:pre-line;color:var(--text);background:var(--soft);padding:4px 7px;border-radius:5px;margin-top:5px}
.tool-list .write{color:var(--accent-ink);font-weight:600}
</style>
