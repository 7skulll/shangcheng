import { FormEvent, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Eye, EyeOff, Lock, ShoppingBag, User } from 'lucide-react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { authApi } from '../../shared/api/endpoints'
import { ToastViewport } from '../../shared/components/ui/ToastViewport'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'

export function LoginPage() {
  const setSession = useAuthStore((s) => s.setSession)
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const location = useLocation()
  const from = (location.state as { from?: string } | null)?.from

  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [showPwd, setShowPwd] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault()
    if (!username.trim() || !password) {
      setError('请输入用户名和密码')
      return
    }
    setBusy(true)
    setError(null)
    try {
      const res = await authApi.login(username.trim(), password)
      setSession({
        token: res.token,
        ...res.user,
      })
      queryClient.clear()
      toast.success(`欢迎回来，${res.user.nickname || res.user.username}`)
      if (from) {
        navigate(from, { replace: true })
      } else if (res.user.role === 'ADMIN') {
        navigate('/admin', { replace: true })
      } else {
        navigate('/shop', { replace: true })
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : '登录失败，请重试')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="min-h-screen bg-canvas flex flex-col justify-center px-4 py-10">
      <div className="max-w-md w-full mx-auto space-y-6 animate-fade-in-up">
        <div className="text-center space-y-3">
          <Link to="/shop" className="inline-flex items-center gap-2.5 group">
            <div className="w-11 h-11 rounded-2xl bg-brand text-white flex items-center justify-center shadow-card group-hover:bg-brand-hover transition">
              <ShoppingBag className="w-5 h-5" strokeWidth={2.2} />
            </div>
            <div className="text-left leading-tight">
              <div className="text-lg font-bold tracking-tight text-ink">尚城精选</div>
              <div className="text-[10px] tracking-[0.18em] text-ink-muted uppercase">Shangcheng</div>
            </div>
          </Link>
          <h1 className="text-2xl font-bold text-ink">账号登录</h1>
          <p className="text-sm text-ink-secondary">登录您的尚城账号，畅享精选好物与专属权益</p>
        </div>

        <form
          onSubmit={handleSubmit}
          className="rounded-3xl border border-border-warm bg-surface p-7 sm:p-8 shadow-card space-y-5"
        >
          {error && (
            <div className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-medium text-rose-700">
              {error}
            </div>
          )}

          <div className="space-y-4">
            <div>
              <label className="block text-xs font-semibold text-ink-secondary mb-1.5">用户名</label>
              <div className="relative">
                <User className="w-4 h-4 text-ink-muted absolute left-3.5 top-1/2 -translate-y-1/2" />
                <input
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  autoComplete="username"
                  placeholder="请输入用户名"
                  className="w-full rounded-2xl border border-border-warm bg-surface pl-10 pr-4 py-3 text-sm text-ink placeholder:text-ink-muted focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/15"
                />
              </div>
            </div>

            <div>
              <label className="block text-xs font-semibold text-ink-secondary mb-1.5">密码</label>
              <div className="relative">
                <Lock className="w-4 h-4 text-ink-muted absolute left-3.5 top-1/2 -translate-y-1/2" />
                <input
                  type={showPwd ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete="current-password"
                  placeholder="请输入密码"
                  className="w-full rounded-2xl border border-border-warm bg-surface pl-10 pr-11 py-3 text-sm text-ink placeholder:text-ink-muted focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/15"
                />
                <button
                  type="button"
                  onClick={() => setShowPwd((v) => !v)}
                  className="absolute right-3 top-1/2 -translate-y-1/2 p-1 text-ink-muted hover:text-ink cursor-pointer"
                  aria-label={showPwd ? '隐藏密码' : '显示密码'}
                >
                  {showPwd ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                </button>
              </div>
            </div>
          </div>

          <button
            type="submit"
            disabled={busy}
            className="w-full rounded-full bg-brand hover:bg-brand-hover disabled:opacity-50 py-3 text-sm font-semibold text-white shadow-xs cursor-pointer"
          >
            {busy ? '登录中...' : '立即登录'}
          </button>

          <div className="flex items-center justify-between text-xs text-ink-secondary pt-1">
            <span>还没有尚城账号？</span>
            <Link
              to="/register"
              state={{ from }}
              className="font-semibold text-brand hover:text-brand-hover underline underline-offset-2"
            >
              免费注册新账号 →
            </Link>
          </div>
        </form>

        <div className="text-center">
          <Link
            to="/shop"
            className="inline-flex items-center gap-1.5 text-xs font-medium text-ink-muted hover:text-ink"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            先逛逛商城首页
          </Link>
        </div>
      </div>

      <ToastViewport />
    </div>
  )
}
