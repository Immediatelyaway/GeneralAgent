export function fileSize(value = 0) {
  const unit = ['B', 'KB', 'MB', 'GB', 'TB']
  const index = value ? Math.min(unit.length - 1, Math.floor(Math.log(value) / Math.log(1024))) : 0
  return `${Number((value / 1024 ** index).toFixed(index ? 1 : 0))} ${unit[index]}`
}
