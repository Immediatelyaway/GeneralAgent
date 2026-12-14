export const strengthOptions = [
  { value:'FAST', name:'极速' },
  { value:'LIGHT', name:'轻量' },
  { value:'BALANCED', name:'均衡' },
  { value:'PRECISE', name:'精细' },
  { value:'DEEP', name:'深入' },
] as const

export function defaultAgentStrength(values: Record<string, unknown>) {
  return strengthOptions.find(item=>item.value===values.agentStrength)?.value ?? 'BALANCED'
}
