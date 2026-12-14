export interface TaskEvent {
  sequence: number
  type: string
  payload?: Record<string, unknown>
}
