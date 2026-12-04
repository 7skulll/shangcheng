import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { ArrowRightLeft, LogOut, ShieldCheck, ShoppingBag, Sparkles, UserCheck } from 'lucide-react'
import { Link, useLocation } from 'react-router-dom'
import { authApi } from '../../shared/api/endpoints'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import type { UserRole } from '../../shared/api/types'

export function DemoRoleBar() {
  const { session, setSession, clearSession } = useAuthStore()
  const queryClient = useQueryClient()
  const location = useLocation()
  const [busy, setBusy] = useState(false)

  const switchRole = async (username: string, role: UserRole) => {
    setBusy(true)
    try {
      const res = await authApi.devLogin(username, role)
      setSession({
        token: res.token,
        ...res.user,
      })
      queryClient.clear()
      toast.success(`已切换为${role === 'BUYER' ? '买家' : '管理员'}身份（${res.user.username}）`)
    } catch (e) {
      toast.error(e instanceof Error ? e.message : '切换身份失败')
    } finally {
      setBusy(false)
    }
  }

  const isAdminRoute = location.pathname.startsWith('/admin')

  const barBg = isAdminRoute
    ? 'bg-slate-900 text-slate-200 border-b border-slate-800'
    : 'bg-[#F3EFE8] text-ink-secondary border-b border-border-warm/80'

  const pillMuted = isAdminRoute
    ? 'bg-slate-800 text-slate-300 border-slate-700'
    : 'bg-white/80 text-ink-secondary border-border-warm'

  return (
    <div className={`${barBg} text-xs`}>
      <div className="max-w-7xl mx-auto px-4 sm:px-6 py-1.5 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2.5 min-w-0">
          <span
            className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 font-medium ${
              isAdminRoute
                ? 'bg-amber-500/15 text-amber-300'
                : 'bg-brand-soft text-brand-strong border border-brand-border/70'
            }`}
          >
            <Sparkles className="w-3 h-3" />
            演示环境 · 测试支付闭环
          </span>

          {session ? (
            <span className="inline-flex items-center gap-1.5 truncate">
              <UserCheck className="w-3.5 h-3.5 text-emerald-600 shrink-0" />
              <span className={isAdminRoute ? 'text-slate-100 font-medium' : 'text-ink font-medium'}>
                {session.username}
              </span>
              <span className={`rounded-full border px-1.5 py-0 text-[10px] font-medium ${pillMuted}`}>
                {session.role}
              </span>
            </span>
          ) : (
            <span className={isAdminRoute ? 'text-slate-400' : 'text-ink-muted'}>
              未登录，请一键选择演示身份
            </span>
          )}
        </div>

        <div className="flex items-center gap-1.5 flex-wrap">
          <button
            type="button"
            disabled={busy}
            onClick={() => switchRole('buyer_demo', 'BUYER')}
            className={`inline-flex items-center gap-1 rounded-full px-2.5 py-1 font-medium disabled:opacity-50 cursor-pointer ${
              session?.role === 'BUYER'
                ? 'bg-brand text-white shadow-xs'
                : isAdminRoute
                  ? 'bg-slate-800 hover:bg-slate-700 text-slate-200'
                  : 'bg-white hover:bg-brand-soft text-ink border border-border-warm hover:border-brand-border hover:text-brand-strong'
            }`}
          >
            <ShoppingBag className="w-3 h-3" />
            买家 (buyer_demo)
          </button>

          <button
            type="button"
            disabled={busy}
            onClick={() => switchRole('admin_demo', 'ADMIN')}
            className={`inline-flex items-center gap-1 rounded-full px-2.5 py-1 font-medium disabled:opacity-50 cursor-pointer ${
              session?.role === 'ADMIN'
                ? 'bg-indigo-600 text-white shadow-xs'
                : isAdminRoute
                  ? 'bg-slate-800 hover:bg-slate-700 text-slate-200'
                  : 'bg-white hover:bg-stone-100 text-ink border border-border-warm'
            }`}
          >
            <ShieldCheck className="w-3 h-3" />
            管理员 (admin_demo)
          </button>

          {session && (
            <button
              type="button"
              onClick={() => {
                clearSession()
                queryClient.clear()
                toast.info('已退出当前演示身份')
              }}
              className={`inline-flex items-center gap-1 rounded-full px-2 py-1 cursor-pointer ${
                isAdminRoute
                  ? 'text-slate-400 hover:text-slate-200 hover:bg-slate-800'
                  : 'text-ink-muted hover:text-ink hover:bg-white'
              }`}
              title="退出登录"
            >
              <LogOut className="w-3 h-3" />
              <span className="hidden sm:inline">退出</span>
            </button>
          )}

          <span className={isAdminRoute ? 'text-slate-700 mx-0.5' : 'text-border-warm mx-0.5'}>|</span>

          <Link
            to={isAdminRoute ? '/shop' : '/admin'}
            className={`inline-flex items-center gap-1 rounded-full px-2.5 py-1 font-medium ${
              isAdminRoute
                ? 'border border-slate-700 hover:border-slate-500 text-slate-200'
                : 'text-ink-secondary hover:text-brand-strong hover:bg-white border border-transparent hover:border-border-warm'
            }`}
          >
            <ArrowRightLeft className="w-3 h-3" />
            {isAdminRoute ? '买家商城' : '运营管理台'}
          </Link>
        </div>
      </div>
    </div>
  )
}
