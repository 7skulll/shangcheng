import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, PackageCheck, ShoppingCart, Star } from 'lucide-react'
import { Link, useParams } from 'react-router-dom'
import { cartApi, catalogApi, inventoryApi } from '../../shared/api/endpoints'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function ProductDetailPage() {
  const { productId } = useParams()
  const numericId = Number(productId)
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()

  const [selectedSkuId, setSelectedSkuId] = useState<number | null>(null)
  const [quantity, setQuantity] = useState(1)
  const [message, setMessage] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

  const productQuery = useQuery({
    queryKey: ['product', numericId],
    queryFn: () => catalogApi.getDetail(numericId),
    enabled: Number.isFinite(numericId) && numericId > 0,
  })

  const skuIds = useMemo(
    () => (productQuery.data?.skus ?? []).map((s) => s.skuId),
    [productQuery.data],
  )

  const inventoryQuery = useQuery({
    queryKey: ['inventory', skuIds],
    queryFn: () => inventoryApi.getBatch(skuIds),
    enabled: skuIds.length > 0,
  })

  const reviewsQuery = useQuery({
    queryKey: ['product-reviews', numericId],
    queryFn: () => catalogApi.listReviews(numericId),
    enabled: Number.isFinite(numericId) && numericId > 0,
  })

  useEffect(() => {
    if (productQuery.data && productQuery.data.skus.length > 0 && selectedSkuId === null) {
      setSelectedSkuId(productQuery.data.skus[0].skuId)
    }
  }, [productQuery.data, selectedSkuId])

  const stockBySku = useMemo(() => {
    const map = new Map<number, number>()
    for (const item of inventoryQuery.data ?? []) {
      map.set(item.skuId, item.availableQty)
    }
    return map
  }, [inventoryQuery.data])

  const activeSku = productQuery.data?.skus.find((s) => s.skuId === selectedSkuId) ?? null
  const activeStock = activeSku ? stockBySku.get(activeSku.skuId) : undefined

  const addMutation = useMutation({
    mutationFn: () => {
      if (!activeSku) throw new Error('请选择规格')
      return cartApi.addItem(activeSku.skuId, quantity)
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['cart'] })
      setMessage({ type: 'ok', text: `已将 ${quantity} 件「${activeSku?.skuName}」加入购物车` })
    },
    onError: (err) => {
      setMessage({ type: 'err', text: err instanceof Error ? err.message : '加入购物车失败' })
    },
  })

  if (productQuery.isLoading) {
    return <div className="rounded-xl border border-slate-200 bg-white p-8 text-sm text-slate-500">加载商品详情中...</div>
  }

  if (productQuery.isError || !productQuery.data) {
    return (
      <div className="rounded-xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-700">
        商品不存在或加载失败。
      </div>
    )
  }

  const product = productQuery.data

  return (
    <div className="space-y-6">
      <Link to="/shop" className="inline-flex items-center gap-1 text-sm text-slate-600 hover:text-slate-900">
        <ArrowLeft className="w-4 h-4" />
        返回商品列表
      </Link>

      <div className="rounded-xl border border-slate-200 bg-white p-6 space-y-6">
        <div>
          <div className="flex items-center gap-2">
            <h1 className="text-2xl font-bold text-slate-900">{product.name}</h1>
            <span className="rounded bg-emerald-50 text-emerald-700 text-xs font-medium px-2 py-0.5">
              {product.status}
            </span>
          </div>
          <p className="text-sm text-slate-600 mt-2">{product.description || '暂无商品描述'}</p>
        </div>

        <div className="space-y-3">
          <div className="text-sm font-medium text-slate-700">选择规格（SKU）</div>
          <div className="flex flex-wrap gap-2">
            {product.skus.map((sku) => {
              const selected = sku.skuId === selectedSkuId
              const stock = stockBySku.get(sku.skuId)
              return (
                <button
                  key={sku.skuId}
                  type="button"
                  onClick={() => setSelectedSkuId(sku.skuId)}
                  className={`rounded-lg border px-4 py-2 text-left text-sm transition cursor-pointer ${
                    selected
                      ? 'border-sky-600 bg-sky-50 text-sky-900'
                      : 'border-slate-200 bg-white text-slate-700 hover:border-slate-300'
                  }`}
                >
                  <div className="font-medium">{sku.skuName}</div>
                  <div className="text-xs text-slate-500 mt-0.5 flex items-center gap-2">
                    <span className="font-semibold text-sky-700">{formatFen(sku.priceFen)}</span>
                    <span>库存 {stock ?? '—'}</span>
                  </div>
                </button>
              )
            })}
          </div>
        </div>

        {activeSku && (
          <div className="flex flex-wrap items-center justify-between gap-4 border-t border-slate-100 pt-5">
            <div className="space-y-1">
              <div className="text-2xl font-bold text-sky-700">{formatFen(activeSku.priceFen)}</div>
              <div className="inline-flex items-center gap-1 text-xs text-slate-500">
                <PackageCheck className="w-3.5 h-3.5" />
                当前可售库存：{activeStock ?? '未初始化'}
              </div>
            </div>

            <div className="flex items-center gap-3">
              <div className="inline-flex items-center rounded-lg border border-slate-200">
                <button
                  type="button"
                  onClick={() => setQuantity((q) => Math.max(1, q - 1))}
                  className="px-3 py-1.5 text-sm font-medium hover:bg-slate-50 cursor-pointer"
                >
                  -
                </button>
                <span className="px-4 py-1.5 text-sm font-medium">{quantity}</span>
                <button
                  type="button"
                  onClick={() => setQuantity((q) => q + 1)}
                  className="px-3 py-1.5 text-sm font-medium hover:bg-slate-50 cursor-pointer"
                >
                  +
                </button>
              </div>

              <button
                type="button"
                disabled={!session || addMutation.isPending || activeStock === 0}
                onClick={() => addMutation.mutate()}
                className="inline-flex items-center gap-2 rounded-lg bg-sky-600 hover:bg-sky-500 disabled:opacity-40 px-5 py-2 text-sm font-semibold text-white cursor-pointer"
              >
                <ShoppingCart className="w-4 h-4" />
                {session ? '加入购物车' : '请先切换买家身份'}
              </button>
            </div>
          </div>
        )}

        {message && (
          <div
            className={`rounded-lg border px-4 py-3 text-sm flex items-center justify-between ${
              message.type === 'ok'
                ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
                : 'border-rose-200 bg-rose-50 text-rose-700'
            }`}
          >
            <span>{message.text}</span>
            {message.type === 'ok' && (
              <Link to="/shop/cart" className="font-semibold underline">
                前往购物车结算 →
              </Link>
            )}
          </div>
        )}
      </div>

      <div className="rounded-xl border border-slate-200 bg-white p-6 space-y-4">
        <h2 className="text-lg font-semibold text-slate-900">
          商品评价 ({reviewsQuery.data?.items.length ?? 0})
        </h2>
        {(reviewsQuery.data?.items.length ?? 0) === 0 ? (
          <p className="text-sm text-slate-500">暂无评价，确认收货后可在订单详情中发表评价。</p>
        ) : (
          <div className="divide-y divide-slate-100">
            {reviewsQuery.data?.items.map((review) => (
              <div key={review.reviewId} className="py-3 space-y-1">
                <div className="flex items-center justify-between text-xs text-slate-500">
                  <span className="inline-flex items-center gap-1 text-amber-500 font-medium">
                    <Star className="w-3.5 h-3.5 fill-amber-400" />
                    {review.rating} 分 · {review.skuName}
                  </span>
                  <span>{formatDateTime(review.createdAt)}</span>
                </div>
                <p className="text-sm text-slate-800">{review.content || '用户未填写文字评价'}</p>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  )
}
