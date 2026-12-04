export function formatFen(fen: number | null | undefined, currency = 'CNY'): string {
  const safe = typeof fen === 'number' && Number.isFinite(fen) ? fen : 0
  const prefix = currency === 'CNY' ? '¥' : `${currency} `
  return `${prefix}${(safe / 100).toFixed(2)}`
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  })
}

export function generateIdempotencyKey(prefix = 'web'): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `${prefix}-${crypto.randomUUID()}`
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}
