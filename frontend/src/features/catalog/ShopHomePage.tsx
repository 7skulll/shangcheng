import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRight, PackageCheck, RefreshCw, ShoppingCart } from 'lucide-react'
import { Link } from 'react-router-dom'
import { cartApi, catalogApi, inventoryApi } from '../../shared/api/endpoints'
import { useAuthStore } from '../../shared/store/authStore'
import { formatFen } from '../../shared/utils/format'

export function ShopHomePage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

  const productsQuery = useQuery({
    queryKey: ['products', 'on-sale'],
    queryFn: () => catalogApi.listOnSale(0, 20),
  })

  const allSkuIds = useMemo(
    () => (productsQuery.data ?? []).flatMap((p) => p.skus.map((s) => s.skuId)),
    [productsQuery.data],
  )

  const inventoryQuery = useQuery({
    queryKey: ['inventory', allSkuIds],
    queryFn: () => inventoryApi.getBatch(allSkuIds),
    enabled: allSkuIds.length > 0,
  })

  const stockBySku = useMemo(() => {
    const map = new Map<number, number>()
    for (const item of inventoryQuery.data ?? []) {
      map.set(item.skuId, item.availableQty)
    }
    return map
  }, [inventoryQuery.data])

  const quickAddMutation = useMutation({
    mutationFn: (skuId: number) => cartApi.addItem(skuId, 1),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['cart'] })
      setNotice({ type: 'ok', text: '已加入购物车，可前往购物车结算。' })
    },
    onError: (err) => {
      setNotice({ type: 'err', text: err instanceof Error ? err.message : '加购失败' })
    },
  })

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">在售商品</h1>
          <p className="text-sm text-slate-500 mt-1">选择商品查看详情、实时库存并一键加入购物车</p>
        </div>
        <button
          type="button"
          onClick={() => {
            productsQuery.refetch()
            inventoryQuery.refetch()
          }}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw className="w-4 h-4" />
          刷新
        </button>
      </div>

      {notice && (
        <div
          className={`rounded-lg border px-4 py-3 text-sm flex items-center justify-between ${
            notice.type === 'ok'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-700'
          }`}
        >
          <span>{notice.text}</span>
          {notice.type === 'ok' && (
            <Link to="/shop/cart" className="font-semibold underline">
              去购物车 →
            </Link>
          )}
        </div>
      )}

      {productsQuery.isLoading && (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          正在加载商品列表...
        </div>
      )}

      {productsQuery.isError && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-700">
          加载商品失败：{productsQuery.error instanceof Error ? productsQuery.error.message : '未知错误'}
        </div>
      )}

      {productsQuery.data && productsQuery.data.length === 0 && (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          当前暂无上架商品。请切换「管理员」身份并在管理台创建、上架商品。
        </div>
      )}

      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
        {(productsQuery.data ?? []).map((product) => (
          <div
            key={product.productId}
            className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs hover:border-sky-300 transition flex flex-col justify-between gap-4"
          >
            <div>
              <div className="flex items-start justify-between gap-2">
                <Link
                  to={`/shop/products/${product.productId}`}
                  className="font-semibold text-slate-900 hover:text-sky-700 text-base"
                >
                  {product.name}
                </Link>
                <span className="rounded bg-emerald-50 text-emerald-700 text-xs font-medium px-2 py-0.5 shrink-0">
                  在售
                </span>
              </div>
              <p className="text-sm text-slate-500 mt-1 line-clamp-2">{product.description || '暂无简介'}</p>
            </div>

            <div className="space-y-2 border-t border-slate-100 pt-3">
              {product.skus.map((sku) => {
                const avail = stockBySku.get(sku.skuId)
                return (
                  <div key={sku.skuId} className="flex items-center justify-between gap-2 text-sm">
                    <div className="min-w-0">
                      <div className="text-slate-700 truncate">{sku.skuName}</div>
                      <div className="inline-flex items-center gap-1 text-xs text-slate-400">
                        <PackageCheck className="w-3.5 h-3.5" />
                        库存 {avail ?? '—'}
                      </div>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      <span className="font-semibold text-sky-700">{formatFen(sku.priceFen)}</span>
                      <button
                        type="button"
                        disabled={!session || quickAddMutation.isPending || avail === 0}
                        title={!session ? '请先在顶部切换买家身份' : '加入购物车'}
                        onClick={() => quickAddMutation.mutate(sku.skuId)}
                        className="inline-flex items-center gap-1 rounded-lg bg-sky-600 hover:bg-sky-500 disabled:opacity-40 px-2.5 py-1 text-xs font-medium text-white cursor-pointer"
                      >
                        <ShoppingCart className="w-3.5 h-3.5" />
                        加购
                      </button>
                    </div>
                  </div>
                )
              })}
            </div>

            <Link
              to={`/shop/products/${product.productId}`}
              className="inline-flex items-center justify-center gap-1 rounded-lg border border-slate-200 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
            >
              查看详情与评价
              <ArrowRight className="w-3.5 h-3.5" />
            </Link>
          </div>
        ))}
      </div>
    </div>
  )
}
