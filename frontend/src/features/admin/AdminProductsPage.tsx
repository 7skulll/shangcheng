import { FormEvent, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ChevronDown, Plus, RefreshCw, Search } from 'lucide-react'
import { catalogApi, inventoryApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { ProductVisual } from '../../shared/components/ui/ProductVisual'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { toast } from '../../shared/store/toastStore'
import { formatFen } from '../../shared/utils/format'

const PRODUCT_TABS = [
  { key: '', label: '全部状态' },
  { key: 'ON_SALE', label: '在售' },
  { key: 'DRAFT', label: '草稿' },
  { key: 'OFF_SALE', label: '已下架' },
]

export function AdminProductsPage() {
  const queryClient = useQueryClient()
  const [showCreate, setShowCreate] = useState(true)
  const [statusFilter, setStatusFilter] = useState('')
  const [keyword, setKeyword] = useState('')

  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [skuCode, setSkuCode] = useState('')
  const [skuName, setSkuName] = useState('标准版')
  const [priceYuan, setPriceYuan] = useState('99.00')
  const [stockInputs, setStockInputs] = useState<Record<number, string>>({})

  const productsQuery = useQuery({
    queryKey: ['admin', 'products'],
    queryFn: () => catalogApi.listAdminProducts(undefined, 0, 50),
  })

  const allSkuIds = useMemo(
    () => (productsQuery.data ?? []).flatMap((p) => p.skus.map((s) => s.skuId)),
    [productsQuery.data],
  )

  const inventoryQuery = useQuery({
    queryKey: ['inventory', 'admin', allSkuIds],
    queryFn: () => inventoryApi.getBatch(allSkuIds),
    enabled: allSkuIds.length > 0,
  })

  const invBySku = useMemo(() => {
    const map = new Map<number, { available: number; reserved: number; sold: number }>()
    for (const item of inventoryQuery.data ?? []) {
      map.set(item.skuId, {
        available: item.availableQty,
        reserved: item.reservedQty,
        sold: item.soldQty,
      })
    }
    return map
  }, [inventoryQuery.data])

  const createMutation = useMutation({
    mutationFn: () => {
      const priceFen = Math.round(Number(priceYuan) * 100)
      if (!Number.isFinite(priceFen) || priceFen < 0) throw new Error('请输入有效价格')
      const code = skuCode.trim() || `SKU-${Date.now().toString().slice(-6)}`
      return catalogApi.createProduct({
        name: name.trim(),
        description: description.trim(),
        skus: [{ skuCode: code, skuName: skuName.trim() || '默认规格', priceFen }],
      })
    },
    onSuccess: (p) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'products'] })
      setName('')
      setDescription('')
      setSkuCode('')
      toast.success(`已创建商品 #${p.productId}（${p.name}），请设置库存并点击上架`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '创建商品失败'),
  })

  const publishMutation = useMutation({
    mutationFn: ({ id, publish }: { id: number; publish: boolean }) =>
      publish ? catalogApi.publishProduct(id) : catalogApi.unpublishProduct(id),
    onSuccess: (p) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'products'] })
      queryClient.invalidateQueries({ queryKey: ['products'] })
      toast.success(`商品 #${p.productId} 已${p.status === 'ON_SALE' ? '上架' : '下架'}`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '更新状态失败'),
  })

  const initStockMutation = useMutation({
    mutationFn: ({ skuId, qty }: { skuId: number; qty: number }) =>
      inventoryApi.initDevInventory(skuId, qty),
    onSuccess: (snap) => {
      queryClient.invalidateQueries({ queryKey: ['inventory'] })
      toast.success(`SKU #${snap.skuId} 可售库存已更新为 ${snap.availableQty}`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '初始化库存失败'),
  })

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    if (!name.trim()) {
      toast.error('请填写商品名称')
      return
    }
    createMutation.mutate()
  }

  const filteredProducts = useMemo(() => {
    const q = keyword.trim().toLowerCase()
    return (productsQuery.data ?? []).filter((p) => {
      if (statusFilter && p.status !== statusFilter) return false
      if (!q) return true
      return (
        p.name.toLowerCase().includes(q) ||
        p.skus.some((s) => s.skuName.toLowerCase().includes(q) || s.skuCode.toLowerCase().includes(q))
      )
    })
  }, [productsQuery.data, statusFilter, keyword])

  const inputClass =
    'rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/15'

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">商品与库存管理</h1>
          <p className="text-sm text-slate-500 mt-1">维护商品 SKU、上下架状态与实时可售库存</p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setShowCreate((v) => !v)}
            className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 px-3.5 py-2 text-sm font-semibold text-white shadow-2xs cursor-pointer"
          >
            <Plus className="w-4 h-4" />
            新增商品
            <ChevronDown className={`w-3.5 h-3.5 transition-transform ${showCreate ? 'rotate-180' : ''}`} />
          </button>
          <button
            type="button"
            onClick={() => {
              productsQuery.refetch()
              inventoryQuery.refetch()
            }}
            className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${productsQuery.isFetching ? 'animate-spin' : ''}`} />
            刷新
          </button>
        </div>
      </div>

      {/* Create form */}
      {showCreate && (
        <form
          onSubmit={handleSubmit}
          className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs space-y-4"
        >
          <div className="flex items-center justify-between">
            <div className="text-sm font-semibold text-slate-900">新建商品（草稿态，创建后请设置库存并上架）</div>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
            <div>
              <label className="block text-xs font-medium text-slate-500 mb-1">商品名称 *</label>
              <input
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="例如：陶瓷手冲咖啡杯"
                className={`w-full ${inputClass}`}
              />
            </div>
            <div className="md:col-span-2">
              <label className="block text-xs font-medium text-slate-500 mb-1">商品简介</label>
              <input
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="一句话卖点描述"
                className={`w-full ${inputClass}`}
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-500 mb-1">规格名称</label>
              <input
                value={skuName}
                onChange={(e) => setSkuName(e.target.value)}
                placeholder="如 128G 黑色"
                className={`w-full ${inputClass}`}
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-500 mb-1">SKU 编码</label>
              <input
                value={skuCode}
                onChange={(e) => setSkuCode(e.target.value)}
                placeholder="留空自动生成"
                className={`w-full ${inputClass}`}
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-500 mb-1">售价（元）</label>
              <div className="flex gap-2">
                <input
                  value={priceYuan}
                  onChange={(e) => setPriceYuan(e.target.value)}
                  placeholder="99.00"
                  className={`flex-1 min-w-0 tabular-nums ${inputClass}`}
                />
                <button
                  type="submit"
                  disabled={createMutation.isPending}
                  className="rounded-xl bg-slate-900 hover:bg-slate-800 disabled:opacity-50 px-4 py-2 text-sm font-semibold text-white cursor-pointer shrink-0"
                >
                  {createMutation.isPending ? '创建中...' : '创建'}
                </button>
              </div>
            </div>
          </div>
        </form>
      )}

      {/* Filter Bar */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-1.5">
          {PRODUCT_TABS.map((tab) => (
            <button
              key={tab.key || 'ALL'}
              type="button"
              onClick={() => setStatusFilter(tab.key)}
              className={`rounded-full px-3.5 py-1.5 text-xs font-medium cursor-pointer transition ${
                statusFilter === tab.key
                  ? 'bg-indigo-600 text-white shadow-2xs'
                  : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-50'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
        <div className="relative w-full sm:w-64">
          <Search className="w-3.5 h-3.5 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            placeholder="搜索商品名称 / SKU 编码..."
            className="w-full rounded-xl border border-slate-200 bg-white pl-8 pr-3 py-1.5 text-xs text-slate-800 focus:outline-none focus:border-indigo-500"
          />
        </div>
      </div>

      {/* Product list */}
      {productsQuery.isLoading ? (
        <ListCardSkeleton rows={3} />
      ) : (
        <div className="space-y-4">
          {filteredProducts.map((p) => (
            <div
              key={p.productId}
              className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs space-y-4"
            >
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-3 min-w-0">
                  <ProductVisual
                    productId={p.productId}
                    name={p.name}
                    size="sm"
                    className="w-11 h-11 rounded-xl shrink-0"
                  />
                  <div className="min-w-0">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="font-semibold text-slate-900">{p.name}</span>
                      <span className="text-xs text-slate-400 font-mono">#{p.productId}</span>
                      <StatusBadge status={p.status} />
                    </div>
                    {p.description && (
                      <div className="text-xs text-slate-500 mt-0.5 truncate max-w-xl">
                        {p.description}
                      </div>
                    )}
                  </div>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                  {p.status !== 'ON_SALE' ? (
                    <button
                      type="button"
                      disabled={publishMutation.isPending}
                      onClick={() => publishMutation.mutate({ id: p.productId, publish: true })}
                      className="rounded-xl bg-emerald-600 hover:bg-emerald-500 px-3.5 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      上架销售
                    </button>
                  ) : (
                    <button
                      type="button"
                      disabled={publishMutation.isPending}
                      onClick={() => publishMutation.mutate({ id: p.productId, publish: false })}
                      className="rounded-xl border border-slate-200 hover:bg-slate-50 px-3.5 py-1.5 text-xs font-medium text-slate-700 cursor-pointer"
                    >
                      下架
                    </button>
                  )}
                </div>
              </div>

              <div className="rounded-xl border border-slate-100 bg-slate-50/60 divide-y divide-slate-100">
                {p.skus.map((sku) => {
                  const inv = invBySku.get(sku.skuId)
                  const qtyStr = stockInputs[sku.skuId] ?? '50'
                  return (
                    <div
                      key={sku.skuId}
                      className="px-4 py-3 flex flex-wrap items-center justify-between gap-3 text-sm"
                    >
                      <div className="flex flex-wrap items-center gap-2.5">
                        <span className="font-medium text-slate-800">{sku.skuName}</span>
                        <span className="text-xs text-slate-400 font-mono">
                          #{sku.skuId} · {sku.skuCode}
                        </span>
                        <span className="font-bold text-indigo-700 tabular-nums">
                          {formatFen(sku.priceFen)}
                        </span>
                      </div>

                      <div className="flex flex-wrap items-center gap-2 text-xs">
                        <div className="inline-flex items-center gap-1.5 rounded-lg bg-white border border-slate-200 px-2.5 py-1 tabular-nums">
                          <span className="text-slate-500">可售</span>
                          <strong className="text-emerald-700">{inv?.available ?? '未初始化'}</strong>
                          <span className="text-slate-300">|</span>
                          <span className="text-slate-500">预占</span>
                          <strong className="text-amber-700">{inv?.reserved ?? 0}</strong>
                          <span className="text-slate-300">|</span>
                          <span className="text-slate-500">已售</span>
                          <strong className="text-slate-800">{inv?.sold ?? 0}</strong>
                        </div>

                        <input
                          value={qtyStr}
                          onChange={(e) =>
                            setStockInputs((prev) => ({ ...prev, [sku.skuId]: e.target.value }))
                          }
                          className="w-16 rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-xs tabular-nums focus:outline-none focus:border-indigo-500"
                        />
                        <button
                          type="button"
                          disabled={initStockMutation.isPending}
                          onClick={() =>
                            initStockMutation.mutate({
                              skuId: sku.skuId,
                              qty: Math.max(0, Number(qtyStr) || 0),
                            })
                          }
                          className="rounded-lg bg-slate-800 hover:bg-slate-700 px-3 py-1 text-xs font-medium text-white cursor-pointer"
                        >
                          设置库存
                        </button>
                      </div>
                    </div>
                  )
                })}
              </div>
            </div>
          ))}

          {filteredProducts.length === 0 && (
            <div className="rounded-2xl border border-slate-200 bg-white p-10 text-center text-sm text-slate-400">
              暂无符合条件的商品
            </div>
          )}
        </div>
      )}
    </div>
  )
}
