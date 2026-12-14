import { defineStore } from 'pinia'
import { ref } from 'vue'
import { api } from '../api/http'

export const useSession=defineStore('agent-session',()=>{
  const user=ref<{id:string;codexAvailable?:boolean}>()
  const preferences=ref<{preferences:Record<string,unknown>}>({preferences:{}})
  async function load(){
    const result=await api<{id:string;codexAvailable?:boolean;preferences:Record<string,unknown>}>('/agent/session')
    user.value={id:result.id,codexAvailable:result.codexAvailable}
    preferences.value={preferences:result.preferences}
  }
  async function save(patch:{preferences:Record<string,unknown>}){
    await api('/agent/session',{method:'PATCH',body:patch.preferences})
    Object.assign(preferences.value.preferences,patch.preferences)
  }
  return {user,preferences,load,save}
})
