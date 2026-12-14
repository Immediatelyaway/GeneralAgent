export const strengthOptions = [
  { value:'FAST', name:'极速' }, { value:'BALANCED',name:'均衡' }, { value:'PRECISE',name:'精细' },
] as const

export function defaultAgentStrength(values: Record<string, unknown>) {
  return strengthOptions.find(item=>item.value===values.agentStrength)?.value ?? 'BALANCED'
}
