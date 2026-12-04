const STATUS_META: Record<string, { label: string; className: string }> = {
  PENDING_PAYMENT: { label: '待支付', className: 'bg-amber-50 text-amber-700 border-amber-200' },
  PAID: { label: '已支付', className: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  SHIPPED: { label: '已发货', className: 'bg-sky-50 text-sky-700 border-sky-200' },
  COMPLETED: { label: '已完成', className: 'bg-indigo-50 text-indigo-700 border-indigo-200' },
  CLOSED: { label: '已关闭', className: 'bg-slate-100 text-slate-600 border-slate-200' },
  PENDING: { label: '支付中', className: 'bg-amber-50 text-amber-700 border-amber-200' },
  VERIFYING: { label: '待核实', className: 'bg-orange-50 text-orange-700 border-orange-200' },
  SUCCEEDED: { label: '支付成功', className: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  FAILED: { label: '支付失败', className: 'bg-rose-50 text-rose-700 border-rose-200' },
  NONE: { label: '无退款', className: 'bg-slate-50 text-slate-500 border-slate-200' },
  REFUND_PENDING: { label: '待退款', className: 'bg-amber-50 text-amber-700 border-amber-200' },
  REFUNDED: { label: '已退款', className: 'bg-purple-50 text-purple-700 border-purple-200' },
  REQUESTED: { label: '待审核', className: 'bg-amber-50 text-amber-700 border-amber-200' },
  RETURN_PENDING: { label: '待寄回/验收', className: 'bg-sky-50 text-sky-700 border-sky-200' },
  REJECTED: { label: '已拒绝', className: 'bg-rose-50 text-rose-700 border-rose-200' },
  UNUSED: { label: '可使用', className: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  AVAILABLE: { label: '可使用', className: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  LOCKED: { label: '已锁定', className: 'bg-amber-50 text-amber-700 border-amber-200' },
  USED: { label: '已使用', className: 'bg-slate-100 text-slate-500 border-slate-200' },
  EXPIRED: { label: '已过期', className: 'bg-slate-100 text-slate-400 border-slate-200' },
}

export function StatusBadge({ status }: { status: string | null | undefined }) {
  if (!status) return null
  const meta = STATUS_META[status] ?? {
    label: status,
    className: 'bg-slate-100 text-slate-700 border-slate-200',
  }
  return (
    <span className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium ${meta.className}`}>
      {meta.label}
    </span>
  )
}
