<script setup lang="ts">
withDefaults(defineProps<{ size?: number | string }>(), { size: 48 })
</script>

<template>
  <svg
    class="care-brand-mark"
    :width="size"
    :height="size"
    viewBox="0 0 100 100"
    fill="none"
    aria-hidden="true"
    focusable="false"
  >
    <g stroke-width="16" stroke-linecap="round" stroke-linejoin="round">
      <path d="M20 23H80L24 79H84" stroke="#2466B3" />
      <path d="M51 52L24 79H84" stroke="#84B9DE" />
    </g>
  </svg>
</template>

<style scoped>
.care-brand-mark {
  display: block;
  flex-shrink: 0;
}
</style>
