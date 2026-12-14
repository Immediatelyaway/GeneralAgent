<script setup lang="ts">
import {computed} from 'vue'
import {Circle, CircleCheck, CircleDot} from 'lucide-vue-next'
import type {PlanStep} from './agentChat'

const props=defineProps<{plan:PlanStep[]}>()
const completed=computed(()=>props.plan.filter(p=>p.status==='completed').length)
const status={pending:'待执行',in_progress:'当前步骤',completed:'已完成'}
</script>

<template>
  <section v-if="plan.length>1" class="task-plan" aria-label="执行计划">
    <div class="plan-heading">
      <strong>执行计划</strong>
      <progress :value="completed" :max="plan.length" aria-label="已完成步骤"/>
      <span>{{ completed }} / {{ plan.length }}</span>
    </div>
    <ol>
      <li v-for="(item,i) in plan" :key="i" :class="item.status" :aria-current="item.status==='in_progress'?'step':undefined">
        <component :is="item.status==='completed'?CircleCheck:item.status==='in_progress'?CircleDot:Circle" :size="15" aria-hidden="true"/>
        <span>{{item.step}}</span>
        <small>{{status[item.status]}}</small>
      </li>
    </ol>
  </section>
</template>

<style scoped>
.task-plan{border:1px solid var(--border);padding:14px 16px;border-radius:14px;margin-top:16px;line-height:1.5;font-size:.88rem}
.plan-heading,li{display:flex;align-items:center;gap:10px}
.plan-heading strong{font-weight:600}
.plan-heading span,li{color:var(--muted)}
progress{accent-color:var(--accent-fill);width:60px;min-width:0;flex:1;height:6px}
ol{padding:0;margin:10px 0 0;list-style:none}
li{position:relative;align-items:start;padding:5px 0}
li:not(:last-child)::after{content:"";position:absolute;top:24px;bottom:-5px;left:7px;border-left:1px solid var(--border)}
li.in_progress{color:var(--text);font-weight:600}
li span{min-width:0;overflow-wrap:anywhere}
li small{margin-left:auto;white-space:nowrap;font-size:.76rem}
li svg{flex:none;margin-top:3px}
.completed svg{color:#218862}
.in_progress svg{color:var(--accent-ink)}
</style>
