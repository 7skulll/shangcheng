import { Link, NavLink, Outlet } from 'react-router-dom'
import { Coins, MapPin, Package, RotateCcw, ShoppingCart, Store, Ticket } from 'lucide-react'
import { DemoRoleBar } from './DemoRoleBar'

const navItems = [
  { to: '/shop', label: '商品首页', icon: Store, end: true },
  { to: '/shop/coupons', label: '领券中心', icon: Ticket },
  { to: '/shop/cart', label: '购物车', icon: ShoppingCart },
  { to: '/shop/orders', label: '我的订单', icon: Package },
  { to: '/shop/aftersales', label: '售后', icon: RotateCcw },
  { to: '/shop/addresses', label: '地址簿', icon: MapPin },
  { to: '/shop/points', label: '积分', icon: Coins },
]

export function StoreLayout() {
  return (
    <div className="min-h-screen flex flex-col">
      <DemoRoleBar />
      <header className="bg-white border-b border-slate-200 sticky top-0 z-20">
        <div className="max-w-7xl mx-auto px-4 h-14 flex items-center justify-between gap-4">
          <Link to="/shop" className="text-lg font-bold tracking-tight text-slate-900 flex items-center gap-2">
            <Store className="w-5 h-5 text-sky-600" />
            尚城商城
          </Link>
          <nav className="flex items-center gap-1 overflow-x-auto">
            {navItems.map(({ to, label, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                className={({ isActive }) =>
                  `inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-sm font-medium whitespace-nowrap transition ${
                    isActive
                      ? 'bg-sky-50 text-sky-700'
                      : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                  }`
                }
              >
                <Icon className="w-4 h-4" />
                {label}
              </NavLink>
            ))}
          </nav>
        </div>
      </header>
      <main className="flex-1 max-w-7xl w-full mx-auto px-4 py-6">
        <Outlet />
      </main>
    </div>
  )
}
