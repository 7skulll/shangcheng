import { FormEvent, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import {
  Activity,
  Box,
  ExternalLink,
  FileSpreadsheet,
  LayoutDashboard,
  Lock,
  LogOut,
  Menu,
  RotateCcw,
  ShieldCheck,
  Ticket,
  Truck,
  User,
  X,
  type LucideIcon,
} from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom'
import { authApi } from '../../shared/api/endpoints'
import { ToastViewport } from '../../shared/components/ui/ToastViewport'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'

interface AdminNavItem {
  to: string
  label: string
  icon: LucideIcon
  end?: boolean
}

const navGroups: { title: string; items: AdminNavItem[] }[] = [
  {
    title: '总览',
    items: [{ to: '/admin', label: '控制台概览', icon: LayoutDashboard, end: true }],
  },
  {
    title: '商品与营销',
    items: [
      { to: '/admin/products', label: '商品与库存', icon: Box },
      { to: '/admin/coupons', label: '优惠券活动', icon: Ticket },
    ],
  },
  {
    title: '交易与财务',
    items: [
      { to: '/admin/orders', label: '订单与发货', icon: Truck },
      { to: '/admin/aftersales', label: '售后与退款', icon: RotateCcw },
      { to: '/admin/reconciliation', label: '账单对账', icon: FileSpreadsheet },
    ],
  },
  {
    title: '系统治理',
    items: [{ to: '/admin/ops', label: '死信与审计', icon: Activity }],
  },
]

const allNavItems = navGroups.flatMap((g) => g.items)

export function AdminLayout() {
  const { session, setSession, clearSession } = useAuthStore()
  const queryClient = useQueryClient()
  const location = useLocation()
  const [drawerOpen, setDrawerOpen] = useState(false)

  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [loginError, setLoginError] = useState<string | null>(null)

  const currentNav =
    allNavItems.find((item) =>
      item.end ? location.pathname === item.to : location.pathname.startsWith(item.to),
    ) ?? allNavItems[0]

  const handleAdminLogin = async (e: FormEvent) => {
    e.preventDefault()
    if (!username.trim() || !password) {
      setLoginError('请输入管理员账号与密码')
      return
    }
    setBusy(true)
    setLoginError(null)
    try {
      const res = await authApi.login(username.trim(), password)
      if (res.user.role !== 'ADMIN') {
        setLoginError('该账号无管理员权限，请使用管理员账号登录')
        return
      }
      setSession({ token: res.token, ...res.user })
      queryClient.clear()
      setPassword('')
      toast.success(`欢迎进入管理台，${res.user.nickname || res.user.username}`)
    } catch (err) {
      setLoginError(err instanceof Error ? err.message : '管理员登录失败')
    } finally {
      setBusy(false)
    }
  }

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } catch {
      // ignore
    }
    clearSession()
    queryClient.clear()
    toast.info('已退出管理台')
  }

  const sidebarContent = (
    <div className="flex flex-col h-full">
      <div className="px-5 py-5 border-b border-slate-800/80 flex items-center justify-between">
        <Link to="/admin" onClick={() => setDrawerOpen(false)} className="flex items-center gap-2.5">
          <div className="w-8 h-8 rounded-xl bg-indigo-500 text-white flex items-center justify-center shadow-xs">
            <ShieldCheck className="w-4.5 h-4.5" />
          </div>
          <div className="leading-tight">
            <div className="text-sm font-bold text-white tracking-tight">尚城运营台</div>
            <div className="text-[10px] tracking-[0.16em] text-slate-400 uppercase">Admin Console</div>
          </div>
        </Link>
        <button
          type="button"
          onClick={() => setDrawerOpen(false)}
          className="md:hidden p-1.5 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800 cursor-pointer"
          aria-label="关闭菜单"
        >
          <X className="w-4 h-4" />
        </button>
      </div>

      <nav className="flex-1 px-3 py-4 space-y-5 overflow-y-auto">
        {navGroups.map((group) => (
          <div key={group.title} className="space-y-1">
            <div className="px-3 text-[11px] font-semibold uppercase tracking-wider text-slate-500">
              {group.title}
            </div>
            {group.items.map(({ to, label, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                onClick={() => setDrawerOpen(false)}
                className={({ isActive }) =>
                  `flex items-center gap-2.5 px-3 py-2 rounded-xl text-sm font-medium transition ${
                    isActive
                      ? 'bg-indigo-500/20 text-white shadow-xs ring-1 ring-indigo-400/30'
                      : 'text-slate-400 hover:bg-slate-800/70 hover:text-slate-100'
                  }`
                }
              >
                <Icon className="w-4 h-4 shrink-0" />
                {label}
              </NavLink>
            ))}
          </div>
        ))}
      </nav>

      <div className="p-3 border-t border-slate-800/80 space-y-2">
        <Link
          to="/shop"
          className="flex items-center justify-between px-3 py-2 rounded-xl bg-slate-800/60 hover:bg-slate-800 text-xs font-medium text-slate-300 hover:text-white transition"
        >
          <span>前往商城前台</span>
          <ExternalLink className="w-3.5 h-3.5 text-slate-400" />
        </Link>
        {session?.role === 'ADMIN' && (
          <button
            type="button"
            onClick={handleLogout}
            className="w-full flex items-center justify-between px-3 py-2 rounded-xl text-xs font-medium text-slate-400 hover:text-rose-300 hover:bg-slate-800/70 transition cursor-pointer"
          >
            <span>退出登录</span>
            <LogOut className="w-3.5 h-3.5" />
          </button>
        )}
      </div>
    </div>
  )

  return (
    <div className="min-h-screen flex flex-col bg-[#F4F6F9] text-slate-900">
      <div className="flex-1 flex min-h-0">
        {/* Desktop Dark Sidebar */}
        <aside className="w-60 shrink-0 bg-[#0F172A] text-slate-200 hidden md:flex flex-col border-r border-slate-800">
          {sidebarContent}
        </aside>

        {/* Mobile Drawer */}
        {drawerOpen && (
          <div className="fixed inset-0 z-40 md:hidden flex">
            <div
              className="fixed inset-0 bg-slate-950/60 backdrop-blur-xs"
              onClick={() => setDrawerOpen(false)}
            />
            <aside className="relative z-10 w-64 max-w-[80vw] bg-[#0F172A] text-slate-200 h-full shadow-2xl">
              {sidebarContent}
            </aside>
          </div>
        )}

        {/* Main Workspace */}
        <div className="flex-1 flex flex-col min-w-0">
          <header className="sticky top-0 z-20 bg-white/90 backdrop-blur-md border-b border-slate-200/80 px-4 sm:px-6 h-14 flex items-center justify-between gap-3">
            <div className="flex items-center gap-3 min-w-0">
              <button
                type="button"
                onClick={() => setDrawerOpen(true)}
                className="md:hidden p-2 -ml-1 rounded-xl border border-slate-200 bg-white text-slate-600 hover:text-slate-900 cursor-pointer"
                aria-label="打开导航菜单"
              >
                <Menu className="w-4 h-4" />
              </button>
              <div className="flex items-center gap-2 text-sm min-w-0">
                <span className="text-slate-400 hidden sm:inline">运营管理台</span>
                <span className="text-slate-300 hidden sm:inline">/</span>
                <span className="font-semibold text-slate-900 truncate">{currentNav.label}</span>
              </div>
            </div>

            {session?.role === 'ADMIN' && (
              <div className="inline-flex items-center gap-2 rounded-full bg-indigo-50 border border-indigo-200/80 px-3 py-1 text-xs font-medium text-indigo-700">
                <span className="w-1.5 h-1.5 rounded-full bg-emerald-500" />
                {session.nickname || session.username}
              </div>
            )}
          </header>

          <main className="flex-1 p-4 sm:p-6 lg:p-8 max-w-6xl w-full mx-auto animate-fade-in-up">
            {session?.role !== 'ADMIN' ? (
              <div className="max-w-md mx-auto my-10 rounded-3xl border border-slate-200 bg-white p-8 shadow-sm space-y-6">
                <div className="text-center space-y-2">
                  <div className="w-12 h-12 mx-auto rounded-2xl bg-indigo-50 text-indigo-600 flex items-center justify-center">
                    <ShieldCheck className="w-6 h-6" />
                  </div>
                  <h2 className="text-xl font-bold text-slate-900">管理员登录</h2>
                  <p className="text-xs text-slate-500">
                    {session
                      ? `当前账号 (${session.username}) 为普通买家，请使用管理员账号登录`
                      : '请输入管理员账号和密码进入运营管理台'}
                  </p>
                </div>

                {loginError && (
                  <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs font-medium text-rose-700">
                    {loginError}
                  </div>
                )}

                <form onSubmit={handleAdminLogin} className="space-y-4">
                  <div>
                    <label className="block text-xs font-medium text-slate-600 mb-1.5">管理员账号</label>
                    <div className="relative">
                      <User className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
                      <input
                        value={username}
                        onChange={(e) => setUsername(e.target.value)}
                        autoComplete="username"
                        placeholder="请输入管理员用户名"
                        className="w-full rounded-xl border border-slate-200 bg-white pl-10 pr-3.5 py-2.5 text-sm text-slate-900 focus:outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/15"
                      />
                    </div>
                  </div>
                  <div>
                    <label className="block text-xs font-medium text-slate-600 mb-1.5">密码</label>
                    <div className="relative">
                      <Lock className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
                      <input
                        type="password"
                        value={password}
                        onChange={(e) => setPassword(e.target.value)}
                        autoComplete="current-password"
                        placeholder="请输入管理员密码"
                        className="w-full rounded-xl border border-slate-200 bg-white pl-10 pr-3.5 py-2.5 text-sm text-slate-900 focus:outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/15"
                      />
                    </div>
                  </div>
                  <button
                    type="submit"
                    disabled={busy}
                    className="w-full rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 py-2.5 text-sm font-semibold text-white shadow-xs cursor-pointer"
                  >
                    {busy ? '登录中...' : '登录运营管理台'}
                  </button>
                </form>

                <div className="text-center pt-1">
                  <Link to="/shop" className="text-xs text-slate-400 hover:text-slate-700">
                    ← 返回商城首页
                  </Link>
                </div>
              </div>
            ) : (
              <Outlet />
            )}
          </main>
        </div>
      </div>

      <ToastViewport />
    </div>
  )
}
