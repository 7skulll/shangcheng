import { NavLink, Outlet } from 'react-router-dom'
import {
  Activity,
  Box,
  FileSpreadsheet,
  LayoutDashboard,
  RotateCcw,
  ShieldAlert,
  Ticket,
  Truck,
} from 'lucide-react'
import { DemoRoleBar } from './DemoRoleBar'
import { useAuthStore } from '../../shared/store/authStore'

const adminNavItems = [
  { to: '/admin', label: '控制台概览', icon: LayoutDashboard, end: true },
  { to: '/admin/products', label: '商品与库存', icon: Box },
  { to: '/admin/coupons', label: '优惠券活动', icon: Ticket },
  { to: '/admin/orders', label: '订单与发货', icon: Truck },
  { to: '/admin/aftersales', label: '售后与退款', icon: RotateCcw },
  { to: '/admin/reconciliation', label: '账单对账', icon: FileSpreadsheet },
  { to: '/admin/ops', label: '死信与审计', icon: Activity },
]

export function AdminLayout() {
  const session = useAuthStore((s) => s.session)

  return (
    <div className="min-h-screen flex flex-col">
      <DemoRoleBar />
      <div className="flex-1 flex max-w-7xl w-full mx-auto">
        <aside className="w-56 shrink-0 bg-white border-r border-slate-200 p-4 hidden md:block">
          <div className="text-sm font-bold text-slate-800 mb-4 px-2">运营管理台</div>
          <nav className="space-y-1">
            {adminNavItems.map(({ to, label, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                className={({ isActive }) =>
                  `flex items-center gap-2 px-3 py-2 rounded-lg text-sm font-medium transition ${
                    isActive
                      ? 'bg-indigo-50 text-indigo-700'
                      : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                  }`
                }
              >
                <Icon className="w-4 h-4" />
                {label}
              </NavLink>
            ))}
          </nav>
        </aside>
        <main className="flex-1 p-6">
          {session?.role !== 'ADMIN' ? (
            <div className="rounded-xl border border-amber-200 bg-amber-50 p-6 flex items-start gap-3">
              <ShieldAlert className="w-5 h-5 text-amber-600 shrink-0 mt-0.5" />
              <div>
                <h2 className="font-semibold text-amber-900">需要管理员身份</h2>
                <p className="text-sm text-amber-800 mt-1">
                  请点击页面顶部导航栏的「切换管理员 (admin_demo)」按钮后访问管理台功能。
                </p>
              </div>
            </div>
          ) : (
            <Outlet />
          )}
        </main>
      </div>
    </div>
  )
}
