import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  Coins,
  MapPin,
  Menu,
  Package,
  RotateCcw,
  ShoppingBag,
  ShoppingCart,
  Store,
  Ticket,
  X,
} from 'lucide-react'
import { Link, NavLink, Outlet } from 'react-router-dom'
import { cartApi } from '../../shared/api/endpoints'
import { ToastViewport } from '../../shared/components/ui/ToastViewport'
import { useAuthStore } from '../../shared/store/authStore'
import { DemoRoleBar } from './DemoRoleBar'

const navItems = [
  { to: '/shop', label: '精选首页', icon: Store, end: true },
  { to: '/shop/coupons', label: '领券中心', icon: Ticket },
  { to: '/shop/orders', label: '我的订单', icon: Package },
  { to: '/shop/aftersales', label: '售后', icon: RotateCcw },
  { to: '/shop/addresses', label: '地址簿', icon: MapPin },
  { to: '/shop/points', label: '积分', icon: Coins },
]

export function StoreLayout() {
  const session = useAuthStore((s) => s.session)
  const [mobileOpen, setMobileOpen] = useState(false)

  const cartQuery = useQuery({
    queryKey: ['cart'],
    queryFn: () => cartApi.getCart(),
    enabled: Boolean(session),
    staleTime: 15_000,
  })

  const cartCount = (cartQuery.data?.items ?? []).reduce((sum, item) => sum + item.quantity, 0)

  return (
    <div className="min-h-screen flex flex-col bg-canvas text-ink">
      <DemoRoleBar />

      <header className="sticky top-0 z-30 bg-surface/85 backdrop-blur-md border-b border-border-warm">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 h-16 flex items-center justify-between gap-4">
          <Link to="/shop" className="flex items-center gap-2.5 group shrink-0">
            <div className="w-9 h-9 rounded-xl bg-brand text-white flex items-center justify-center shadow-xs group-hover:bg-brand-hover transition">
              <ShoppingBag className="w-4.5 h-4.5" strokeWidth={2.2} />
            </div>
            <div className="leading-tight">
              <div className="text-base font-bold tracking-tight text-ink">尚城精选</div>
              <div className="text-[10px] tracking-[0.18em] text-ink-muted uppercase">Shangcheng</div>
            </div>
          </Link>

          {/* Desktop Navigation */}
          <nav className="hidden lg:flex items-center gap-1">
            {navItems.map(({ to, label, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                className={({ isActive }) =>
                  `inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-sm font-medium whitespace-nowrap ${
                    isActive
                      ? 'bg-brand-soft text-brand-strong'
                      : 'text-ink-secondary hover:bg-surface-muted hover:text-ink'
                  }`
                }
              >
                <Icon className="w-4 h-4" />
                {label}
              </NavLink>
            ))}
          </nav>

          {/* Right Cart CTA + Mobile Menu Button */}
          <div className="flex items-center gap-2">
            <NavLink
              to="/shop/cart"
              className={({ isActive }) =>
                `relative inline-flex items-center gap-2 rounded-full px-4 py-2 text-sm font-semibold border ${
                  isActive
                    ? 'bg-brand text-white border-brand shadow-xs'
                    : 'bg-surface hover:bg-brand-soft text-ink border-border-warm hover:border-brand-border hover:text-brand-strong'
                }`
              }
            >
              <ShoppingCart className="w-4 h-4" />
              <span>购物车</span>
              {cartCount > 0 && (
                <span className="inline-flex items-center justify-center min-w-5 h-5 px-1.5 rounded-full bg-brand-strong text-white text-[11px] font-bold tabular-nums">
                  {cartCount > 99 ? '99+' : cartCount}
                </span>
              )}
            </NavLink>

            <button
              type="button"
              onClick={() => setMobileOpen((v) => !v)}
              className="lg:hidden p-2 rounded-xl border border-border-warm bg-surface text-ink-secondary hover:text-ink cursor-pointer"
              aria-label="切换导航菜单"
            >
              {mobileOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
            </button>
          </div>
        </div>

        {/* Mobile Drawer */}
        {mobileOpen && (
          <div className="lg:hidden border-t border-border-subtle bg-surface px-4 py-3 space-y-1 shadow-card">
            {navItems.map(({ to, label, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                onClick={() => setMobileOpen(false)}
                className={({ isActive }) =>
                  `flex items-center gap-2.5 px-3.5 py-2.5 rounded-xl text-sm font-medium ${
                    isActive
                      ? 'bg-brand-soft text-brand-strong'
                      : 'text-ink-secondary hover:bg-surface-muted hover:text-ink'
                  }`
                }
              >
                <Icon className="w-4 h-4" />
                {label}
              </NavLink>
            ))}
          </div>
        )}
      </header>

      <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 py-7 sm:py-9 animate-fade-in-up">
        <Outlet />
      </main>

      <footer className="border-t border-border-warm bg-surface/60 mt-12">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 py-6 flex flex-wrap items-center justify-between gap-3 text-xs text-ink-muted">
          <div className="flex items-center gap-2">
            <span className="font-semibold text-ink-secondary">尚城精选</span>
            <span>·</span>
            <span>现代新零售交易演示系统</span>
          </div>
          <div className="flex items-center gap-4">
            <span>服务端实时核价与锁库</span>
            <span>·</span>
            <span>幂等下单与异步履约</span>
          </div>
        </div>
      </footer>

      <ToastViewport />
    </div>
  )
}
