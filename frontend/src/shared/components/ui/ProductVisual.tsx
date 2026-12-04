import {
  BookOpen,
  Coffee,
  Headphones,
  Lamp,
  Laptop,
  Package,
  Shirt,
  ShoppingBag,
  Smartphone,
  Sparkles,
  Watch,
} from 'lucide-react'

interface Palette {
  bg: string
  orb: string
  badge: string
  accent: string
}

const PALETTES: Palette[] = [
  {
    bg: 'from-[#FCEFE6] via-[#F7DFCF] to-[#F2CCB5]',
    orb: 'bg-[#D95D24]/15',
    badge: 'bg-white/80 text-[#9A3412]',
    accent: 'text-[#B44618]',
  },
  {
    bg: 'from-[#F6F1E7] via-[#ECE2D0] to-[#E2D2B8]',
    orb: 'bg-[#92400E]/12',
    badge: 'bg-white/80 text-[#78350F]',
    accent: 'text-[#854D0E]',
  },
  {
    bg: 'from-[#EDF4EF] via-[#DCEAE0] to-[#C8DFD0]',
    orb: 'bg-[#15803D]/12',
    badge: 'bg-white/80 text-[#166534]',
    accent: 'text-[#166534]',
  },
  {
    bg: 'from-[#F4EFF8] via-[#E7DDF1] to-[#DACAE8]',
    orb: 'bg-[#6D28D9]/12',
    badge: 'bg-white/80 text-[#5B21B6]',
    accent: 'text-[#6D28D9]',
  },
  {
    bg: 'from-[#EEF3F8] via-[#DCE7F2] to-[#C9DAEB]',
    orb: 'bg-[#1D4ED8]/12',
    badge: 'bg-white/80 text-[#1E40AF]',
    accent: 'text-[#1E40AF]',
  },
  {
    bg: 'from-[#FBF0F0] via-[#F5DFDF] to-[#ECCACA]',
    orb: 'bg-[#BE123C]/12',
    badge: 'bg-white/80 text-[#9F1239]',
    accent: 'text-[#9F1239]',
  },
]

function pickCategoryIcon(name: string) {
  const n = name.toLowerCase()
  if (/耳机|音响|音箱|headphone|audio|airpod/.test(n)) return Headphones
  if (/手机|phone|iphone|安卓/.test(n)) return Smartphone
  if (/电脑|笔记|键盘|鼠标|laptop|mac|pc/.test(n)) return Laptop
  if (/咖啡|茶|杯|壶|coffee|tea|cup/.test(n)) return Coffee
  if (/表|手环|watch/.test(n)) return Watch
  if (/衣|衫|裤|外套|卫衣|shirt|hoodie/.test(n)) return Shirt
  if (/包|箱|袋|bag/.test(n)) return ShoppingBag
  if (/灯|台灯|lamp/.test(n)) return Lamp
  if (/书|本|册|book/.test(n)) return BookOpen
  if (/礼|精选|香|美妆|护肤/.test(n)) return Sparkles
  return Package
}

interface ProductVisualProps {
  productId: number
  name: string
  imageUrl?: string | null
  size?: 'sm' | 'md' | 'lg'
  tag?: string
  className?: string
}

export function ProductVisual({
  productId,
  name,
  imageUrl,
  size = 'md',
  tag,
  className = '',
}: ProductVisualProps) {
  const palette = PALETTES[Math.abs(productId) % PALETTES.length]
  const Icon = pickCategoryIcon(name)

  if (imageUrl) {
    return (
      <div className={`relative overflow-hidden bg-surface-muted ${className}`}>
        <img src={imageUrl} alt={name} className="w-full h-full object-cover" />
        {tag && (
          <span className="absolute top-3 left-3 rounded-full bg-white/90 backdrop-blur-xs px-2.5 py-0.5 text-[11px] font-semibold text-ink shadow-xs">
            {tag}
          </span>
        )}
      </div>
    )
  }

  const iconSize = size === 'sm' ? 'w-5 h-5' : size === 'lg' ? 'w-14 h-14' : 'w-10 h-10'
  const badgeBoxSize = size === 'sm' ? 'w-10 h-10 rounded-xl' : size === 'lg' ? 'w-28 h-28 rounded-3xl' : 'w-20 h-20 rounded-2xl'

  return (
    <div
      className={`relative overflow-hidden bg-gradient-to-br ${palette.bg} flex items-center justify-center select-none ${className}`}
    >
      {/* Decorative soft orbs */}
      <div className={`absolute -top-8 -right-8 w-28 h-28 rounded-full blur-xl ${palette.orb}`} />
      <div className={`absolute -bottom-10 -left-8 w-32 h-32 rounded-full blur-2xl ${palette.orb}`} />

      {/* Subtle architectural grid lines */}
      <div
        className="absolute inset-0 opacity-[0.18]"
        style={{
          backgroundImage:
            'radial-gradient(circle at 1px 1px, rgba(28,25,23,0.22) 1px, transparent 0)',
          backgroundSize: size === 'sm' ? '12px 12px' : '18px 18px',
        }}
      />

      {/* Center icon medallion */}
      <div
        className={`relative z-10 ${badgeBoxSize} bg-white/75 backdrop-blur-md border border-white/80 shadow-card flex items-center justify-center ${palette.accent}`}
      >
        <Icon className={iconSize} strokeWidth={1.6} />
      </div>

      {tag && size !== 'sm' && (
        <span
          className={`absolute top-3 left-3 z-10 rounded-full px-2.5 py-0.5 text-[11px] font-semibold backdrop-blur-xs shadow-xs ${palette.badge}`}
        >
          {tag}
        </span>
      )}

      {size === 'lg' && (
        <div className="absolute bottom-4 left-4 right-4 z-10 flex items-center justify-between text-[11px] font-medium text-ink-secondary/80">
          <span className="rounded-full bg-white/70 backdrop-blur-xs px-3 py-1">尚城精选 · 正品保障</span>
          <span className="font-mono rounded-full bg-white/70 backdrop-blur-xs px-2.5 py-1">
            #{productId}
          </span>
        </div>
      )}
    </div>
  )
}
