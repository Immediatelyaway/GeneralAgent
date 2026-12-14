import {createApp} from 'vue'
import {createPinia} from 'pinia'
import {createRouter,createWebHistory,createWebHashHistory} from 'vue-router'
import './styles/index.css'
import './styles/touch.css'
import App from './App.vue'
import {AgentPage,AgentSettings} from './index'
const router=createRouter({history:location.pathname==='/index.html' ? createWebHashHistory() : createWebHistory(import.meta.env.BASE_URL),routes:[
  {path:'/agent/:chatId?',component:AgentPage},
  {path:'/embed',component:AgentPage,props:{embedded:true}},
  {path:'/settings/ai',component:AgentSettings},
  {path:'/:pathMatch(.*)*',redirect:'/agent'},
]})
createApp(App).use(createPinia()).use(router).mount('#app')
