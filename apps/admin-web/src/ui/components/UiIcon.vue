<script setup lang="ts">
import { computed } from 'vue'
const props = withDefaults(defineProps<{ name: string; size?: number | string }>(), { size: 20 })
const paths: Record<string, string> = {
  bars: 'M4 20V11h3v9zM10.5 20V4h3v16zM17 20V8h3v12z',
  trend: 'M3 17l6-7 5 4 7-9M16 5h5v5',
  phone:
    'M22 16.9v3a2 2 0 0 1-2.2 2 20 20 0 0 1-8.7-3.1 20 20 0 0 1-6.2-6.2 20 20 0 0 1-3.1-8.7A2 2 0 0 1 3.8 2h3a2 2 0 0 1 2 1.7c.1 1 .4 2 .7 2.9a2 2 0 0 1-.5 2.1L7.7 10a16 16 0 0 0 6.2 6.2l1.3-1.3a2 2 0 0 1 2.1-.5c.9.3 1.9.6 2.9.7a2 2 0 0 1 1.8 1.8Z',
  home: 'm3 10 9-7 9 7v10a1 1 0 0 1-1 1h-6v-7h-4v7H4a1 1 0 0 1-1-1z',
  cube: 'm12 2 9 5v10l-9 5-9-5V7l9-5ZM3 7l9 5 9-5M12 12v10',
  layers: 'm12 3 10 5-10 5L2 8l10-5ZM2 12l10 5 10-5M2 16l10 5 10-5',
  expand: 'M4 9V4h5m6 0h5v5m0 6v5h-5m-6 0H4v-5',
  shrink: 'M9 4v5H4m16 0h-5V4m0 16v-5h5M4 15h5v5',
  minus: 'M5 12h14',
  focus:
    'M8 3H5a2 2 0 0 0-2 2v3m13-5h3a2 2 0 0 1 2 2v3M3 16v3a2 2 0 0 0 2 2h3m8 0h3a2 2 0 0 0 2-2v-3M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0Z',
  orbit:
    'M4.5 9C2.9 9.8 2 10.9 2 12c0 2.6 4.5 4.7 10 4.7s10-2.1 10-4.7c0-1.5-1.6-2.8-4-3.7M8.7 13.2 12 16.7 8.7 20M12 3v8',
  mouse: 'M5 9a7 7 0 1 1 14 0v6a7 7 0 0 1-14 0ZM12 6v4',
  grid: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  user: 'M20 21v-2a7 7 0 0 0-14 0v2M16 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0',
  users: 'M16 21v-2a6 6 0 0 0-12 0v2M14 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0M20 21v-2a6 6 0 0 0-3-5.2M17 3.5a4 4 0 0 1 0 7',
  building: 'M5 21V3h14v18M3 21h18M9 7h1m4 0h1M9 11h1m4 0h1M10 21v-6h4v6',
  bed: 'M3 18V6m18 12v-8M3 14h18M3 10h18M7 10V7h5v3M3 18v3m18-3v3',
  clipboard: 'M9 4H5v17h14V4h-4M9 2h6v5H9zM8 11h8m-8 4h5',
  'check-circle': 'M22 11.1V12a10 10 0 1 1-5.9-9.1M22 4 12 14l-3-3',
  check: 'm5 12 4 4L19 6',
  file: 'M14 2H5v20h14V7l-5-5v5h5M8 12h8m-8 4h6',
  book: 'M12 5c-3-2-6-2-10-1v16c4-1 7-1 10 1 3-2 6-2 10-1V4c-4-1-7-1-10 1v16',
  chat: 'M21 11.5a8.5 8.5 0 0 1-8.5 8.5H3l1.7-5.1A8.5 8.5 0 1 1 21 11.5ZM8 10h8m-8 4h5',
  sparkles: 'm12 2 2.7 7.3L22 12l-7.3 2.7L12 22l-2.7-7.3L2 12l7.3-2.7ZM20 2v4m-2-2h4',
  search: 'M21 21l-5-5M18 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0',
  'arrow-up-right': 'M6 18 18 6M6 6h12v12',
  'arrow-right': 'M4 12h16m-6-6 6 6-6 6',
  'arrow-up': 'M12 20V4m-6 6 6-6 6 6',
  'chevron-down': 'm6 9 6 6 6-6',
  'chevron-right': 'm9 6 6 6-6 6',
  'chevron-left': 'm15 6-6 6 6 6',
  plus: 'M12 5v14M5 12h14',
  close: 'm6 6 12 12M6 18 18 6',
  calendar: 'M4 5h16v16H4zM8 2v6m8-6v6M4 11h16',
  clock: 'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0M12 6v6l4 2',
  refresh: 'M20 8a9 9 0 0 0-15-3L2 8m0-6v6h6M4 16a9 9 0 0 0 15 3l3-3m0 6v-6h-6',
  logout: 'M9 3H4v18h5M13 8l5 4-5 4M8 12h13',
  menu: 'M4 6h16M4 12h16M4 18h16',
  heart: 'M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8Z',
  pulse: 'M2 12h4l3-8 6 16 3-8h4',
  shield: 'M12 2 3 6v6c0 5 9 10 9 10s9-5 9-10V6zM8 12l3 3 5-6',
  server: 'M3 3h18v7H3zM3 14h18v7H3zM7 6h1m-1 11h1',
  upload: 'M12 16V3m-5 5 5-5 5 5M4 14v7h16v-7',
  download: 'M12 3v13m-5-5 5 5 5-5M4 16v5h16v-5',
  edit: 'm16 3 5 5-12 12-6 1 1-6ZM14 5l5 5',
  trash: 'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7m4-7v7',
  history: 'M3 11a9 9 0 1 1 2.5 7M3 3v8h8M12 7v5l3 2',
  filter: 'M3 4h18l-7 8v7l-4 2v-9z',
  info: 'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0M12 11v6m0-10h.01',
  warning: 'm12 3 10 18H2zM12 9v5m0 3h.01',
  lock: 'M5 10h14v11H5zM8 10V6a4 4 0 0 1 8 0v4',
  more: 'M5 12h.01M12 12h.01M19 12h.01',
  eye: 'M2 12s3-7 10-7 10 7 10 7-3 7-10 7S2 12 2 12M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0'
}
const path = computed(() => paths[props.name] ?? paths['file'])
</script>
<template>
  <svg
    :data-icon="name"
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.65"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path :d="path" />
  </svg>
</template>
