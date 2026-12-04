import { UserCircle2 } from 'lucide-react'

export function BuyerAuthRequired({ title = '请先登录买家身份' }: { title?: string }) {
  return (
    <div className="rounded-xl border border-sky-200 bg-sky-50 p-6 flex items-start gap-3">
      <UserCircle2 className="w-5 h-5 text-sky-600 shrink-0 mt-0.5" />
      <div>
        <h2 className="font-semibold text-sky-950">{title}</h2>
        <p className="text-sm text-sky-800 mt-1">
          请点击页面顶部的「切换买家 (buyer_demo)」按钮一键获取演示令牌，即可继续操作。
        </p>
      </div>
    </div>
  )
}
