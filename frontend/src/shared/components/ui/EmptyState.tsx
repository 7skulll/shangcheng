import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'

interface EmptyStateProps {
  icon: ReactNode
  title: string
  description?: string
  actionLabel?: string
  actionTo?: string
  actionNode?: ReactNode
}

export function EmptyState({
  icon,
  title,
  description,
  actionLabel,
  actionTo,
  actionNode,
}: EmptyStateProps) {
  return (
    <div className="rounded-3xl border border-border-warm bg-surface px-6 py-14 text-center shadow-card">
      <div className="w-14 h-14 mx-auto rounded-2xl bg-brand-soft text-brand flex items-center justify-center mb-4">
        {icon}
      </div>
      <h3 className="text-base font-semibold text-ink">{title}</h3>
      {description && (
        <p className="text-sm text-ink-secondary mt-1.5 max-w-md mx-auto leading-relaxed">{description}</p>
      )}
      {actionNode ? (
        <div className="mt-5">{actionNode}</div>
      ) : (
        actionLabel &&
        actionTo && (
          <div className="mt-5">
            <Link
              to={actionTo}
              className="inline-flex items-center justify-center rounded-full bg-brand hover:bg-brand-hover px-5 py-2.5 text-sm font-semibold text-white shadow-xs"
            >
              {actionLabel}
            </Link>
          </div>
        )
      )}
    </div>
  )
}
