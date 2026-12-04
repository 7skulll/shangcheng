import { FormEvent, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus, RefreshCw } from 'lucide-react'
import { catalogApi, inventoryApi } from '../../shared/api/endpoints'
import { formatFen } from '../../shared/utils/format'

export function AdminProductsPage() {
  const queryClient = useQueryClient()
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [skuCode, setSkuCode] = useState('')
  const [skuName, setSkuName] = useState('标准版')
  const [priceYuan, setPriceYuan] = useState('99.00')
  const [stockInputs, setStockInputs] = useState<Record<number, string>>({})
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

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
      setNotice({ type: 'ok', text: `已创建商品 #${p.productId}（${p.name}），请初始化库存并点击上架。` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '创建商品失败' }),
  })

  const publishMutation = useMutation({
    mutationFn: ({ id, publish }: { id: number; publish: boolean }) =>
      publish ? catalogApi.publishProduct(id) : catalogApi.unpublishProduct(id),
    onSuccess: (p) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'products'] })
      queryClient.invalidateQueries({ queryKey: ['products'] })
      setNotice({ type: 'ok', text: `商品 #${p.productId} 状态已更新为 ${p.status}` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '更新状态失败' }),
  })

  const initStockMutation = useMutation({
    mutationFn: ({ skuId, qty }: { skuId: number; qty: number }) =>
      inventoryApi.initDevInventory(skuId, qty),
    onSuccess: (snap) => {
      queryClient.invalidateQueries({ queryKey: ['inventory'] })
      setNotice({ type: 'ok', text: `SKU #${snap.skuId} 可售库存已设置为 ${snap.availableQty}` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '初始化库存失败' }),
  })

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    if (!name.trim()) {
      setNotice({ type: 'err', text: '请填写商品名称' })
      return
    }
    createMutation.mutate()
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h1 className="text-2xl font-bold text-slate-900">商品与库存管理</h1>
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
          className={`rounded-lg border px-4 py-3 text-sm ${
            notice.type === 'ok'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-700'
          }`}
        >
          {notice.text}
        </div>
      )}

      {/* Create form */}
      <form onSubmit={handleSubmit} className="rounded-xl border border-slate-200 bg-white p-5 space-y-4">
        <div className="flex items-center gap-2 font-semibold text-slate-900 text-sm">
          <Plus className="w-4 h-4 text-indigo-600" />
          新增商品（草稿态，需初始化库存并上架）
        </div>
        <div className="grid grid-cols-1 md:grid-cols-3 gap-3 text-sm">
          <input
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="商品名称（必填）"
            className="rounded-lg border border-slate-200 px-3 py-2"
          />
          <input
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            placeholder="商品简介"
            className="rounded-lg border border-slate-200 px-3 py-2 md:col-span-2"
          />
          <input
            value={skuName}
            onChange={(e) => setSkuName(e.target.value)}
            placeholder="规格名称（如 128G 黑色）"
            className="rounded-lg border border-slate-200 px-3 py-2"
          />
          <input
            value={skuCode}
            onChange={(e) => setSkuCode(e.target.value)}
            placeholder="SKU 编码（留空自动生成）"
            className="rounded-lg border border-slate-200 px-3 py-2"
          />
          <div className="flex gap-2">
            <input
              value={priceYuan}
              onChange={(e) => setPriceYuan(e.target.value)}
              placeholder="价格（元）"
              className="rounded-lg border border-slate-200 px-3 py-2 flex-1"
            />
            <button
              type="submit"
              disabled={createMutation.isPending}
              className="rounded-lg bg-indigo-600 hover:bg-indigo-500 px-4 py-2 text-sm font-semibold text-white cursor-pointer shrink-0"
            >
              创建商品
            </button>
          </div>
        </div>
      </form>

      {/* Product list */}
      <div className="space-y-3">
        {(productsQuery.data ?? []).map((p) => (
          <div key={p.productId} className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <span className="font-semibold text-slate-900">{p.name}</span>
                <span className="text-xs text-slate-400 ml-2">#{p.productId}</span>
                <span
                  className={`ml-2 rounded-full px-2 py-0.5 text-xs font-medium ${
                    p.status === 'ON_SALE'
                      ? 'bg-emerald-50 text-emerald-700'
                      : 'bg-slate-100 text-slate-600'
                  }`}
                >
                  {p.status}
                </span>
              </div>
              <div className="flex items-center gap-2">
                {p.status !== 'ON_SALE' ? (
                  <button
                    type="button"
                    onClick={() => publishMutation.mutate({ id: p.productId, publish: true })}
                    className="rounded-lg bg-emerald-600 hover:bg-emerald-500 px-3 py-1 text-xs font-semibold text-white cursor-pointer"
                  >
                    上架
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={() => publishMutation.mutate({ id: p.productId, publish: false })}
                    className="rounded-lg border border-slate-200 hover:bg-slate-50 px-3 py-1 text-xs font-medium text-slate-700 cursor-pointer"
                  >
                    下架
                  </button>
                )}
              </div>
            </div>

            <div className="divide-y divide-slate-100 border-t border-slate-100">
              {p.skus.map((sku) => {
                const inv = invBySku.get(sku.skuId)
                const qtyStr = stockInputs[sku.skuId] ?? '50'
                return (
                  <div key={sku.skuId} className="py-2.5 flex flex-wrap items-center justify-between gap-3 text-sm">
                    <div>
                      <span className="font-medium text-slate-800">{sku.skuName}</span>
                      <span className="text-xs text-slate-400 ml-2 font-mono">
                        #{sku.skuId} / {sku.skuCode}
                      </span>
                      <span className="ml-3 font-semibold text-sky-700">{formatFen(sku.priceFen)}</span>
                    </div>
                    <div className="flex items-center gap-2 text-xs">
                      <span className="text-slate-500">
                        可售 <strong>{inv?.available ?? '未初始化'}</strong> · 预占 {inv?.reserved ?? 0} · 已售{' '}
                        {inv?.sold ?? 0}
                      </span>
                      <input
                        value={qtyStr}
                        onChange={(e) => setStockInputs((prev) => ({ ...prev, [sku.skuId]: e.target.value }))}
                        className="w-16 rounded border border-slate-200 px-2 py-1 text-xs"
                      />
                      <button
                        type="button"
                        onClick={() =>
                          initStockMutation.mutate({ skuId: sku.skuId, qty: Math.max(0, Number(qtyStr) || 0) })
                        }
                        className="rounded bg-slate-800 hover:bg-slate-700 px-2.5 py-1 text-xs text-white cursor-pointer"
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
      </div>
    </div>
  )
}
