import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, MapPin, ShieldCheck, Ticket } from 'lucide-react'
import { Link, useNavigate } from 'react-router-dom'
import { addressApi, cartApi, couponApi, orderApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { useAuthStore } from '../../shared/store/authStore'
import { formatFen, generateIdempotencyKey } from '../../shared/utils/format'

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
      navigate(`/shop/pay/${order.orderNo}`, { replace: true })
    },
    onError: (err) => {
      setError(err instanceof Error ? err.message : '提交订单失败')
    },
  })

  if (!session) {
    return <BuyerAuthRequired title="提交订单需要登录买家身份" />
  }

  return (
    <div className="space-y-6 max-w-4xl mx-auto">
      <div className="flex items-center justify-between">
        <Link to="/shop/cart" className="inline-flex items-center gap-1 text-sm text-slate-600 hover:text-slate-900">
          <ArrowLeft className="w-4 h-4" />
          返回购物车
        </Link>
        <span className="text-xs text-slate-400 font-mono">Idempotency-Key: {idempotencyKey}</span>
      </div>

      <h1 className="text-2xl font-bold text-slate-900">确认订单</h1>

      {error && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700">{error}</div>
      )}

      {/* 1. Address */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2 font-semibold text-slate-900">
            <MapPin className="w-4 h-4 text-sky-600" />
            收货地址
          </div>
          <Link to="/shop/addresses" className="text-xs text-sky-600 hover:underline">
            管理地址簿 →
          </Link>
        </div>

        {(addressesQuery.data ?? []).length === 0 ? (
          <div className="text-sm text-amber-700 bg-amber-50 rounded-lg p-3">
            当前暂无收货地址（可无地址下单演示支付，但管理端发货需订单带地址快照）。
            <Link to="/shop/addresses" className="font-semibold underline ml-1">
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
                  className={`rounded-lg border p-3 text-left text-sm transition cursor-pointer ${
                    active ? 'border-sky-600 bg-sky-50' : 'border-slate-200 hover:border-slate-300'
                  }`}
                >
                  <div className="font-medium text-slate-900">
                    {addr.receiverName} <span className="text-slate-500 font-normal">{addr.receiverPhone}</span>
                  </div>
                  <div className="text-xs text-slate-600 mt-1">
                    {addr.province} {addr.city} {addr.district} {addr.detail}
                  </div>
                </button>
              )
            })}
          </div>
        )}
      </div>

      {/* 2. Items */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
        <div className="font-semibold text-slate-900">商品清单 ({selectedItems.length})</div>
        {selectedItems.length === 0 ? (
          <div className="text-sm text-slate-500">
            未选中任何可售商品，请返回 <Link to="/shop/cart" className="text-sky-600 underline">购物车</Link> 勾选。
          </div>
        ) : (
          <div className="divide-y divide-slate-100">
            {selectedItems.map((item) => (
              <div key={item.skuId} className="py-2.5 flex items-center justify-between text-sm">
                <div>
                  <span className="font-medium text-slate-900">{item.productName}</span>
                  <span className="text-slate-500 ml-2">{item.skuName}</span>
                  <span className="text-xs text-slate-400 ml-2">× {item.quantity}</span>
                </div>
                <div className="font-medium text-slate-900">
                  {formatFen((item.displayPriceFen ?? 0) * item.quantity)}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* 3. Coupon */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2 font-semibold text-slate-900">
            <Ticket className="w-4 h-4 text-sky-600" />
            优惠券（可选）
          </div>
          <span className="text-xs text-slate-500">可用 {usableCoupons.length} 张</span>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => setSelectedCouponId(null)}
            className={`rounded-lg border px-3 py-1.5 text-xs font-medium cursor-pointer ${
              selectedCouponId === null
                ? 'border-sky-600 bg-sky-50 text-sky-800'
                : 'border-slate-200 text-slate-600'
            }`}
          >
            不使用优惠券
          </button>
          {usableCoupons.map((c) => (
            <button
              key={c.couponId}
              type="button"
              onClick={() => setSelectedCouponId(c.couponId)}
              className={`rounded-lg border px-3 py-1.5 text-xs font-medium cursor-pointer ${
                selectedCouponId === c.couponId
                  ? 'border-sky-600 bg-sky-50 text-sky-800'
                  : 'border-slate-200 text-slate-700 hover:border-slate-300'
              }`}
            >
              满 {formatFen(c.minSpendFen)} 减 {formatFen(c.discountFen)} (#{c.couponId})
            </button>
          ))}
        </div>
      </div>

      {/* 4. Summary & Submit */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
        <div className="flex justify-between text-sm text-slate-600">
          <span>商品总额</span>
          <span>{formatFen(subtotalFen)}</span>
        </div>
        <div className="flex justify-between text-sm text-slate-600">
          <span>优惠抵扣</span>
          <span className="text-emerald-600">-{formatFen(discountFen)}</span>
        </div>
        <div className="flex justify-between items-center border-t border-slate-100 pt-3">
          <div className="inline-flex items-center gap-1.5 text-xs text-slate-500">
            <ShieldCheck className="w-4 h-4 text-emerald-600" />
            服务端实时核验价格、库存与优惠
          </div>
          <div className="flex items-center gap-4">
            <div className="text-right">
              <div className="text-xs text-slate-500">预计实付</div>
              <div className="text-2xl font-bold text-sky-700">{formatFen(estimatedPayFen)}</div>
            </div>
            <button
              type="button"
              disabled={selectedItems.length === 0 || createOrderMutation.isPending}
              onClick={() => createOrderMutation.mutate()}
              className="rounded-lg bg-sky-600 hover:bg-sky-500 disabled:opacity-40 px-6 py-3 text-sm font-semibold text-white cursor-pointer"
            >
              {createOrderMutation.isPending ? '提交中...' : '提交订单并去支付'}
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
