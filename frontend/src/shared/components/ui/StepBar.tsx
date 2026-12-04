import { Check } from 'lucide-react'

export interface StepItem {
  label: string
  hint?: string
}

interface StepBarProps {
  steps: StepItem[]
  /** 0-based active index; pass steps.length when all steps are completed */
  current: number
}

export function StepBar({ steps, current }: StepBarProps) {
  return (
    <ol className="flex items-center w-full">
      {steps.map((step, idx) => {
        const done = idx < current
        const active = idx === current
        const isLast = idx === steps.length - 1
        return (
          <li key={step.label} className={`flex items-center ${isLast ? 'shrink-0' : 'flex-1'}`}>
            <div className="flex items-center gap-2.5">
              <div
                className={`w-7 h-7 rounded-full flex items-center justify-center text-xs font-semibold shrink-0 transition ${
                  done
                    ? 'bg-emerald-600 text-white'
                    : active
                      ? 'bg-brand text-white ring-4 ring-brand/15'
                      : 'bg-surface-muted text-ink-muted border border-border-warm'
                }`}
              >
                {done ? <Check className="w-3.5 h-3.5" /> : idx + 1}
              </div>
              <div className="hidden sm:block">
                <div
                  className={`text-xs font-semibold leading-tight ${
                    active ? 'text-ink' : done ? 'text-emerald-700' : 'text-ink-muted'
                  }`}
                >
                  {step.label}
                </div>
                {step.hint && <div className="text-[11px] text-ink-muted mt-0.5">{step.hint}</div>}
              </div>
            </div>
            {!isLast && (
              <div
                className={`flex-1 h-0.5 mx-3 rounded-full transition ${
                  done ? 'bg-emerald-500' : 'bg-border-warm'
                }`}
              />
            )}
          </li>
        )
      })}
    </ol>
  )
}
