const STATUS_META: Record<string, { label: string; className: string; dot: string }> = {
  PENDING_PAYMENT: {
    label: '待支付',
    className: 'bg-amber-50 text-amber-800 border-amber-200/80',
    dot: 'bg-amber-500',
  },
  PAID: {
    label: '已支付',
    className: 'bg-emerald-50 text-emerald-800 border-emerald-200/80',
    dot: 'bg-emerald-500',
  },
  SHIPPED: {
    label: '已发货',
    className: 'bg-sky-50 text-sky-800 border-sky-200/80',
    dot: 'bg-sky-500',
  },
  COMPLETED: {
    label: '已完成',
    className: 'bg-stone-100 text-stone-700 border-stone-200/80',
    dot: 'bg-emerald-600',
  },
  CLOSED: {
    label: '已关闭',
    className: 'bg-stone-100 text-stone-500 border-stone-200/80',
    dot: 'bg-stone-400',
  },
  PENDING: {
    label: '支付中',
    className: 'bg-amber-50 text-amber-800 border-amber-200/80',
    dot: 'bg-amber-500',
  },
  VERIFYING: {
    label: '待核实',
    className: 'bg-orange-50 text-orange-800 border-orange-200/80',
    dot: 'bg-orange-500',
  },
  SUCCEEDED: {
    label: '支付成功',
    className: 'bg-emerald-50 text-emerald-800 border-emerald-200/80',
    dot: 'bg-emerald-500',
  },
  FAILED: {
    label: '支付失败',
    className: 'bg-rose-50 text-rose-800 border-rose-200/80',
    dot: 'bg-rose-500',
  },
  NONE: {
    label: '无退款',
    className: 'bg-stone-50 text-stone-500 border-stone-200/80',
    dot: 'bg-stone-300',
  },
  REFUND_PENDING: {
    label: '待退款',
    className: 'bg-amber-50 text-amber-800 border-amber-200/80',
    dot: 'bg-amber-500',
  },
  REFUNDED: {
    label: '已退款',
    className: 'bg-purple-50 text-purple-800 border-purple-200/80',
    dot: 'bg-purple-500',
  },
  REQUESTED: {
    label: '待审核',
    className: 'bg-amber-50 text-amber-800 border-amber-200/80',
    dot: 'bg-amber-500',
  },
  RETURN_PENDING: {
    label: '待寄回/验收',
    className: 'bg-sky-50 text-sky-800 border-sky-200/80',
    dot: 'bg-sky-500',
  },
  REJECTED: {
    label: '已拒绝',
    className: 'bg-rose-50 text-rose-800 border-rose-200/80',
    dot: 'bg-rose-500',
  },
  UNUSED: {
    label: '可使用',
    className: 'bg-emerald-50 text-emerald-800 border-emerald-200/80',
    dot: 'bg-emerald-500',
  },
  AVAILABLE: {
    label: '可使用',
    className: 'bg-emerald-50 text-emerald-800 border-emerald-200/80',
    dot: 'bg-emerald-500',
  },
  LOCKED: {
    label: '已锁定',
    className: 'bg-amber-50 text-amber-800 border-amber-200/80',
    dot: 'bg-amber-500',
  },
  USED: {
    label: '已使用',
    className: 'bg-stone-100 text-stone-500 border-stone-200/80',
    dot: 'bg-stone-400',
  },
  EXPIRED: {
    label: '已过期',
    className: 'bg-stone-100 text-stone-400 border-stone-200/80',
    dot: 'bg-stone-300',
  },
  ON_SALE: {
    label: '在售',
    className: 'bg-emerald-50 text-emerald-800 border-emerald-200/80',
    dot: 'bg-emerald-500',
  },
  DRAFT: {
    label: '草稿',
    className: 'bg-stone-100 text-stone-600 border-stone-200/80',
    dot: 'bg-stone-400',
  },
  OFF_SALE: {
    label: '已下架',
    className: 'bg-rose-50 text-rose-700 border-rose-200/80',
    dot: 'bg-rose-400',
  },
}

export function StatusBadge({ status }: { status: string | null | undefined }) {
  if (!status) return null
  const meta = STATUS_META[status] ?? {
    label: status,
    className: 'bg-stone-100 text-stone-700 border-stone-200/80',
    dot: 'bg-stone-400',
  }
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-medium whitespace-nowrap ${meta.className}`}
    >
      <span className={`w-1.5 h-1.5 rounded-full ${meta.dot}`} />
      {meta.label}
    </span>
  )
}
