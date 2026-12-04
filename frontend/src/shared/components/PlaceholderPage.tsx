interface PlaceholderPageProps {
  title: string
  milestone: string
  description: string
}

export function PlaceholderPage({ title, milestone, description }: PlaceholderPageProps) {
  return (
    <div className="rounded-xl border border-slate-200 bg-white p-8">
      <div className="inline-flex items-center rounded-full bg-slate-100 px-3 py-1 text-xs font-medium text-slate-600 mb-3">
        规划阶段：{milestone}
      </div>
      <h1 className="text-xl font-bold text-slate-900">{title}</h1>
      <p className="text-sm text-slate-600 mt-2">{description}</p>
    </div>
  )
}
