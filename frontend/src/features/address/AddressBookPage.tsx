import { FormEvent, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, MapPin, Plus, Trash2 } from 'lucide-react'
import { addressApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { EmptyState } from '../../shared/components/ui/EmptyState'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'

export function AddressBookPage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()

  const [receiverName, setReceiverName] = useState('')
  const [receiverPhone, setReceiverPhone] = useState('')
  const [province, setProvince] = useState('浙江省')
  const [city, setCity] = useState('杭州市')
  const [district, setDistrict] = useState('西湖区')
  const [detail, setDetail] = useState('')
  const [isDefault, setIsDefault] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const addressesQuery = useQuery({
    queryKey: ['addresses'],
    queryFn: () => addressApi.list(),
    enabled: Boolean(session),
  })

  const createMutation = useMutation({
    mutationFn: () =>
      addressApi.create({
        receiverName: receiverName.trim(),
        receiverPhone: receiverPhone.trim(),
        province: province.trim(),
        city: city.trim(),
        district: district.trim(),
        detail: detail.trim(),
        isDefault,
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['addresses'] })
      setReceiverName('')
      setReceiverPhone('')
      setDetail('')
      setError(null)
      toast.success('收货地址已保存')
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '保存地址失败'
      setError(msg)
      toast.error(msg)
    },
  })

  const setDefaultMutation = useMutation({
    mutationFn: (id: number) => addressApi.setDefault(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['addresses'] })
      toast.success('已更新默认收货地址')
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '设置失败'),
  })

  const deleteMutation = useMutation({
    mutationFn: (id: number) => addressApi.remove(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['addresses'] })
      toast.info('已删除收货地址')
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '删除失败'),
  })

  if (!session) {
    return <BuyerAuthRequired title="管理收货地址需要登录买家身份" />
  }

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    if (!receiverName.trim() || !receiverPhone.trim() || !detail.trim()) {
      setError('请填写完整的收件人、手机号与详细地址')
      return
    }
    createMutation.mutate()
  }

  const inputClass =
    'w-full rounded-xl border border-border-warm bg-surface px-3.5 py-2.5 text-sm text-ink placeholder:text-ink-muted focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/15'

  return (
    <div className="grid grid-cols-1 lg:grid-cols-12 gap-7 items-start">
      {/* Address Cards */}
      <div className="lg:col-span-7 space-y-5">
        <div>
          <h1 className="text-2xl font-bold text-ink">收货地址簿</h1>
          <p className="text-sm text-ink-secondary mt-1">
            管理常用收货地址，下单时将自动选中默认地址并保存快照
          </p>
        </div>

        {addressesQuery.isLoading ? (
          <ListCardSkeleton rows={2} />
        ) : (addressesQuery.data ?? []).length === 0 ? (
          <EmptyState
            icon={<MapPin className="w-6 h-6" />}
            title="暂无收货地址"
            description="在右侧填写收件人信息新增一条地址，结算时即可一键选用。"
          />
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            {addressesQuery.data?.map((addr) => (
              <div
                key={addr.addressId}
                className={`rounded-3xl border p-5 shadow-card flex flex-col justify-between gap-4 transition ${
                  addr.isDefault
                    ? 'border-brand bg-brand-soft/45'
                    : 'border-border-warm bg-surface hover:border-stone-300'
                }`}
              >
                <div className="space-y-2">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0">
                      <MapPin className="w-4 h-4 text-brand shrink-0" />
                      <span className="font-bold text-ink truncate">{addr.receiverName}</span>
                    </div>
                    {addr.isDefault && (
                      <span className="inline-flex items-center gap-1 rounded-full bg-brand text-white text-[11px] font-semibold px-2.5 py-0.5 shrink-0">
                        <CheckCircle2 className="w-3 h-3" />
                        默认
                      </span>
                    )}
                  </div>
                  <div className="text-xs font-medium text-ink-secondary tabular-nums pl-6">
                    {addr.receiverPhone}
                  </div>
                  <div className="text-xs text-ink-secondary leading-relaxed pl-6">
                    {addr.province} {addr.city} {addr.district} {addr.detail}
                  </div>
                </div>

                <div className="flex items-center justify-end gap-2 pt-3 border-t border-border-subtle">
                  {!addr.isDefault && (
                    <button
                      type="button"
                      disabled={setDefaultMutation.isPending}
                      onClick={() => setDefaultMutation.mutate(addr.addressId)}
                      className="rounded-full border border-border-warm bg-surface hover:bg-surface-muted px-3 py-1 text-xs font-medium text-ink cursor-pointer"
                    >
                      设为默认
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={deleteMutation.isPending}
                    onClick={() => deleteMutation.mutate(addr.addressId)}
                    className="p-1.5 rounded-lg text-ink-muted hover:text-rose-600 hover:bg-rose-50 cursor-pointer"
                    title="删除地址"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Add Address Form */}
      <form
        onSubmit={handleSubmit}
        className="lg:col-span-5 lg:sticky lg:top-24 rounded-3xl border border-border-warm bg-surface p-6 shadow-card space-y-4"
      >
        <div className="flex items-center gap-2 font-bold text-ink text-base">
          <div className="w-7 h-7 rounded-xl bg-brand-soft text-brand flex items-center justify-center">
            <Plus className="w-4 h-4" />
          </div>
          新增收货地址
        </div>

        {error && (
          <div className="rounded-xl border border-rose-200 bg-rose-50 text-rose-700 text-xs p-3">
            {error}
          </div>
        )}

        <div className="space-y-3.5 text-sm">
          <div>
            <label className="block text-xs font-medium text-ink-secondary mb-1.5">收件人</label>
            <input
              value={receiverName}
              onChange={(e) => setReceiverName(e.target.value)}
              placeholder="例如：林知夏"
              className={inputClass}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-ink-secondary mb-1.5">手机号</label>
            <input
              value={receiverPhone}
              onChange={(e) => setReceiverPhone(e.target.value)}
              placeholder="13800138000"
              className={inputClass}
            />
          </div>
          <div className="grid grid-cols-3 gap-2">
            <div>
              <label className="block text-xs font-medium text-ink-secondary mb-1.5">省</label>
              <input value={province} onChange={(e) => setProvince(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className="block text-xs font-medium text-ink-secondary mb-1.5">市</label>
              <input value={city} onChange={(e) => setCity(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className="block text-xs font-medium text-ink-secondary mb-1.5">区</label>
              <input value={district} onChange={(e) => setDistrict(e.target.value)} className={inputClass} />
            </div>
          </div>
          <div>
            <label className="block text-xs font-medium text-ink-secondary mb-1.5">详细地址</label>
            <input
              value={detail}
              onChange={(e) => setDetail(e.target.value)}
              placeholder="文三路 100 号 A 座"
              className={inputClass}
            />
          </div>
          <label className="flex items-center gap-2 text-xs text-ink-secondary cursor-pointer pt-1">
            <input
              type="checkbox"
              checked={isDefault}
              onChange={(e) => setIsDefault(e.target.checked)}
              className="accent-brand w-4 h-4 rounded"
            />
            设为默认收货地址
          </label>
        </div>

        <button
          type="submit"
          disabled={createMutation.isPending}
          className="w-full rounded-full bg-brand hover:bg-brand-hover disabled:opacity-50 py-3 text-sm font-semibold text-white shadow-xs cursor-pointer"
        >
          {createMutation.isPending ? '保存中...' : '保存收货地址'}
        </button>
      </form>
    </div>
  )
}
