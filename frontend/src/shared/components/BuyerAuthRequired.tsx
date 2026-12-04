import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { ShoppingBag, Sparkles } from 'lucide-react'
import { authApi } from '../api/endpoints'
import { useAuthStore } from '../store/authStore'
import { toast } from '../store/toastStore'

export function BuyerAuthRequired({ title = '请先登录买家身份' }: { title?: string }) {
  const setSession = useAuthStore((s) => s.setSession)
  const queryClient = useQueryClient()
  const [busy, setBusy] = useState(false)

  const handleQuickLogin = async () => {
    setBusy(true)
    try {
      const res = await authApi.devLogin('buyer_demo', 'BUYER')
      setSession({ token: res.token, ...res.user })
      queryClient.clear()
      toast.success('已切换为演示买家（buyer_demo）')
    } catch (e) {
      toast.error(e instanceof Error ? e.message : '登录失败')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="max-w-lg mx-auto my-8 rounded-3xl border border-border-warm bg-surface p-8 text-center shadow-card">
      <div className="w-14 h-14 mx-auto rounded-2xl bg-brand-soft text-brand flex items-center justify-center mb-4">
        <ShoppingBag className="w-6 h-6" />
      </div>
      <h2 className="text-lg font-bold text-ink">{title}</h2>
      <p className="text-sm text-ink-secondary mt-2 leading-relaxed">
        当前处于演示模式，可一键获取 <code className="rounded bg-surface-muted px-1.5 py-0.5 text-xs">buyer_demo</code> 演示令牌体验完整购物、领券、支付与售后链路。
      </p>
      <button
        type="button"
        disabled={busy}
        onClick={handleQuickLogin}
        className="mt-6 inline-flex items-center gap-2 rounded-full bg-brand hover:bg-brand-hover disabled:opacity-50 px-6 py-2.5 text-sm font-semibold text-white shadow-xs cursor-pointer"
      >
        <Sparkles className="w-4 h-4" />
        {busy ? '正在获取演示令牌...' : '一键登录演示买家 (buyer_demo)'}
      </button>
    </div>
  )
}
