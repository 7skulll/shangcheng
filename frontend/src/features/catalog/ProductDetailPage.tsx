import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowLeft,
  MessageSquareText,
  Minus,
  PackageCheck,
  Plus,
  RotateCcw,
  ShieldCheck,
  ShoppingCart,
  Star,
  Truck,
} from 'lucide-react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { cartApi, catalogApi, inventoryApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { EmptyState } from '../../shared/components/ui/EmptyState'
import { ProductVisual } from '../../shared/components/ui/ProductVisual'
import { Skeleton } from '../../shared/components/ui/Skeleton'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function ProductDetailPage() {
  const { productId } = useParams()
  const numericId = Number(productId)
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [selectedSkuId, setSelectedSkuId] = useState<number | null>(null)
  const [quantity, setQuantity] = useState(1)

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
      toast.success(`已将 ${quantity} 件「${activeSku?.skuName}」加入购物车`, {
        actionLabel: '前往购物车结算 →',
        actionTo: '/shop/cart',
      })
    },
    onError: (err) => {
      toast.error(err instanceof Error ? err.message : '加入购物车失败')
    },
  })

  if (productQuery.isLoading) {
    return (
      <div className="space-y-6">
        <Skeleton className="h-5 w-28" />
        <div className="rounded-3xl border border-border-warm bg-surface p-6 grid grid-cols-1 lg:grid-cols-12 gap-8 shadow-card">
          <Skeleton className="lg:col-span-5 h-80 rounded-2xl" />
          <div className="lg:col-span-7 space-y-4">
            <Skeleton className="h-8 w-2/3" />
            <Skeleton className="h-4 w-full" />
            <Skeleton className="h-20 w-full rounded-2xl" />
            <Skeleton className="h-12 w-48 rounded-full" />
          </div>
        </div>
      </div>
    )
  }

  if (productQuery.isError || !productQuery.data) {
    return (
      <div className="rounded-2xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-700">
        商品不存在或加载失败。
      </div>
    )
  }

  const product = productQuery.data
  const reviews = reviewsQuery.data?.items ?? []
  const avgRating =
    reviews.length > 0
      ? (reviews.reduce((sum, r) => sum + r.rating, 0) / reviews.length).toFixed(1)
      : null

  return (
    <div className="space-y-8">
      <Link
        to="/shop"
        className="inline-flex items-center gap-1.5 text-sm font-medium text-ink-secondary hover:text-brand-strong"
      >
        <ArrowLeft className="w-4 h-4" />
        返回精选首页
      </Link>

      {/* Main Product Showcase */}
      <div className="rounded-3xl border border-border-warm bg-surface p-5 sm:p-8 shadow-card grid grid-cols-1 lg:grid-cols-12 gap-8">
        {/* Visual Gallery */}
        <div className="lg:col-span-5">
          <ProductVisual
            productId={product.productId}
            name={product.name}
            size="lg"
            tag={product.status === 'ON_SALE' ? '官方严选' : undefined}
            className="w-full aspect-square rounded-2xl"
          />
        </div>

        {/* Info & Purchase Panel */}
        <div className="lg:col-span-7 flex flex-col justify-between gap-6">
          <div className="space-y-5">
            <div>
              <div className="flex flex-wrap items-center gap-2.5">
                <StatusBadge status={product.status} />
                {avgRating && (
                  <span className="inline-flex items-center gap-1 rounded-full bg-amber-50 border border-amber-200/80 px-2.5 py-0.5 text-xs font-semibold text-amber-800 tabular-nums">
                    <Star className="w-3 h-3 fill-amber-400 text-amber-400" />
                    {avgRating} ({reviews.length} 条评价)
                  </span>
                )}
              </div>
              <h1 className="text-2xl sm:text-3xl font-bold text-ink mt-2.5 tracking-tight">
                {product.name}
              </h1>
              <p className="text-sm text-ink-secondary mt-2 leading-relaxed">
                {product.description || '尚城严选品质好物，提供实时库存保障与完善售后服务。'}
              </p>
            </div>

            {/* Price Highlight Panel */}
            {activeSku && (
              <div className="rounded-2xl bg-brand-soft/70 border border-brand-border/70 px-5 py-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <div className="text-xs font-medium text-brand-strong/80">当前规格售价</div>
                  <div className="text-3xl font-bold text-brand tabular-nums mt-0.5">
                    {formatFen(activeSku.priceFen)}
                  </div>
                </div>
                <div className="text-right">
                  <div className="inline-flex items-center gap-1.5 rounded-full bg-white/85 border border-brand-border/60 px-3 py-1 text-xs font-medium text-ink tabular-nums">
                    <PackageCheck className="w-3.5 h-3.5 text-emerald-600" />
                    可售库存：{activeStock ?? '未初始化'}
                  </div>
                  <div className="text-[11px] text-ink-muted mt-1 font-mono">
                    SKU: {activeSku.skuCode}
                  </div>
                </div>
              </div>
            )}

            {/* SKU Selector */}
            <div className="space-y-2.5">
              <div className="text-xs font-semibold uppercase tracking-wider text-ink-muted">
                选择规格 ({product.skus.length})
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                {product.skus.map((sku) => {
                  const selected = sku.skuId === selectedSkuId
                  const stock = stockBySku.get(sku.skuId)
                  return (
                    <button
                      key={sku.skuId}
                      type="button"
                      onClick={() => setSelectedSkuId(sku.skuId)}
                      className={`rounded-2xl border px-4 py-3 text-left transition cursor-pointer ${
                        selected
                          ? 'border-brand bg-brand-soft/60 ring-2 ring-brand/15'
                          : 'border-border-warm bg-surface hover:border-stone-300'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className={`text-sm font-semibold ${selected ? 'text-brand-strong' : 'text-ink'}`}>
                          {sku.skuName}
                        </span>
                        <span className="text-sm font-bold text-brand tabular-nums">
                          {formatFen(sku.priceFen)}
                        </span>
                      </div>
                      <div className="text-xs text-ink-muted mt-1 tabular-nums">
                        {stock === undefined ? '库存查询中' : stock === 0 ? '已售罄' : `库存 ${stock} 件`}
                      </div>
                    </button>
                  )
                })}
              </div>
            </div>
          </div>

          {/* Quantity & CTA */}
          <div className="space-y-4 pt-4 border-t border-border-subtle">
            <div className="flex flex-wrap items-center gap-3">
              <div className="inline-flex items-center rounded-full border border-border-warm bg-surface p-1">
                <button
                  type="button"
                  onClick={() => setQuantity((q) => Math.max(1, q - 1))}
                  className="w-8 h-8 rounded-full flex items-center justify-center text-ink-secondary hover:bg-surface-muted hover:text-ink cursor-pointer"
                  aria-label="减少数量"
                >
                  <Minus className="w-3.5 h-3.5" />
                </button>
                <span className="w-10 text-center text-sm font-semibold text-ink tabular-nums">
                  {quantity}
                </span>
                <button
                  type="button"
                  onClick={() => setQuantity((q) => q + 1)}
                  className="w-8 h-8 rounded-full flex items-center justify-center text-ink-secondary hover:bg-surface-muted hover:text-ink cursor-pointer"
                  aria-label="增加数量"
                >
                  <Plus className="w-3.5 h-3.5" />
                </button>
              </div>

              <button
                type="button"
                disabled={addMutation.isPending || activeStock === 0 || !activeSku}
                onClick={() => {
                  if (!session) {
                    toast.info('请先登录后加入购物车')
                    navigate('/login', { state: { from: `/shop/products/${product.productId}` } })
                    return
                  }
                  addMutation.mutate()
                }}
                className="flex-1 min-w-44 inline-flex items-center justify-center gap-2 rounded-full bg-brand hover:bg-brand-hover disabled:opacity-40 px-6 py-3 text-sm font-semibold text-white shadow-xs cursor-pointer"
              >
                <ShoppingCart className="w-4 h-4" />
                {activeStock === 0
                  ? '当前规格已售罄'
                  : addMutation.isPending
                    ? '正在加入...'
                    : '加入购物车'}
              </button>

              <Link
                to="/shop/cart"
                className="inline-flex items-center justify-center rounded-full border border-border-warm bg-surface hover:bg-surface-muted px-5 py-3 text-sm font-semibold text-ink"
              >
                去购物车
              </Link>
            </div>

            <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-xs text-ink-muted">
              <span className="inline-flex items-center gap-1.5">
                <ShieldCheck className="w-3.5 h-3.5 text-emerald-600" />
                下单实时核价预占库存
              </span>
              <span className="inline-flex items-center gap-1.5">
                <Truck className="w-3.5 h-3.5 text-brand" />
                支持全程物流追踪
              </span>
              <span className="inline-flex items-center gap-1.5">
                <RotateCcw className="w-3.5 h-3.5 text-amber-600" />
                支持仅退款与退货退款
              </span>
            </div>
          </div>
        </div>
      </div>

      {/* Product Reviews */}
      <section className="rounded-3xl border border-border-warm bg-surface p-6 sm:p-8 shadow-card space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border-subtle pb-4">
          <div className="flex items-center gap-2.5">
            <h2 className="text-lg font-bold text-ink">商品评价</h2>
            <span className="rounded-full bg-surface-muted px-2.5 py-0.5 text-xs font-semibold text-ink-secondary tabular-nums">
              {reviews.length}
            </span>
          </div>
          {avgRating && (
            <div className="flex items-center gap-1.5 text-sm font-semibold text-amber-700 tabular-nums">
              <Star className="w-4 h-4 fill-amber-400 text-amber-400" />
              综合评分 {avgRating} / 5.0
            </div>
          )}
        </div>

        {reviews.length === 0 ? (
          <EmptyState
            icon={<MessageSquareText className="w-6 h-6" />}
            title="暂无买家评价"
            description="确认收货后，可在「我的订单 → 订单详情」中为已购商品打分并发表使用体验。"
          />
        ) : (
          <div className="divide-y divide-border-subtle">
            {reviews.map((review) => (
              <div key={review.reviewId} className="py-4 first:pt-0 last:pb-0 space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-2.5">
                    <div className="flex items-center gap-0.5">
                      {Array.from({ length: 5 }).map((_, i) => (
                        <Star
                          key={i}
                          className={`w-3.5 h-3.5 ${
                            i < review.rating
                              ? 'fill-amber-400 text-amber-400'
                              : 'text-stone-200 fill-stone-200'
                          }`}
                        />
                      ))}
                    </div>
                    <span className="rounded-full bg-surface-muted px-2.5 py-0.5 text-[11px] font-medium text-ink-secondary">
                      {review.skuName}
                    </span>
                  </div>
                  <span className="text-xs text-ink-muted tabular-nums">
                    {formatDateTime(review.createdAt)}
                  </span>
                </div>
                <p className="text-sm text-ink leading-relaxed">
                  {review.content || '用户未填写文字评价'}
                </p>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  )
}
