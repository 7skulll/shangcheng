import { FormEvent, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, MapPin, Plus, Trash2 } from 'lucide-react'
import { addressApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { useAuthStore } from '../../shared/store/authStore'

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
    },
    onError: (err) => setError(err instanceof Error ? err.message : '保存地址失败'),
  })

  const setDefaultMutation = useMutation({
    mutationFn: (id: number) => addressApi.setDefault(id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['addresses'] }),
  })

  const deleteMutation = useMutation({
    mutationFn: (id: number) => addressApi.remove(id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['addresses'] }),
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

  return (
    <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
      <div className="lg:col-span-2 space-y-4">
        <h1 className="text-2xl font-bold text-slate-900">收货地址簿</h1>

        {(addressesQuery.data ?? []).length === 0 ? (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            暂无收货地址，请在右侧表单新增一条演示地址。
          </div>
        ) : (
          <div className="space-y-3">
            {addressesQuery.data?.map((addr) => (
              <div
                key={addr.addressId}
                className="rounded-xl border border-slate-200 bg-white p-4 flex items-start justify-between gap-4"
              >
                <div className="space-y-1">
                  <div className="flex items-center gap-2">
                    <MapPin className="w-4 h-4 text-sky-600" />
                    <span className="font-semibold text-slate-900">{addr.receiverName}</span>
                    <span className="text-sm text-slate-500">{addr.receiverPhone}</span>
                    {addr.isDefault && (
                      <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 text-emerald-700 text-xs font-medium px-2 py-0.5">
                        <CheckCircle2 className="w-3 h-3" />
                        默认
                      </span>
                    )}
                  </div>
                  <div className="text-sm text-slate-600 pl-6">
                    {addr.province} {addr.city} {addr.district} {addr.detail}
                  </div>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                  {!addr.isDefault && (
                    <button
                      type="button"
                      disabled={setDefaultMutation.isPending}
                      onClick={() => setDefaultMutation.mutate(addr.addressId)}
                      className="rounded-lg border border-slate-200 px-2.5 py-1 text-xs text-slate-700 hover:bg-slate-50 cursor-pointer"
                    >
                      设为默认
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={deleteMutation.isPending}
                    onClick={() => deleteMutation.mutate(addr.addressId)}
                    className="p-1.5 text-slate-400 hover:text-rose-600 cursor-pointer"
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

      <form onSubmit={handleSubmit} className="rounded-xl border border-slate-200 bg-white p-5 space-y-4 h-fit">
        <div className="flex items-center gap-2 font-semibold text-slate-900">
          <Plus className="w-4 h-4 text-sky-600" />
          新增收货地址
        </div>

        {error && <div className="rounded-lg bg-rose-50 text-rose-700 text-xs p-2.5">{error}</div>}

        <div className="space-y-3 text-sm">
          <div>
            <label className="block text-xs text-slate-500 mb-1">收件人</label>
            <input
              value={receiverName}
              onChange={(e) => setReceiverName(e.target.value)}
              placeholder="例如：张三"
              className="w-full rounded-lg border border-slate-200 px-3 py-2"
            />
          </div>
          <div>
            <label className="block text-xs text-slate-500 mb-1">手机号</label>
            <input
              value={receiverPhone}
              onChange={(e) => setReceiverPhone(e.target.value)}
              placeholder="13800138000"
              className="w-full rounded-lg border border-slate-200 px-3 py-2"
            />
          </div>
          <div className="grid grid-cols-3 gap-2">
            <div>
              <label className="block text-xs text-slate-500 mb-1">省</label>
              <input
                value={province}
                onChange={(e) => setProvince(e.target.value)}
                className="w-full rounded-lg border border-slate-200 px-2.5 py-2"
              />
            </div>
            <div>
              <label className="block text-xs text-slate-500 mb-1">市</label>
              <input
                value={city}
                onChange={(e) => setCity(e.target.value)}
                className="w-full rounded-lg border border-slate-200 px-2.5 py-2"
              />
            </div>
            <div>
              <label className="block text-xs text-slate-500 mb-1">区</label>
              <input
                value={district}
                onChange={(e) => setDistrict(e.target.value)}
                className="w-full rounded-lg border border-slate-200 px-2.5 py-2"
              />
            </div>
          </div>
          <div>
            <label className="block text-xs text-slate-500 mb-1">详细地址</label>
            <input
              value={detail}
              onChange={(e) => setDetail(e.target.value)}
              placeholder="文三路 100 号 A 座"
              className="w-full rounded-lg border border-slate-200 px-3 py-2"
            />
          </div>
          <label className="flex items-center gap-2 text-xs text-slate-600 cursor-pointer">
            <input
              type="checkbox"
              checked={isDefault}
              onChange={(e) => setIsDefault(e.target.checked)}
              className="accent-sky-600"
            />
            设为默认收货地址
          </label>
        </div>

        <button
          type="submit"
          disabled={createMutation.isPending}
          className="w-full rounded-lg bg-sky-600 hover:bg-sky-500 disabled:opacity-50 py-2 text-sm font-semibold text-white cursor-pointer"
        >
          {createMutation.isPending ? '保存中...' : '保存地址'}
        </button>
      </form>
    </div>
  )
}
