import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRight, Minus, Plus, ShieldCheck, ShoppingBag, Trash2 } from 'lucide-react'
import { useNavigate } from 'react-router-dom'
import { cartApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { EmptyState } from '../../shared/components/ui/EmptyState'
import { ProductVisual } from '../../shared/components/ui/ProductVisual'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { StepBar } from '../../shared/components/ui/StepBar'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatFen } from '../../shared/utils/format'

const CHECKOUT_STEPS = [
  { label: '购物车', hint: '确认商品与数量' },
  { label: '确认订单', hint: '地址与满减券' },
  { label: '收银台支付', hint: '演示渠道付款' },
  { label: '完成交易', hint: '实扣库存发积分' },
]

export function CartPage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const cartQuery = useQuery({
    queryKey: ['cart'],
    queryFn: () => cartApi.getCart(),
    enabled: Boolean(session),
  })

  const updateMutation = useMutation({
    mutationFn: ({ skuId, quantity, selected }: { skuId: number; quantity: number; selected: boolean }) =>
      cartApi.updateItem(skuId, quantity, selected),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['cart'] }),
    onError: (err) => toast.error(err instanceof Error ? err.message : '更新购物车失败'),
  })

  const removeMutation = useMutation({
    mutationFn: (skuId: number) => cartApi.removeItem(skuId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['cart'] })
      toast.info('已移出购物车')
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '删除失败'),
  })

  const clearMutation = useMutation({
    mutationFn: () => cartApi.clear(),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['cart'] })
      toast.info('已清空购物车')
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '清空失败'),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看购物车需要登录买家身份" />
  }

  const items = cartQuery.data?.items ?? []
  const selectedItems = items.filter((item) => item.selected && item.sellable)
  const selectedQty = selectedItems.reduce((sum, item) => sum + item.quantity, 0)
  const selectedTotalFen = selectedItems.reduce(
    (sum, item) => sum + (item.displayPriceFen ?? 0) * item.quantity,
    0,
  )

  return (
    <div className="space-y-7">
      <div className="rounded-2xl border border-border-warm bg-surface px-5 py-4 shadow-card">
        <StepBar steps={CHECKOUT_STEPS} current={0} />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-ink">购物车</h1>
          <p className="text-sm text-ink-secondary mt-1">
            每条商品自带版本校验，下单成功后按条目版本安全清理
          </p>
        </div>
        {items.length > 0 && (
          <button
            type="button"
            disabled={clearMutation.isPending}
            onClick={() => clearMutation.mutate()}
            className="inline-flex items-center gap-1.5 rounded-full border border-rose-200 bg-rose-50/70 hover:bg-rose-50 px-3.5 py-1.5 text-xs font-medium text-rose-700 cursor-pointer"
          >
            <Trash2 className="w-3.5 h-3.5" />
            清空购物车
          </button>
        )}
      </div>

      {cartQuery.isLoading && <ListCardSkeleton rows={3} />}

      {!cartQuery.isLoading && items.length === 0 && (
        <EmptyState
          icon={<ShoppingBag className="w-6 h-6" />}
          title="购物车还是空的"
          description="去精选首页挑几件心仪好物加入购物车吧，支持多规格组合下单与满减抵扣。"
          actionLabel="去逛逛精选商品"
          actionTo="/shop"
        />
      )}

      {items.length > 0 && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
          {/* Cart Items */}
          <div className="lg:col-span-8 rounded-3xl border border-border-warm bg-surface divide-y divide-border-subtle shadow-card overflow-hidden">
            {items.map((item) => (
              <div
                key={item.skuId}
                className={`p-4 sm:p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4 ${
                  !item.sellable ? 'bg-surface-muted/40 opacity-75' : ''
                }`}
              >
                <div className="flex items-center gap-3.5 min-w-0">
                  <input
                    type="checkbox"
                    checked={item.selected}
                    disabled={!item.sellable || updateMutation.isPending}
                    onChange={(e) =>
                      updateMutation.mutate({
                        skuId: item.skuId,
                        quantity: item.quantity,
                        selected: e.target.checked,
                      })
                    }
                    className="w-4 h-4 accent-brand rounded cursor-pointer shrink-0"
                  />

                  <ProductVisual
                    productId={item.skuId}
                    name={item.productName}
                    size="sm"
                    className="w-16 h-16 rounded-2xl shrink-0"
                  />

                  <div className="min-w-0">
                    <div className="font-semibold text-ink truncate">{item.productName}</div>
                    <div className="text-xs text-ink-secondary mt-0.5 truncate">{item.skuName}</div>
                    <div className="text-[11px] text-ink-muted mt-1 flex flex-wrap items-center gap-2 font-mono">
                      <span>SKU #{item.skuId}</span>
                      <span className="rounded bg-surface-muted px-1.5 py-0.2">v{item.version}</span>
                      {!item.sellable && (
                        <span className="font-sans rounded-full bg-rose-50 border border-rose-200 px-2 py-0.5 text-rose-700 font-medium">
                          已下架/不可售
                        </span>
                      )}
                    </div>
                  </div>
                </div>

                <div className="flex items-center justify-between sm:justify-end gap-4 pl-7 sm:pl-0">
                  <div className="text-sm font-semibold text-ink-secondary tabular-nums">
                    {formatFen(item.displayPriceFen)}
                  </div>

                  <div className="inline-flex items-center rounded-full border border-border-warm bg-surface p-0.5">
                    <button
                      type="button"
                      disabled={updateMutation.isPending || item.quantity <= 1}
                      onClick={() =>
                        updateMutation.mutate({
                          skuId: item.skuId,
                          quantity: Math.max(1, item.quantity - 1),
                          selected: item.selected,
                        })
                      }
                      className="w-7 h-7 rounded-full flex items-center justify-center text-ink-secondary hover:bg-surface-muted disabled:opacity-35 cursor-pointer"
                      aria-label="减少数量"
                    >
                      <Minus className="w-3 h-3" />
                    </button>
                    <span className="w-8 text-center text-sm font-semibold text-ink tabular-nums">
                      {item.quantity}
                    </span>
                    <button
                      type="button"
                      disabled={updateMutation.isPending}
                      onClick={() =>
                        updateMutation.mutate({
                          skuId: item.skuId,
                          quantity: item.quantity + 1,
                          selected: item.selected,
                        })
                      }
                      className="w-7 h-7 rounded-full flex items-center justify-center text-ink-secondary hover:bg-surface-muted cursor-pointer"
                      aria-label="增加数量"
                    >
                      <Plus className="w-3 h-3" />
                    </button>
                  </div>

                  <div className="w-24 text-right font-bold text-brand text-base tabular-nums">
                    {formatFen((item.displayPriceFen ?? 0) * item.quantity)}
                  </div>

                  <button
                    type="button"
                    disabled={removeMutation.isPending}
                    onClick={() => removeMutation.mutate(item.skuId)}
                    className="p-1.5 rounded-lg text-ink-muted hover:text-rose-600 hover:bg-rose-50 cursor-pointer"
                    title="移出购物车"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>

          {/* Sticky Summary Card */}
          <aside className="lg:col-span-4 lg:sticky lg:top-24 rounded-3xl border border-border-warm bg-surface p-6 shadow-card space-y-5">
            <h2 className="text-base font-bold text-ink">结算汇总</h2>

            <div className="space-y-2.5 text-sm">
              <div className="flex items-center justify-between text-ink-secondary">
                <span>已选商品</span>
                <span className="font-medium text-ink tabular-nums">
                  {selectedItems.length} 种 / 共 {selectedQty} 件
                </span>
              </div>
              <div className="flex items-center justify-between text-ink-secondary">
                <span>优惠券抵扣</span>
                <span className="text-xs text-ink-muted">结算页自动匹配</span>
              </div>
            </div>

            <div className="border-t border-border-subtle pt-4 flex items-baseline justify-between">
              <span className="text-sm font-medium text-ink">预计小计</span>
              <span className="text-2xl font-bold text-brand tabular-nums">
                {formatFen(selectedTotalFen)}
              </span>
            </div>

            <button
              type="button"
              disabled={selectedItems.length === 0}
              onClick={() => navigate('/shop/checkout')}
              className="w-full inline-flex items-center justify-center gap-2 rounded-full bg-brand hover:bg-brand-hover disabled:opacity-40 py-3 px-5 text-sm font-semibold text-white shadow-xs cursor-pointer"
            >
              去结算 ({selectedItems.length})
              <ArrowRight className="w-4 h-4" />
            </button>

            <div className="flex items-center gap-2 text-xs text-ink-muted pt-1">
              <ShieldCheck className="w-4 h-4 text-emerald-600 shrink-0" />
              <span>结算时由服务端实时核验价格、库存与优惠</span>
            </div>
          </aside>
        </div>
      )}
    </div>
  )
}
