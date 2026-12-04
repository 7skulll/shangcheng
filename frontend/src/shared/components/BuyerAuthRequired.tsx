import { LogIn, ShoppingBag, UserPlus } from 'lucide-react'
import { Link, useLocation } from 'react-router-dom'

export function BuyerAuthRequired({ title = '请先登录您的尚城账号' }: { title?: string }) {
  const location = useLocation()

  return (
    <div className="max-w-lg mx-auto my-10 rounded-3xl border border-border-warm bg-surface p-8 text-center shadow-card">
      <div className="w-14 h-14 mx-auto rounded-2xl bg-brand-soft text-brand flex items-center justify-center mb-4">
        <ShoppingBag className="w-6 h-6" />
      </div>
      <h2 className="text-lg font-bold text-ink">{title}</h2>
      <p className="text-sm text-ink-secondary mt-2 leading-relaxed">
        登录后即可同步购物车、领取满减优惠券、管理收货地址并追踪全部订单与积分。
      </p>
      <div className="mt-6 flex flex-wrap items-center justify-center gap-3">
        <Link
          to="/login"
          state={{ from: location.pathname }}
          className="inline-flex items-center gap-2 rounded-full bg-brand hover:bg-brand-hover px-6 py-2.5 text-sm font-semibold text-white shadow-xs"
        >
          <LogIn className="w-4 h-4" />
          立即登录
        </Link>
        <Link
          to="/register"
          state={{ from: location.pathname }}
          className="inline-flex items-center gap-2 rounded-full border border-border-warm bg-surface hover:bg-surface-muted px-6 py-2.5 text-sm font-semibold text-ink"
        >
          <UserPlus className="w-4 h-4" />
          免费注册
        </Link>
      </div>
    </div>
  )
}
