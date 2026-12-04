import { useEffect, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ChevronDown,
  Coins,
  LayoutDashboard,
  LogOut,
  MapPin,
  Menu,
  Package,
  RotateCcw,
  ShoppingBag,
  ShoppingCart,
  Store,
  Ticket,
  User,
  X,
} from 'lucide-react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { authApi, cartApi } from '../../shared/api/endpoints'
import { ToastViewport } from '../../shared/components/ui/ToastViewport'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'

const navItems = [
  { to: '/shop', label: '精选首页', icon: Store, end: true },
  { to: '/shop/coupons', label: '领券中心', icon: Ticket },
  { to: '/shop/orders', label: '我的订单', icon: Package },
  { to: '/shop/aftersales', label: '售后', icon: RotateCcw },
  { to: '/shop/addresses', label: '地址簿', icon: MapPin },
  { to: '/shop/points', label: '积分', icon: Coins },
]

export function StoreLayout() {
  const { session, clearSession } = useAuthStore()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const location = useLocation()
  const [mobileOpen, setMobileOpen] = useState(false)
  const [userMenuOpen, setUserMenuOpen] = useState(false)
  const menuRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const onDocClick = (e: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        setUserMenuOpen(false)
      }
    }
    document.addEventListener('mousedown', onDocClick)
    return () => document.removeEventListener('mousedown', onDocClick)
  }, [])

  const cartQuery = useQuery({
    queryKey: ['cart'],
    queryFn: () => cartApi.getCart(),
    enabled: Boolean(session),
    staleTime: 15_000,
  })

  const cartCount = (cartQuery.data?.items ?? []).reduce((sum, item) => sum + item.quantity, 0)
  const displayName = session?.nickname || session?.username || ''
  const avatarInitial = displayName ? displayName.slice(0, 1).toUpperCase() : 'U'

  const handleLogout = async () => {
    setUserMenuOpen(false)
    setMobileOpen(false)
    try {
      await authApi.logout()
    } catch {
      // ignore network error during logout
    }
    clearSession()
    queryClient.clear()
    toast.info('您已安全退出登录')
    navigate('/shop')
  }

  return (
    <div className="min-h-screen flex flex-col bg-canvas text-ink">
      <header className="sticky top-0 z-30 bg-surface/90 backdrop-blur-md border-b border-border-warm">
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

          {/* Right Cart + Account Menu */}
          <div className="flex items-center gap-2">
            <NavLink
              to="/shop/cart"
              className={({ isActive }) =>
                `relative inline-flex items-center gap-2 rounded-full px-3.5 sm:px-4 py-2 text-sm font-semibold border ${
                  isActive
                    ? 'bg-brand text-white border-brand shadow-xs'
                    : 'bg-surface hover:bg-brand-soft text-ink border-border-warm hover:border-brand-border hover:text-brand-strong'
                }`
              }
            >
              <ShoppingCart className="w-4 h-4" />
              <span className="hidden sm:inline">购物车</span>
              {cartCount > 0 && (
                <span className="inline-flex items-center justify-center min-w-5 h-5 px-1.5 rounded-full bg-brand-strong text-white text-[11px] font-bold tabular-nums">
                  {cartCount > 99 ? '99+' : cartCount}
                </span>
              )}
            </NavLink>

            {session ? (
              <div className="relative" ref={menuRef}>
                <button
                  type="button"
                  onClick={() => setUserMenuOpen((v) => !v)}
                  className="inline-flex items-center gap-2 rounded-full border border-border-warm bg-surface hover:border-stone-300 pl-1.5 pr-3 py-1.5 text-sm font-medium text-ink cursor-pointer"
                >
                  <span className="w-7 h-7 rounded-full bg-brand-soft text-brand-strong text-xs font-bold flex items-center justify-center">
                    {avatarInitial}
                  </span>
                  <span className="hidden sm:inline max-w-24 truncate">{displayName}</span>
                  <ChevronDown className="w-3.5 h-3.5 text-ink-muted" />
                </button>

                {userMenuOpen && (
                  <div className="absolute right-0 mt-2 w-52 rounded-2xl border border-border-warm bg-surface p-2 shadow-float z-40">
                    <div className="px-3 py-2 border-b border-border-subtle mb-1">
                      <div className="text-sm font-semibold text-ink truncate">{displayName}</div>
                      <div className="text-[11px] text-ink-muted truncate">@{session.username}</div>
                    </div>
                    <Link
                      to="/shop/orders"
                      onClick={() => setUserMenuOpen(false)}
                      className="flex items-center gap-2.5 px-3 py-2 rounded-xl text-xs font-medium text-ink-secondary hover:bg-surface-muted hover:text-ink"
                    >
                      <Package className="w-3.5 h-3.5" />
                      我的订单
                    </Link>
                    <Link
                      to="/shop/coupons"
                      onClick={() => setUserMenuOpen(false)}
                      className="flex items-center gap-2.5 px-3 py-2 rounded-xl text-xs font-medium text-ink-secondary hover:bg-surface-muted hover:text-ink"
                    >
                      <Ticket className="w-3.5 h-3.5" />
                      我的优惠券
                    </Link>
                    <Link
                      to="/shop/addresses"
                      onClick={() => setUserMenuOpen(false)}
                      className="flex items-center gap-2.5 px-3 py-2 rounded-xl text-xs font-medium text-ink-secondary hover:bg-surface-muted hover:text-ink"
                    >
                      <MapPin className="w-3.5 h-3.5" />
                      收货地址簿
                    </Link>
                    <Link
                      to="/shop/points"
                      onClick={() => setUserMenuOpen(false)}
                      className="flex items-center gap-2.5 px-3 py-2 rounded-xl text-xs font-medium text-ink-secondary hover:bg-surface-muted hover:text-ink"
                    >
                      <Coins className="w-3.5 h-3.5" />
                      我的积分
                    </Link>
                    {session.role === 'ADMIN' && (
                      <Link
                        to="/admin"
                        onClick={() => setUserMenuOpen(false)}
                        className="flex items-center gap-2.5 px-3 py-2 rounded-xl text-xs font-semibold text-indigo-700 hover:bg-indigo-50 mt-1 border-t border-border-subtle pt-2.5"
                      >
                        <LayoutDashboard className="w-3.5 h-3.5" />
                        进入运营管理台
                      </Link>
                    )}
                    <button
                      type="button"
                      onClick={handleLogout}
                      className="w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-xs font-medium text-rose-600 hover:bg-rose-50 mt-1 border-t border-border-subtle pt-2.5 cursor-pointer"
                    >
                      <LogOut className="w-3.5 h-3.5" />
                      退出登录
                    </button>
                  </div>
                )}
              </div>
            ) : (
              <div className="flex items-center gap-1.5">
                <Link
                  to="/login"
                  state={{ from: location.pathname }}
                  className="inline-flex items-center gap-1.5 rounded-full border border-border-warm bg-surface hover:bg-surface-muted px-3.5 py-2 text-sm font-medium text-ink"
                >
                  <User className="w-3.5 h-3.5" />
                  登录
                </Link>
                <Link
                  to="/register"
                  state={{ from: location.pathname }}
                  className="hidden sm:inline-flex items-center rounded-full bg-brand hover:bg-brand-hover px-4 py-2 text-sm font-semibold text-white shadow-xs"
                >
                  注册
                </Link>
              </div>
            )}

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
            {!session && (
              <div className="pt-2 border-t border-border-subtle flex gap-2">
                <Link
                  to="/login"
                  onClick={() => setMobileOpen(false)}
                  className="flex-1 text-center rounded-full border border-border-warm py-2 text-sm font-medium text-ink"
                >
                  登录
                </Link>
                <Link
                  to="/register"
                  onClick={() => setMobileOpen(false)}
                  className="flex-1 text-center rounded-full bg-brand py-2 text-sm font-semibold text-white"
                >
                  注册
                </Link>
              </div>
            )}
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
            <span>品质生活新零售商城</span>
          </div>
          <div className="flex items-center gap-4">
            <span>正品保障</span>
            <span>·</span>
            <span>实时锁库</span>
            <span>·</span>
            <Link to="/admin" className="hover:text-ink-secondary">
              商家后台
            </Link>
          </div>
        </div>
      </footer>

      <ToastViewport />
    </div>
  )
}
