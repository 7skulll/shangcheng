import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react'
import { Link } from 'react-router-dom'
import { useToastStore } from '../../store/toastStore'

export function ToastViewport() {
  const items = useToastStore((s) => s.items)
  const dismiss = useToastStore((s) => s.dismiss)

  if (items.length === 0) return null

  return (
    <div
      aria-live="polite"
      className="fixed bottom-5 right-5 z-50 flex flex-col gap-2.5 max-w-sm w-[calc(100vw-2.5rem)] pointer-events-none"
    >
      {items.map((item) => {
        const icon =
          item.kind === 'success' ? (
            <CheckCircle2 className="w-4 h-4 text-emerald-600 shrink-0 mt-0.5" />
          ) : item.kind === 'error' ? (
            <AlertCircle className="w-4 h-4 text-rose-600 shrink-0 mt-0.5" />
          ) : (
            <Info className="w-4 h-4 text-brand shrink-0 mt-0.5" />
          )

        const ring =
          item.kind === 'success'
            ? 'border-emerald-200/80'
            : item.kind === 'error'
              ? 'border-rose-200/80'
              : 'border-brand-border'

        return (
          <div
            key={item.id}
            className={`pointer-events-auto animate-toast-in rounded-2xl border bg-surface/95 backdrop-blur-md px-4 py-3 shadow-float flex items-start gap-3 ${ring}`}
          >
            {icon}
            <div className="flex-1 min-w-0 text-sm text-ink">
              <div className="leading-snug">{item.title}</div>
              {item.actionLabel && item.actionTo && (
                <Link
                  to={item.actionTo}
                  onClick={() => dismiss(item.id)}
                  className="inline-block mt-1 text-xs font-semibold text-brand hover:text-brand-hover underline underline-offset-2"
                >
                  {item.actionLabel}
                </Link>
              )}
            </div>
            <button
              type="button"
              onClick={() => dismiss(item.id)}
              className="text-ink-muted hover:text-ink p-0.5 rounded-md cursor-pointer"
              aria-label="关闭提示"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        )
      })}
    </div>
  )
}
