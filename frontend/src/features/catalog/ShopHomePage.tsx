import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowRight,
  Package,
  PackageCheck,
  RefreshCw,
  Search,
  ShieldCheck,
  ShoppingCart,
  Sparkles,
  Ticket,
  Truck,
} from 'lucide-react'
import { Link, useNavigate } from 'react-router-dom'
import { cartApi, catalogApi, inventoryApi } from '../../shared/api/endpoints'
import { EmptyState } from '../../shared/components/ui/EmptyState'
import { ProductVisual } from '../../shared/components/ui/ProductVisual'
import { ProductCardSkeleton } from '../../shared/components/ui/Skeleton'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatFen } from '../../shared/utils/format'

type SortKey = 'default' | 'price_asc' | 'price_desc'

export function ShopHomePage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [keyword, setKeyword] = useState('')
  const [sortBy, setSortBy] = useState<SortKey>('default')
  const [selectedSkuByProduct, setSelectedSkuByProduct] = useState<Record<number, number>>({})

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
    mutationFn: ({ skuId }: { skuId: number; label: string }) => cartApi.addItem(skuId, 1),
    onSuccess: (_res, vars) => {
      queryClient.invalidateQueries({ queryKey: ['cart'] })
      toast.success(`已将「${vars.label}」加入购物车`, {
        actionLabel: '去购物车结算 →',
        actionTo: '/shop/cart',
      })
    },
    onError: (err) => {
      toast.error(err instanceof Error ? err.message : '加购失败')
    },
  })

  const filteredProducts = useMemo(() => {
    const q = keyword.trim().toLowerCase()
    const list = (productsQuery.data ?? []).filter((p) => {
      if (!q) return true
      return (
        p.name.toLowerCase().includes(q) ||
        (p.description ?? '').toLowerCase().includes(q) ||
        p.skus.some((s) => s.skuName.toLowerCase().includes(q))
      )
    })

    const minPrice = (skus: { priceFen: number }[]) =>
      skus.length > 0 ? Math.min(...skus.map((s) => s.priceFen)) : 0

    if (sortBy === 'price_asc') {
      return [...list].sort((a, b) => minPrice(a.skus) - minPrice(b.skus))
    }
    if (sortBy === 'price_desc') {
      return [...list].sort((a, b) => minPrice(b.skus) - minPrice(a.skus))
    }
    return list
  }, [productsQuery.data, keyword, sortBy])

  return (
    <div className="space-y-8">
      {/* Editorial Warm Hero Banner */}
      <section className="relative overflow-hidden rounded-3xl bg-gradient-to-br from-[#2B221D] via-[#3B2C23] to-[#593722] text-white px-6 py-8 sm:px-10 sm:py-10 shadow-card">
        <div className="absolute -right-16 -top-16 w-72 h-72 rounded-full bg-brand/30 blur-3xl pointer-events-none" />
        <div className="absolute right-24 -bottom-20 w-56 h-56 rounded-full bg-amber-400/15 blur-3xl pointer-events-none" />

        <div className="relative z-10 flex flex-col lg:flex-row lg:items-end justify-between gap-6">
          <div className="max-w-xl space-y-3">
            <div className="inline-flex items-center gap-1.5 rounded-full bg-white/10 border border-white/15 px-3 py-1 text-xs font-medium text-amber-200">
              <Sparkles className="w-3.5 h-3.5" />
              尚城精选 · 现代新零售体验
            </div>
            <h1 className="text-2xl sm:text-4xl font-bold tracking-tight leading-tight">
              精选好物，实时锁库直达
            </h1>
            <p className="text-sm sm:text-base text-stone-300 leading-relaxed">
              挑选心仪规格，叠加满减优惠券，体验从加购、幂等结算到支付履约与积分返还的完整交易闭环。
            </p>
            <div className="flex flex-wrap items-center gap-3 pt-2">
              <Link
                to="/shop/coupons"
                className="inline-flex items-center gap-2 rounded-full bg-brand hover:bg-brand-hover px-5 py-2.5 text-sm font-semibold text-white shadow-xs"
              >
                <Ticket className="w-4 h-4" />
                先领满减券
              </Link>
              <Link
                to="/shop/orders"
                className="inline-flex items-center gap-1.5 rounded-full bg-white/10 hover:bg-white/18 border border-white/15 px-5 py-2.5 text-sm font-medium text-white"
              >
                查看我的订单
                <ArrowRight className="w-4 h-4" />
              </Link>
            </div>
          </div>

          <div className="grid grid-cols-3 gap-3 sm:gap-4 lg:w-auto">
            <div className="rounded-2xl bg-white/8 border border-white/10 px-3.5 py-3 backdrop-blur-xs">
              <ShieldCheck className="w-4 h-4 text-amber-300 mb-1.5" />
              <div className="text-xs font-semibold">实时核价锁库</div>
              <div className="text-[11px] text-stone-300 mt-0.5">防超卖事务保障</div>
            </div>
            <div className="rounded-2xl bg-white/8 border border-white/10 px-3.5 py-3 backdrop-blur-xs">
              <Ticket className="w-4 h-4 text-amber-300 mb-1.5" />
              <div className="text-xs font-semibold">满减智能匹配</div>
              <div className="text-[11px] text-stone-300 mt-0.5">结算一键抵扣</div>
            </div>
            <div className="rounded-2xl bg-white/8 border border-white/10 px-3.5 py-3 backdrop-blur-xs">
              <Truck className="w-4 h-4 text-amber-300 mb-1.5" />
              <div className="text-xs font-semibold">全链路可追踪</div>
              <div className="text-[11px] text-stone-300 mt-0.5">物流售后一体化</div>
            </div>
          </div>
        </div>
      </section>

      {/* Search & Sort Toolbar */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="flex items-baseline gap-2.5">
          <h2 className="text-xl font-bold text-ink">在售商品</h2>
          {productsQuery.data && (
            <span className="text-xs font-medium text-ink-muted tabular-nums">
              共 {filteredProducts.length} 款
            </span>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <div className="relative flex-1 sm:w-64">
            <Search className="w-4 h-4 text-ink-muted absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              value={keyword}
              onChange={(e) => setKeyword(e.target.value)}
              placeholder="搜索商品名称或规格..."
              className="w-full rounded-full border border-border-warm bg-surface pl-9 pr-4 py-2 text-sm text-ink placeholder:text-ink-muted focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/15"
            />
          </div>

          <select
            value={sortBy}
            onChange={(e) => setSortBy(e.target.value as SortKey)}
            className="rounded-full border border-border-warm bg-surface px-3.5 py-2 text-sm text-ink-secondary focus:outline-none focus:border-brand cursor-pointer"
          >
            <option value="default">默认排序</option>
            <option value="price_asc">价格从低到高</option>
            <option value="price_desc">价格从高到低</option>
          </select>

          <button
            type="button"
            onClick={() => {
              productsQuery.refetch()
              inventoryQuery.refetch()
            }}
            className="inline-flex items-center gap-1.5 rounded-full border border-border-warm bg-surface px-3.5 py-2 text-sm font-medium text-ink-secondary hover:text-ink hover:border-stone-300 cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${productsQuery.isFetching ? 'animate-spin' : ''}`} />
            刷新
          </button>
        </div>
      </div>

      {/* Loading Skeleton */}
      {productsQuery.isLoading && (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
          <ProductCardSkeleton />
          <ProductCardSkeleton />
          <ProductCardSkeleton />
        </div>
      )}

      {/* Error */}
      {productsQuery.isError && (
        <div className="rounded-2xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-700">
          加载商品失败：{productsQuery.error instanceof Error ? productsQuery.error.message : '未知错误'}
        </div>
      )}

      {/* Empty */}
      {!productsQuery.isLoading && !productsQuery.isError && filteredProducts.length === 0 && (
        <EmptyState
          icon={<Package className="w-6 h-6" />}
          title={keyword.trim() ? '未找到匹配的商品' : '当前暂无上架商品'}
          description={
            keyword.trim()
              ? '试试更换关键词，或清空搜索查看全部精选在售商品。'
              : '可切换「管理员」身份并在运营管理台创建、上架商品并初始化库存。'
          }
          actionNode={
            keyword.trim() ? (
              <button
                type="button"
                onClick={() => setKeyword('')}
                className="rounded-full bg-brand hover:bg-brand-hover px-5 py-2 text-sm font-semibold text-white cursor-pointer"
              >
                清空搜索条件
              </button>
            ) : undefined
          }
        />
      )}

      {/* Product Grid */}
      {filteredProducts.length > 0 && (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
          {filteredProducts.map((product) => {
            const activeSkuId = selectedSkuByProduct[product.productId] ?? product.skus[0]?.skuId
            const activeSku = product.skus.find((s) => s.skuId === activeSkuId) ?? product.skus[0]
            const activeStock = activeSku ? stockBySku.get(activeSku.skuId) : undefined
            const soldOut = activeStock === 0

            return (
              <article
                key={product.productId}
                className="group rounded-3xl border border-border-warm bg-surface overflow-hidden shadow-card hover:shadow-card-hover hover:border-brand-border/80 transition flex flex-col"
              >
                <Link to={`/shop/products/${product.productId}`} className="block overflow-hidden">
                  <ProductVisual
                    productId={product.productId}
                    name={product.name}
                    tag={product.skus.length > 1 ? `${product.skus.length} 种规格` : '精选在售'}
                    className="h-44 w-full transition duration-300 group-hover:scale-[1.03]"
                  />
                </Link>

                <div className="p-5 flex-1 flex flex-col justify-between gap-4">
                  <div className="space-y-1.5">
                    <Link
                      to={`/shop/products/${product.productId}`}
                      className="block text-base font-bold text-ink group-hover:text-brand-strong line-clamp-1"
                    >
                      {product.name}
                    </Link>
                    <p className="text-xs text-ink-secondary line-clamp-2 leading-relaxed min-h-[2.25rem]">
                      {product.description || '尚城严选品质好物，点击查看详细规格与买家真实评价。'}
                    </p>
                  </div>

                  {/* SKU Quick Selector */}
                  {product.skus.length > 0 && (
                    <div className="space-y-2">
                      <div className="flex flex-wrap gap-1.5">
                        {product.skus.map((sku) => {
                          const isSelected = sku.skuId === activeSku?.skuId
                          const sStock = stockBySku.get(sku.skuId)
                          return (
                            <button
                              key={sku.skuId}
                              type="button"
                              onClick={() =>
                                setSelectedSkuByProduct((prev) => ({
                                  ...prev,
                                  [product.productId]: sku.skuId,
                                }))
                              }
                              className={`rounded-full px-2.5 py-1 text-xs font-medium border cursor-pointer ${
                                isSelected
                                  ? 'bg-brand-soft border-brand text-brand-strong'
                                  : 'bg-surface-muted/60 border-transparent text-ink-secondary hover:border-border-warm hover:text-ink'
                              }`}
                            >
                              {sku.skuName}
                              {sStock === 0 && ' (售罄)'}
                            </button>
                          )
                        })}
                      </div>
                    </div>
                  )}

                  {/* Price & Actions */}
                  <div className="pt-3 border-t border-border-subtle flex items-end justify-between gap-3">
                    <div>
                      <div className="text-xl font-bold text-brand tabular-nums leading-none">
                        {activeSku ? formatFen(activeSku.priceFen) : '—'}
                      </div>
                      <div className="inline-flex items-center gap-1 text-[11px] text-ink-muted mt-1.5 tabular-nums">
                        <PackageCheck className="w-3.5 h-3.5 text-emerald-600" />
                        {activeStock === undefined
                          ? '库存同步中'
                          : soldOut
                            ? '当前规格已售罄'
                            : `可售库存 ${activeStock}`}
                      </div>
                    </div>

                    <div className="flex items-center gap-1.5">
                      <Link
                        to={`/shop/products/${product.productId}`}
                        className="rounded-full border border-border-warm bg-surface hover:bg-surface-muted px-3 py-2 text-xs font-medium text-ink-secondary hover:text-ink"
                      >
                        详情
                      </Link>
                      {activeSku && (
                        <button
                          type="button"
                          disabled={quickAddMutation.isPending || soldOut}
                          title={soldOut ? '当前规格已售罄' : '加入购物车'}
                          onClick={() => {
                            if (!session) {
                              toast.info('请先登录后加入购物车')
                              navigate('/login', { state: { from: '/shop' } })
                              return
                            }
                            quickAddMutation.mutate({
                              skuId: activeSku.skuId,
                              label: `${product.name} · ${activeSku.skuName}`,
                            })
                          }}
                          className="inline-flex items-center gap-1.5 rounded-full bg-brand hover:bg-brand-hover disabled:opacity-40 px-3.5 py-2 text-xs font-semibold text-white shadow-xs cursor-pointer"
                        >
                          <ShoppingCart className="w-3.5 h-3.5" />
                          加购
                        </button>
                      )}
                    </div>
                  </div>
                </div>
              </article>
            )
          })}
        </div>
      )}
    </div>
  )
}
