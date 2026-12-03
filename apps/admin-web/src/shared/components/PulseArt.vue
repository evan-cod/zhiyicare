<script setup lang="ts">
/**
 * 玻璃质感的心脏 + DNA 双螺旋 + 发光 ECG 曲线。
 * 纯 SVG，无外部资源；作为登录页与首页的视觉主元素。
 */
defineProps<{ variant?: 'hero' | 'side' }>()
</script>

<template>
  <svg class="pulse-art" :class="variant ?? 'hero'" viewBox="0 0 420 340" fill="none" aria-hidden="true">
    <defs>
      <radialGradient id="pa-glow" cx="50%" cy="52%" r="52%">
        <stop offset="0%" stop-color="#ffffff" stop-opacity=".55" />
        <stop offset="42%" stop-color="#dfe4ff" stop-opacity=".28" />
        <stop offset="100%" stop-color="#a9b6f4" stop-opacity="0" />
      </radialGradient>
      <linearGradient id="pa-heart" x1="140" y1="90" x2="290" y2="270" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stop-color="#ffffff" stop-opacity=".92" />
        <stop offset="38%" stop-color="#e6e9ff" stop-opacity=".78" />
        <stop offset="72%" stop-color="#b9c2f6" stop-opacity=".62" />
        <stop offset="100%" stop-color="#8e9ae8" stop-opacity=".5" />
      </linearGradient>
      <linearGradient id="pa-heart-stroke" x1="150" y1="80" x2="285" y2="285" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stop-color="#ffffff" stop-opacity=".95" />
        <stop offset="100%" stop-color="#7f8ce0" stop-opacity=".55" />
      </linearGradient>
      <linearGradient id="pa-dna" x1="60" y1="100" x2="150" y2="250" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stop-color="#ffffff" stop-opacity=".9" />
        <stop offset="100%" stop-color="#93a2ee" stop-opacity=".45" />
      </linearGradient>
      <linearGradient id="pa-tube" x1="300" y1="120" x2="390" y2="300" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stop-color="#ffffff" stop-opacity=".95" />
        <stop offset="100%" stop-color="#7f8ce0" stop-opacity=".4" />
      </linearGradient>
      <linearGradient id="pa-ecg" x1="40" y1="180" x2="390" y2="180" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stop-color="#4f8bff" stop-opacity="0" />
        <stop offset="22%" stop-color="#4f8bff" stop-opacity=".9" />
        <stop offset="55%" stop-color="#3fd0d8" stop-opacity="1" />
        <stop offset="88%" stop-color="#4f8bff" stop-opacity=".85" />
        <stop offset="100%" stop-color="#4f8bff" stop-opacity="0" />
      </linearGradient>
      <filter id="pa-blur" x="-30%" y="-30%" width="160%" height="160%">
        <feGaussianBlur stdDeviation="7" />
      </filter>
      <filter id="pa-soft" x="-20%" y="-20%" width="140%" height="140%">
        <feGaussianBlur stdDeviation="1.4" />
      </filter>
    </defs>

    <!-- 背景光晕 -->
    <circle cx="210" cy="176" r="150" fill="url(#pa-glow)" />

    <!-- 同心水波，呼应监护仪背景 -->
    <g stroke="#ffffff" stroke-width="1" opacity=".22">
      <circle cx="210" cy="176" r="118" />
      <circle cx="210" cy="176" r="146" />
    </g>

    <!-- DNA 双螺旋 -->
    <g class="pa-dna" stroke="url(#pa-dna)" stroke-width="5" stroke-linecap="round" opacity=".85">
      <path d="M96 62C60 100 132 140 96 178s-36 78 0 116" />
      <path d="M136 62c36 38-36 78 0 116s36 78 0 116" />
      <g stroke-width="3" opacity=".7">
        <path d="M100 82h32" /><path d="M108 106h20" /><path d="M100 130h32" /><path d="M108 154h20" />
        <path d="M100 200h32" /><path d="M108 224h20" /><path d="M100 248h32" /><path d="M108 272h20" />
      </g>
    </g>

    <!-- 玻璃心脏 -->
    <g class="pa-heart">
      <path
        d="M214 232c-4-10-16-24-34-42-22-21-34-40-28-60 6-20 30-28 48-17 6 4 11 9 14 16 3-7 8-12 14-16 18-11 42-3 48 17 6 20-6 39-28 60-18 18-30 32-34 42z"
        fill="url(#pa-heart)" stroke="url(#pa-heart-stroke)" stroke-width="2" stroke-linejoin="round"
      />
      <!-- 心室中隔 -->
      <path d="M214 138c-3 30-2 60 0 84" stroke="#ffffff" stroke-width="1.6" opacity=".38" fill="none" />
      <!-- 左上高光 -->
      <path d="M172 120c-8 10-9 24-3 36" stroke="#ffffff" stroke-width="7" stroke-linecap="round" opacity=".55" fill="none" filter="url(#pa-soft)" />
      <ellipse cx="252" cy="128" rx="9" ry="4" fill="#ffffff" opacity=".38" transform="rotate(24 252 128)" />
      <!-- 玻璃内浮气泡 -->
      <circle cx="238" cy="176" r="3.4" fill="#ffffff" opacity=".45" />
      <circle cx="196" cy="168" r="2.2" fill="#ffffff" opacity=".35" />
    </g>

    <circle cx="352" cy="182" r="6" fill="#ffffff" opacity=".4" filter="url(#pa-soft)" />
    <circle cx="96" cy="236" r="4" fill="#ffffff" opacity=".35" />

    <!-- 听诊器管 -->
    <g class="pa-tube" stroke="url(#pa-tube)" stroke-width="7" stroke-linecap="round" opacity=".9">
      <path d="M300 108c22 6 40 26 46 50 8 32-6 62-16 84-6 13-2 26 8 34" />
      <path d="M296 104c14 2 30 4 44 12" stroke-width="10" />
    </g>
    <circle cx="338" cy="278" r="12" fill="#ffffff" opacity=".55" filter="url(#pa-soft)" />

    <!-- ECG 发光曲线 -->
    <path
      class="pa-ecg-glow"
      d="M28 186h68l14-34 16 66 18-96 18 70 12-22h50l14-26 16 58 18-72 16 52 12-18h78"
      stroke="url(#pa-ecg)" stroke-width="9" fill="none" stroke-linecap="round"
      stroke-linejoin="round" filter="url(#pa-blur)" opacity=".55"
    />
    <path
      class="pa-ecg"
      d="M28 186h68l14-34 16 66 18-96 18 70 12-22h50l14-26 16 58 18-72 16 52 12-18h78"
      stroke="url(#pa-ecg)" stroke-width="3" fill="none" stroke-linecap="round" stroke-linejoin="round"
      stroke-dasharray="640" stroke-dashoffset="640"
    />
  </svg>
</template>

<style scoped>
.pulse-art { display: block; width: 100%; height: auto; }

.dna-mark {
  text-decoration: none;
}

.pa-heart { transform-origin: 214px 160px; animation: beat 4.4s ease-in-out infinite; }
.pa-dna, .pa-tube { animation: sway 7s ease-in-out infinite; }
.pa-tube { animation-delay: -2.4s; }
.pa-ecg { animation: draw 3.2s cubic-bezier(.4, 0, .2, 1) .25s forwards; }
.pa-ecg-glow { animation: glow 4.4s ease-in-out infinite; }

@keyframes beat {
  0%, 100% { transform: scale(1); }
  8% { transform: scale(1.018); }
  16% { transform: scale(1); }
  24% { transform: scale(1.028); }
  34% { transform: scale(1); }
}

@keyframes sway {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-5px); }
}

@keyframes draw { to { stroke-dashoffset: 0; } }

@keyframes glow {
  0%, 100% { opacity: .4; }
  12% { opacity: .8; }
  30% { opacity: .4; }
}
</style>
