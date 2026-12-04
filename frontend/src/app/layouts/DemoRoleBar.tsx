import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { LogOut, ShieldCheck, ShoppingBag, UserCheck } from 'lucide-react'
import { Link, useLocation } from 'react-router-dom'
import { authApi } from '../../shared/api/endpoints'
import { useAuthStore } from '../../shared/store/authStore'
import type { UserRole } from '../../shared/api/types'

export function DemoRoleBar() {
  const { session, setSession, clearSession } = useAuthStore()
  const queryClient = useQueryClient()
  const location = useLocation()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const switchRole = async (username: string, role: UserRole) => {
    setBusy(true)
    setError(null)
    try {
      const res = await authApi.devLogin(username, role)
      setSession({
        token: res.token,
        ...res.user,
      })
      queryClient.clear()
    } catch (e) {
      setError(e instanceof Error ? e.message : '切换身份失败')
    } finally {
      setBusy(false)
    }
  }

  const isAdminRoute = location.pathname.startsWith('/admin')

  return (
    <div className="bg-slate-900 text-slate-100 text-xs border-b border-slate-800">
      <div className="max-w-7xl mx-auto px-4 py-2 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-3">
          <span className="inline-flex items-center gap-1 rounded bg-amber-500/20 text-amber-300 px-2 py-0.5 font-medium">
            演示模式 · 假支付闭环
          </span>
          {session ? (
            <span className="inline-flex items-center gap-1.5 text-slate-200">
              <UserCheck className="w-3.5 h-3.5 text-emerald-400" />
              当前身份：<strong>{session.username}</strong>
              <span className="rounded bg-slate-700 px-1.5 py-0.5 text-[11px]">{session.role}</span>
              <span className="text-slate-400">#{session.userId}</span>
            </span>
          ) : (
            <span className="text-slate-400">未登录（请一键切换演示身份）</span>
          )}
          {error && <span className="text-rose-400">{error}</span>}
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={busy}
            onClick={() => switchRole('buyer_demo', 'BUYER')}
            className="inline-flex items-center gap-1 rounded bg-sky-600 hover:bg-sky-500 disabled:opacity-50 px-2.5 py-1 font-medium text-white cursor-pointer"
          >
            <ShoppingBag className="w-3.5 h-3.5" />
            切换买家 (buyer_demo)
          </button>
          <button
            type="button"
            disabled={busy}
            onClick={() => switchRole('admin_demo', 'ADMIN')}
            className="inline-flex items-center gap-1 rounded bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 px-2.5 py-1 font-medium text-white cursor-pointer"
          >
            <ShieldCheck className="w-3.5 h-3.5" />
            切换管理员 (admin_demo)
          </button>
          {session && (
            <button
              type="button"
              onClick={() => {
                clearSession()
                queryClient.clear()
              }}
              className="inline-flex items-center gap-1 rounded bg-slate-700 hover:bg-slate-600 px-2 py-1 text-slate-200 cursor-pointer"
            >
              <LogOut className="w-3.5 h-3.5" />
              退出
            </button>
          )}
          <span className="text-slate-600">|</span>
          <Link
            to={isAdminRoute ? '/shop' : '/admin'}
            className="rounded border border-slate-600 hover:border-slate-400 px-2.5 py-1 text-slate-200"
          >
            {isAdminRoute ? '前往买家商城 →' : '前往管理台 →'}
          </Link>
        </div>
      </div>
    </div>
  )
}
