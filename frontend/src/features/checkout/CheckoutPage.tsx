import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, CheckCircle2, MapPin, ShieldCheck, Ticket } from 'lucide-react'
import { Link, useNavigate } from 'react-router-dom'
import { addressApi, cartApi, couponApi, orderApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { ProductVisual } from '../../shared/components/ui/ProductVisual'
import { StepBar } from '../../shared/components/ui/StepBar'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatFen, generateIdempotencyKey } from '../../shared/utils/format'

const CHECKOUT_STEPS = [
  { label: '购物车', hint: '确认商品与数量' },
  { label: '确认订单', hint: '地址与满减券' },
  { label: '收银台支付', hint: '在线安全支付' },
  { label: '完成交易', hint: '发货并累计积分' },
]

export function CheckoutPage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [selectedAddressId, setSelectedAddressId] = useState<number | null>(null)
  const [selectedCouponId, setSelectedCouponId] = useState<number | null>(null)
  const [error, setError] = useState<string | null>(null)

  const cartQuery = useQuery({
    queryKey: ['cart'],
    queryFn: () => cartApi.getCart(),
    enabled: Boolean(session),
  })

  const addressesQuery = useQuery({
    queryKey: ['addresses'],
    queryFn: () => addressApi.list(),
    enabled: Boolean(session),
  })

  const couponsQuery = useQuery({
    queryKey: ['coupons', 'my'],
    queryFn: () => couponApi.listMy(),
    enabled: Boolean(session),
  })

  useEffect(() => {
    if (addressesQuery.data && addressesQuery.data.length > 0 && selectedAddressId === null) {
      const def = addressesQuery.data.find((a) => a.isDefault) ?? addressesQuery.data[0]
      setSelectedAddressId(def.addressId)
    }
  }, [addressesQuery.data, selectedAddressId])

  const selectedItems = useMemo(
    () => (cartQuery.data?.items ?? []).filter((item) => item.selected && item.sellable),
    [cartQuery.data],
  )

  const subtotalFen = useMemo(
    () => selectedItems.reduce((sum, item) => sum + (item.displayPriceFen ?? 0) * item.quantity, 0),
    [selectedItems],
  )

  const usableCoupons = useMemo(
    () =>
      (couponsQuery.data ?? []).filter(
        (c) => (c.status === 'UNUSED' || c.status === 'AVAILABLE') && subtotalFen >= c.minSpendFen,
      ),
    [couponsQuery.data, subtotalFen],
  )

  const activeCoupon = usableCoupons.find((c) => c.couponId === selectedCouponId) ?? null
  const discountFen = activeCoupon ? Math.min(activeCoupon.discountFen, subtotalFen) : 0
  const estimatedPayFen = Math.max(0, subtotalFen - discountFen)

  // Stable Idempotency-Key per unique checkout payload so retries reuse the same key
  const payloadSignature = useMemo(() => {
    const itemsSig = selectedItems.map((i) => `${i.skuId}:${i.quantity}:${i.version}`).join(',')
    return `${itemsSig}|addr=${selectedAddressId ?? ''}|coupon=${selectedCouponId ?? ''}`
  }, [selectedItems, selectedAddressId, selectedCouponId])

  const [idempotencyKey, setIdempotencyKey] = useState(() => generateIdempotencyKey('checkout'))
  useEffect(() => {
    setIdempotencyKey(generateIdempotencyKey('checkout'))
  }, [payloadSignature])

  const createOrderMutation = useMutation({
    mutationFn: () =>
      orderApi.create(idempotencyKey, {
        items: selectedItems.map((i) => ({
          skuId: i.skuId,
          quantity: i.quantity,
          cartVersion: i.version,
        })),
        addressId: selectedAddressId,
        couponId: selectedCouponId,
      }),
    onSuccess: (order) => {
      queryClient.invalidateQueries({ queryKey: ['cart'] })
      queryClient.invalidateQueries({ queryKey: ['orders'] })
      queryClient.invalidateQueries({ queryKey: ['coupons', 'my'] })
      toast.success('订单已创建，库存已预占，请尽快完成支付')
      navigate(`/shop/pay/${order.orderNo}`, { replace: true })
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '提交订单失败'
      setError(msg)
      toast.error(msg)
    },
  })

  if (!session) {
    return <BuyerAuthRequired title="提交订单需要登录买家身份" />
  }

  return (
    <div className="space-y-6">
      <div className="rounded-2xl border border-border-warm bg-surface px-5 py-4 shadow-card">
        <StepBar steps={CHECKOUT_STEPS} current={1} />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-1">
          <Link
            to="/shop/cart"
            className="inline-flex items-center gap-1 text-xs font-medium text-ink-secondary hover:text-brand-strong"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            返回购物车修改
          </Link>
          <h1 className="text-2xl font-bold text-ink">确认订单</h1>
        </div>
      </div>

      {error && (
        <div className="rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700">{error}</div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        <div className="lg:col-span-8 space-y-5">
          {/* 1. Address */}
          <section className="rounded-3xl border border-border-warm bg-surface p-6 shadow-card space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 font-bold text-ink">
                <MapPin className="w-4 h-4 text-brand" />
                收货地址
              </div>
              <Link to="/shop/addresses" className="text-xs font-medium text-brand hover:underline">
                管理地址簿 →
              </Link>
            </div>

            {(addressesQuery.data ?? []).length === 0 ? (
              <div className="text-sm text-amber-800 bg-amber-50 border border-amber-200/80 rounded-2xl p-4">
                当前暂无收货地址（可无地址下单演示支付，但管理端发货需订单带地址快照）。
                <Link to="/shop/addresses" className="font-semibold underline ml-1 text-brand-strong">
                  先去新增地址
                </Link>
              </div>
            ) : (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {addressesQuery.data?.map((addr) => {
                  const active = addr.addressId === selectedAddressId
                  return (
                    <button
                      key={addr.addressId}
                      type="button"
                      onClick={() => setSelectedAddressId(addr.addressId)}
                      className={`relative rounded-2xl border p-4 text-left text-sm transition cursor-pointer ${
                        active
                          ? 'border-brand bg-brand-soft/60 ring-2 ring-brand/15'
                          : 'border-border-warm bg-surface hover:border-stone-300'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <div className="font-semibold text-ink">
                          {addr.receiverName}{' '}
                          <span className="text-ink-secondary font-normal text-xs ml-1 tabular-nums">
                            {addr.receiverPhone}
                          </span>
                        </div>
                        {active && <CheckCircle2 className="w-4 h-4 text-brand shrink-0" />}
                      </div>
                      <div className="text-xs text-ink-secondary mt-1.5 leading-relaxed">
                        {addr.province} {addr.city} {addr.district} {addr.detail}
                      </div>
                    </button>
                  )
                })}
              </div>
            )}
          </section>

          {/* 2. Items */}
          <section className="rounded-3xl border border-border-warm bg-surface p-6 shadow-card space-y-4">
            <div className="flex items-center justify-between">
              <span className="font-bold text-ink">商品清单</span>
              <span className="text-xs text-ink-muted tabular-nums">共 {selectedItems.length} 种</span>
            </div>

            {selectedItems.length === 0 ? (
              <div className="text-sm text-ink-secondary">
                未选中任何可售商品，请返回{' '}
                <Link to="/shop/cart" className="text-brand font-medium underline">
                  购物车
                </Link>{' '}
                勾选。
              </div>
            ) : (
              <div className="divide-y divide-border-subtle">
                {selectedItems.map((item) => (
                  <div key={item.skuId} className="py-3 first:pt-0 last:pb-0 flex items-center justify-between gap-3">
                    <div className="flex items-center gap-3 min-w-0">
                      <ProductVisual
                        productId={item.skuId}
                        name={item.productName}
                        size="sm"
                        className="w-12 h-12 rounded-xl shrink-0"
                      />
                      <div className="min-w-0">
                        <div className="font-medium text-ink text-sm truncate">{item.productName}</div>
                        <div className="text-xs text-ink-secondary mt-0.5">
                          {item.skuName} · × {item.quantity}
                        </div>
                      </div>
                    </div>
                    <div className="font-semibold text-ink text-sm tabular-nums shrink-0">
                      {formatFen((item.displayPriceFen ?? 0) * item.quantity)}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </section>

          {/* 3. Coupon */}
          <section className="rounded-3xl border border-border-warm bg-surface p-6 shadow-card space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 font-bold text-ink">
                <Ticket className="w-4 h-4 text-brand" />
                满减优惠券（可选）
              </div>
              <span className="text-xs text-ink-muted tabular-nums">
                当前可用 {usableCoupons.length} 张
              </span>
            </div>

            <div className="flex flex-wrap gap-2.5">
              <button
                type="button"
                onClick={() => setSelectedCouponId(null)}
                className={`rounded-full border px-4 py-2 text-xs font-medium cursor-pointer ${
                  selectedCouponId === null
                    ? 'border-brand bg-brand-soft text-brand-strong'
                    : 'border-border-warm bg-surface text-ink-secondary hover:border-stone-300'
                }`}
              >
                不使用优惠券
              </button>
              {usableCoupons.map((c) => (
                <button
                  key={c.couponId}
                  type="button"
                  onClick={() => setSelectedCouponId(c.couponId)}
                  className={`rounded-full border px-4 py-2 text-xs font-semibold cursor-pointer tabular-nums ${
                    selectedCouponId === c.couponId
                      ? 'border-brand bg-brand text-white shadow-xs'
                      : 'border-brand-border bg-brand-soft/50 text-brand-strong hover:bg-brand-soft'
                  }`}
                >
                  满 {formatFen(c.minSpendFen)} 减 {formatFen(c.discountFen)} (#{c.couponId})
                </button>
              ))}
            </div>
          </section>
        </div>

        {/* 4. Sticky Summary & Submit */}
        <aside className="lg:col-span-4 lg:sticky lg:top-24 rounded-3xl border border-border-warm bg-surface p-6 shadow-card space-y-5">
          <h2 className="text-base font-bold text-ink">费用明细</h2>

          <div className="space-y-2.5 text-sm">
            <div className="flex justify-between text-ink-secondary">
              <span>商品总额</span>
              <span className="tabular-nums text-ink">{formatFen(subtotalFen)}</span>
            </div>
            <div className="flex justify-between text-ink-secondary">
              <span>优惠抵扣</span>
              <span className="text-emerald-600 font-medium tabular-nums">
                -{formatFen(discountFen)}
              </span>
            </div>
          </div>

          <div className="border-t border-border-subtle pt-4 flex items-baseline justify-between">
            <span className="text-sm font-medium text-ink">预计实付</span>
            <span className="text-3xl font-bold text-brand tabular-nums">
              {formatFen(estimatedPayFen)}
            </span>
          </div>

          <button
            type="button"
            disabled={selectedItems.length === 0 || createOrderMutation.isPending}
            onClick={() => createOrderMutation.mutate()}
            className="w-full rounded-full bg-brand hover:bg-brand-hover disabled:opacity-40 px-6 py-3.5 text-sm font-semibold text-white shadow-xs cursor-pointer"
          >
            {createOrderMutation.isPending ? '正在锁定库存并提交...' : '提交订单并去支付'}
          </button>

          <div className="space-y-2 pt-1 text-xs text-ink-muted">
            <div className="flex items-center gap-1.5">
              <ShieldCheck className="w-4 h-4 text-emerald-600 shrink-0" />
              <span>服务端实时核验价格、库存与优惠</span>
            </div>
            <div className="rounded-xl bg-surface-muted/70 px-3 py-2 font-mono text-[10px] text-ink-muted break-all">
              Idempotency-Key: {idempotencyKey}
            </div>
          </div>
        </aside>
      </div>
    </div>
  )
}
