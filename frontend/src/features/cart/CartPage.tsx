import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ShoppingBag, Trash2 } from 'lucide-react'
import { Link, useNavigate } from 'react-router-dom'
import { cartApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { useAuthStore } from '../../shared/store/authStore'
import { formatFen } from '../../shared/utils/format'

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
  })

  const removeMutation = useMutation({
    mutationFn: (skuId: number) => cartApi.removeItem(skuId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['cart'] }),
  })

  const clearMutation = useMutation({
    mutationFn: () => cartApi.clear(),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['cart'] }),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看购物车需要登录买家身份" />
  }

  const items = cartQuery.data?.items ?? []
  const selectedItems = items.filter((item) => item.selected && item.sellable)
  const selectedTotalFen = selectedItems.reduce(
    (sum, item) => sum + (item.displayPriceFen ?? 0) * item.quantity,
    0,
  )

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">购物车</h1>
          <p className="text-sm text-slate-500 mt-1">
            每条商品携带 <code>version</code> 版本号，结算时服务端校验防并发误清
          </p>
        </div>
        {items.length > 0 && (
          <button
            type="button"
            disabled={clearMutation.isPending}
            onClick={() => clearMutation.mutate()}
            className="text-sm text-rose-600 hover:underline cursor-pointer"
          >
            清空购物车
          </button>
        )}
      </div>

      {cartQuery.isLoading && (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-sm text-slate-500">加载购物车中...</div>
      )}

      {!cartQuery.isLoading && items.length === 0 && (
        <div className="rounded-xl border border-slate-200 bg-white p-10 text-center space-y-3">
          <ShoppingBag className="w-8 h-8 text-slate-300 mx-auto" />
          <div className="text-sm text-slate-500">购物车空空如也</div>
          <Link
            to="/shop"
            className="inline-flex items-center rounded-lg bg-sky-600 px-4 py-2 text-sm font-medium text-white hover:bg-sky-500"
          >
            去逛逛商品
          </Link>
        </div>
      )}

      {items.length > 0 && (
        <div className="space-y-4">
          <div className="rounded-xl border border-slate-200 bg-white divide-y divide-slate-100">
            {items.map((item) => (
              <div key={item.skuId} className="p-4 flex flex-wrap items-center justify-between gap-4">
                <div className="flex items-center gap-3 min-w-0">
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
                    className="w-4 h-4 accent-sky-600 cursor-pointer"
                  />
                  <div>
                    <div className="font-medium text-slate-900">
                      {item.productName}{' '}
                      <span className="text-sm font-normal text-slate-500">· {item.skuName}</span>
                    </div>
                    <div className="text-xs text-slate-400 mt-0.5 flex items-center gap-2">
                      <span>SKU #{item.skuId}</span>
                      <span>v{item.version}</span>
                      {!item.sellable && <span className="text-rose-500 font-medium">已下架/不可售</span>}
                    </div>
                  </div>
                </div>

                <div className="flex items-center gap-4">
                  <div className="text-sm font-semibold text-sky-700">
                    {formatFen(item.displayPriceFen)}
                  </div>

                  <div className="inline-flex items-center rounded-lg border border-slate-200">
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
                      className="px-2.5 py-1 text-sm hover:bg-slate-50 disabled:opacity-40 cursor-pointer"
                    >
                      -
                    </button>
                    <span className="px-3 py-1 text-sm">{item.quantity}</span>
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
                      className="px-2.5 py-1 text-sm hover:bg-slate-50 cursor-pointer"
                    >
                      +
                    </button>
                  </div>

                  <div className="w-24 text-right font-semibold text-slate-900 text-sm">
                    {formatFen((item.displayPriceFen ?? 0) * item.quantity)}
                  </div>

                  <button
                    type="button"
                    disabled={removeMutation.isPending}
                    onClick={() => removeMutation.mutate(item.skuId)}
                    className="p-1.5 text-slate-400 hover:text-rose-600 cursor-pointer"
                    title="删除"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>

          <div className="rounded-xl border border-slate-200 bg-white p-5 flex flex-wrap items-center justify-between gap-4">
            <div className="text-sm text-slate-600">
              已选 <strong>{selectedItems.length}</strong> 种商品，预计商品小计：
              <span className="text-xl font-bold text-sky-700 ml-2">{formatFen(selectedTotalFen)}</span>
            </div>
            <button
              type="button"
              disabled={selectedItems.length === 0}
              onClick={() => navigate('/shop/checkout')}
              className="rounded-lg bg-sky-600 hover:bg-sky-500 disabled:opacity-40 px-6 py-2.5 text-sm font-semibold text-white cursor-pointer"
            >
              去结算 ({selectedItems.length})
            </button>
          </div>
        </div>
      )}
    </div>
  )
}
