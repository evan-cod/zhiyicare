<script setup lang="ts">
import { computed } from 'vue'
import type { StatusMeta } from '@/shared/constants/status'
const props = defineProps<{ value?: string | null; map?: Record<string, StatusMeta>; label?: string; tone?: string }>()
const item = computed(() => props.map?.[props.value ?? ''])
const label = computed(() => props.label ?? item.value?.label ?? (props.value || '—'))
const tone = computed(() => props.tone ?? item.value?.tone ?? 'neutral')
</script>
<template>
  <span class="ui-status" :class="`is-${tone}`"><span class="status-dot"></span>{{ label }}</span>
</template>
