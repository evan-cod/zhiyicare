<script setup lang="ts">
import UiModal from './UiModal.vue'
withDefaults(defineProps<{ modelValue?: boolean; open?: boolean; title: string; width?: string; busy?: boolean }>(), {
  modelValue: undefined,
  open: undefined,
  width: undefined
})
const emit = defineEmits<{ 'update:modelValue': [boolean]; close: []; 'after-close': [] }>()
</script>
<template>
  <UiModal
    class="ui-drawer"
    :model-value="modelValue"
    :open="open"
    :title="title"
    :width="width ?? '620px'"
    :busy="busy"
    @update:model-value="emit('update:modelValue', $event)"
    @close="emit('close')"
    @after-close="emit('after-close')"
    ><slot /><template v-if="$slots.footer" #footer><slot name="footer" /></template
  ></UiModal>
</template>
