<script setup lang="ts">
import { ref,onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { PopoverContent,PopoverPortal,PopoverRoot,PopoverTrigger } from 'reka-ui'
import { ChevronsUpDown,MessageSquare,PanelLeft,Settings,UserRound,X } from 'lucide-vue-next'
import { AgentSidebar,useAgentSession,useNotices } from './index'
const route = useRoute()
const session=useAgentSession(), notices=useNotices()
const drawer=ref(false), account=ref(false), failed=ref(false)
function closeMenu(){ account.value=false; drawer.value=false }
onMounted(()=>session.load().catch(()=>failed.value=true))
</script>
<template>
  <p v-if="failed" role="alert">无法加载会话，请检查服务和登录状态后刷新。</p>
  <div v-else-if="session.user" class="kit" :class="{embedded:route.path==='/embed'}" @keydown.esc="closeMenu">
    <template v-if="route.path!=='/embed'">
      <button class="drawer-toggle" aria-label="聊天列表" :aria-expanded="drawer" @click="drawer=!drawer">
        <X v-if="drawer" :size="19"/><PanelLeft v-else :size="19"/>
      </button>
      <aside :class="{open:drawer}">
        <div class="chats"><AgentSidebar @navigate="closeMenu"/></div>
        <PopoverRoot v-model:open="account">
          <PopoverTrigger class="account" aria-label="用户菜单">
            <span class="avatar"><UserRound :size="18"/></span>用户 {{session.user.id}}<ChevronsUpDown :size="15"/>
          </PopoverTrigger>
          <PopoverPortal>
            <PopoverContent class="account-menu" side="top" align="start" :side-offset="6">
              <RouterLink to="/agent" @click="closeMenu"><MessageSquare :size="17"/>返回聊天</RouterLink>
              <RouterLink to="/settings/ai?view=provider" @click="closeMenu"><Settings :size="17"/>设置</RouterLink>
            </PopoverContent>
          </PopoverPortal>
        </PopoverRoot>
      </aside>
    </template>
    <main><RouterView /></main>
    <div class="alerts" role="status"><button v-for="msg in notices.items" :key="msg.id" @click="notices.close(msg.id)">{{msg.text}}</button></div>
  </div>
</template>
<style scoped>
.kit{height:100dvh;display:grid;grid-template:minmax(0,1fr)/260px minmax(0,1fr)}
aside,main,.chats{min-width:0;min-height:0;overflow:auto}
aside{display:flex;flex-direction:column;padding:14px 10px 10px;background:var(--sidebar);border-inline-end:1px solid var(--border)}
.chats{flex:1;padding:0 4px}
.account,.account-menu a{display:flex;align-items:center;gap:10px;padding:8px;border-radius:10px;font-size:.9rem}
.account{margin-top:8px}
.account>svg{margin-left:auto;color:var(--muted)}
.avatar{display:grid;place-items:center;width:32px;height:32px;background:var(--accent-fill);color:var(--on-accent);border-radius:50%}
:global(.account-menu){z-index:80;width:222px;padding:6px;background:var(--surface);border-radius:14px;box-shadow:var(--shadow);border:1px solid var(--border)}
.account:hover,.account[data-state=open],.account-menu a:hover{background:var(--hover)}
.drawer-toggle{display:none}
.alerts{position:fixed;bottom:24px;right:22px;display:grid;z-index:1000}
.alerts button{background:var(--surface);box-shadow:var(--shadow);padding:14px;border-radius:9px}
@media(max-width:760px){
  .kit{grid-template-columns:minmax(0,1fr)}
  .kit:not(.embedded) main{padding-top:42px}
  .drawer-toggle{display:grid;place-items:center;position:fixed;top:4px;left:8px;width:36px;height:36px;z-index:31}
  aside{display:none}
  aside.open{display:flex;position:fixed;inset:0;z-index:30;padding-top:46px;padding-bottom:max(10px,env(safe-area-inset-bottom))}
  aside.open+main{visibility:hidden}
}
.kit.embedded{grid-template:minmax(0,1fr)/minmax(0,1fr)}
</style>
