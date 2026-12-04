import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import {
  Activity,
  Box,
  ExternalLink,
  FileSpreadsheet,
  LayoutDashboard,
  Menu,
  RotateCcw,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Ticket,
  Truck,
  X,
  type LucideIcon,
} from 'lucide-react'
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom'
import { authApi } from '../../shared/api/endpoints'
import { ToastViewport } from '../../shared/components/ui/ToastViewport'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { DemoRoleBar } from './DemoRoleBar'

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
  const { session, setSession } = useAuthStore()
  const queryClient = useQueryClient()
  const location = useLocation()
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [busy, setBusy] = useState(false)

  const currentNav =
    allNavItems.find((item) =>
      item.end ? location.pathname === item.to : location.pathname.startsWith(item.to),
    ) ?? allNavItems[0]

  const handleQuickAdminLogin = async () => {
    setBusy(true)
    try {
      const res = await authApi.devLogin('admin_demo', 'ADMIN')
      setSession({ token: res.token, ...res.user })
      queryClient.clear()
      toast.success('已切换为演示管理员（admin_demo）')
    } catch (e) {
      toast.error(e instanceof Error ? e.message : '登录失败')
    } finally {
      setBusy(false)
    }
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

      <div className="p-3 border-t border-slate-800/80">
        <Link
          to="/shop"
          className="flex items-center justify-between px-3 py-2.5 rounded-xl bg-slate-800/60 hover:bg-slate-800 text-xs font-medium text-slate-300 hover:text-white transition"
        >
          <span>前往买家商城</span>
          <ExternalLink className="w-3.5 h-3.5 text-slate-400" />
        </Link>
      </div>
    </div>
  )

  return (
    <div className="min-h-screen flex flex-col bg-[#F4F6F9] text-slate-900">
      <DemoRoleBar />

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
              <div className="inline-flex items-center gap-1.5 rounded-full bg-indigo-50 border border-indigo-200/80 px-3 py-1 text-xs font-medium text-indigo-700">
                <span className="w-1.5 h-1.5 rounded-full bg-emerald-500" />
                {session.username}
              </div>
            )}
          </header>

          <main className="flex-1 p-4 sm:p-6 lg:p-8 max-w-6xl w-full mx-auto animate-fade-in-up">
            {session?.role !== 'ADMIN' ? (
              <div className="max-w-lg mx-auto my-10 rounded-3xl border border-slate-200 bg-white p-8 text-center shadow-xs">
                <div className="w-14 h-14 mx-auto rounded-2xl bg-indigo-50 text-indigo-600 flex items-center justify-center mb-4">
                  <ShieldAlert className="w-6 h-6" />
                </div>
                <h2 className="text-lg font-bold text-slate-900">需要管理员身份</h2>
                <p className="text-sm text-slate-500 mt-2 leading-relaxed">
                  运营管理台受角色权限保护，请一键切换为演示管理员{' '}
                  <code className="rounded bg-slate-100 px-1.5 py-0.5 text-xs text-slate-700">
                    admin_demo
                  </code>{' '}
                  继续操作。
                </p>
                <button
                  type="button"
                  disabled={busy}
                  onClick={handleQuickAdminLogin}
                  className="mt-6 inline-flex items-center gap-2 rounded-full bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 px-6 py-2.5 text-sm font-semibold text-white shadow-xs cursor-pointer"
                >
                  <Sparkles className="w-4 h-4" />
                  {busy ? '正在获取管理员令牌...' : '一键登录管理员 (admin_demo)'}
                </button>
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
