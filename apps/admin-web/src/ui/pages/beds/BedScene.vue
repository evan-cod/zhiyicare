<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import UiIcon from '@/ui/components/UiIcon.vue'
import { states, type FloorPlan, type SpaceTone } from './floorPlan'
import type { FloorScene, SceneHit } from './floorScene'

const props = defineProps<{
  plan: FloorPlan
  focus: number | null
  highlight: SceneHit | null
  filter: SpaceTone | null
  selectable: number[]
}>()
const emit = defineEmits<{
  select: [number]
  focus: [number | null]
  hover: [SceneHit | null]
  unavailable: []
}>()
const container = ref<HTMLElement>(),
  canvas = ref<globalThis.HTMLCanvasElement>(),
  labels = ref<HTMLElement>()
const ready = ref(false),
  topDown = ref(false),
  dragging = ref(false)
let scene: FloorScene | undefined,
  resize: ResizeObserver | undefined,
  dead = false
let oldPlan: FloorPlan | undefined
function fail() {
  if (!dead) emit('unavailable')
}
function sync() {
  if (!scene) return
  topDown.value = false
  if (oldPlan !== props.plan) {
    scene.setPlan(props.plan, props.focus)
    oldPlan = props.plan
  } else scene.focus(props.focus)
}
watch([() => props.plan, () => props.focus], sync, { flush: 'post' })
onMounted(async () => {
  try {
    const { createFloorScene } = await import('./floorScene')
    if (dead) return
    scene = createFloorScene(canvas.value!, labels.value!)
    const bounds = container.value!.getBoundingClientRect()
    scene.resize(bounds.width, bounds.height)
    resize = new ResizeObserver(([entry]) => scene?.resize(entry.contentRect.width, entry.contentRect.height))
    resize.observe(container.value!)
    sync()
    ready.value = true
  } catch {
    fail()
  }
})
onBeforeUnmount(() => {
  dead = true
  resize?.disconnect()
  scene?.dispose()
  scene = undefined
})
function reset() {
  topDown.value = false
  scene?.reset()
}
function overhead() {
  if (topDown.value) reset()
  else {
    topDown.value = true
    scene?.overhead()
  }
}
const pointers = new Map<number, { x: number; y: number }>()
let down = { x: 0, y: 0 },
  moved = false
function point(e: MouseEvent) {
  const r = canvas.value!.getBoundingClientRect()
  return { x: e.clientX - r.left, y: e.clientY - r.top }
}
function start(e: globalThis.PointerEvent) {
  if (e.button !== 0) return
  const p = point(e)
  canvas.value!.setPointerCapture(e.pointerId)
  pointers.set(e.pointerId, p)
  if (pointers.size === 1) {
    down = p
    moved = false
  } else moved = true
}
function move(e: globalThis.PointerEvent) {
  if (!scene) return
  const p = point(e),
    previous = pointers.get(e.pointerId)
  if (!previous) {
    if (e.pointerType === 'touch') return
    const hit = scene.hitTest(p.x, p.y)
    canvas.value!.style.cursor = hit?.bed || (hit && props.focus === null) ? 'pointer' : 'grab'
    emit('hover', hit)
    return
  }
  if (!moved && Math.hypot(p.x - down.x, p.y - down.y) < 4) return
  moved = true
  dragging.value = true
  emit('hover', null)
  pointers.set(e.pointerId, p)
  const dx = p.x - previous.x,
    dy = p.y - previous.y
  const other = [...pointers.entries()].find(([id]) => id !== e.pointerId)?.[1]
  if (other) {
    const d = Math.hypot(previous.x - other.x, previous.y - other.y)
    if (d > 1) scene.zoom(Math.hypot(p.x - other.x, p.y - other.y) / d, (p.x + other.x) / 2, (p.y + other.y) / 2, 0)
    scene.pan(dx / 2, dy / 2)
  } else if (e.shiftKey) scene.pan(dx, dy)
  else {
    scene.orbit(dx, dy)
    topDown.value = false
  }
}
function end(e: globalThis.PointerEvent) {
  if (!pointers.delete(e.pointerId)) return
  if (!pointers.size) dragging.value = false
  const p = point(e)
  if (e.type !== 'pointerup' || moved || Math.hypot(p.x - down.x, p.y - down.y) >= 4) return
  const hit = scene?.hitTest(p.x, p.y)
  if (hit?.bed !== undefined) emit('select', hit.bed)
  else if (hit && props.focus === null) emit('focus', hit.room)
}
function wheel(e: globalThis.WheelEvent) {
  if (e.ctrlKey || e.metaKey) return
  e.preventDefault()
  const p = point(e)
  scene?.zoom(Math.exp(-Math.max(-140, Math.min(140, e.deltaY * (e.deltaMode ? 18 : 1))) * 0.0018), p.x, p.y, 100)
}
function keyboard(e: KeyboardEvent) {
  const dx = ({ ArrowLeft: 36, ArrowRight: -36 } as Record<string, number>)[e.key] || 0
  const dy = ({ ArrowUp: 32, ArrowDown: -32 } as Record<string, number>)[e.key] || 0
  if (dx || dy) {
    scene?.orbit(dx, dy)
    topDown.value = false
  } else if (['+', '='].includes(e.key)) scene?.zoom(1.2)
  else if (e.key === '-') scene?.zoom(1 / 1.2)
  else if (e.key === '0') reset()
  else return
  e.preventDefault()
}
</script>
<template>
  <section
    ref="container"
    class="scene"
    :class="{ ready, dragging, inside: focus !== null }"
    @wheel="wheel"
    @mouseleave="emit('hover', null)"
  >
    <canvas
      ref="canvas"
      tabindex="0"
      aria-label="三维楼层示意。方向键旋转，加减键缩放，数字 0 复位。也可使用下方房间和床位按钮。"
      @webglcontextlost.prevent="fail"
      @pointerdown="start"
      @pointermove="move"
      @pointerup="end"
      @pointercancel="end"
      @lostpointercapture="end"
      @keydown="keyboard"
    />
    <div v-if="!ready" class="loading" role="status"><UiIcon name="cube" :size="28" />正在绘制楼层…</div>
    <div ref="labels" class="pins">
      <template v-for="room in plan.rooms" :key="room.id">
        <button
          class="room-pin"
          :data-pin="'room-' + room.id"
          :class="{ hot: highlight?.room === room.id }"
          :aria-label="`聚焦 ${room.no} 室`"
          @mouseenter="emit('hover', { room: room.id })"
          @mouseleave="emit('hover', null)"
          @click="emit('focus', room.id)"
        >
          <span>{{ room.no }}</span><UiIcon name="chevron-right" :size="13" />
        </button>
        <button
          v-for="bed in room.beds"
          :key="bed.id"
          :data-pin="'bed-' + bed.id"
          class="bed-pin"
          :data-tone="bed.tone"
          :disabled="!selectable.includes(bed.id)"
          :class="{ hot: highlight?.bed === bed.id, dim: filter && filter !== bed.tone }"
          :aria-label="`${room.no} 室，${bed.number}，${bed.label}`"
          @mouseenter="emit('hover', { room: room.id, bed: bed.id })"
          @mouseleave="emit('hover', null)"
          @focus="emit('hover', { room: room.id, bed: bed.id })"
          @blur="emit('hover', null)"
          @click="emit('select', bed.id)"
        >
          <span class="pin-face"><UiIcon :name="states[bed.tone].icon" :size="15" /></span>
          <span class="pin-tip"
            >{{ room.no }} · {{ bed.number }}<b>{{ bed.label }}</b></span
          >
        </button>
      </template>
    </div>
    <div class="scene-head"><slot name="heading" /></div>
    <div class="scene-foot">
      <div class="gestures">
        <UiIcon name="orbit" :size="18" /><span>拖动旋转</span><i /><UiIcon name="mouse" :size="15" /><span
          >滚轮缩放</span
        ><i /><span>Shift + 拖动平移</span>
      </div>
      <div class="view-tools">
        <button title="缩小" aria-label="缩小" @click="scene?.zoom(1 / 1.2)"><UiIcon name="minus" :size="18" /></button>
        <button title="放大" aria-label="放大" @click="scene?.zoom(1.2)"><UiIcon name="plus" :size="18" /></button>
        <i />
        <button
          :aria-pressed="topDown"
          :title="topDown ? '立体视角' : '俯视视角'"
          :aria-label="topDown ? '立体视角' : '俯视视角'"
          @click="overhead"
        >
          <UiIcon :name="topDown ? 'cube' : 'layers'" :size="18" />
        </button>
        <button title="重置视角" aria-label="重置视角" @click="reset"><UiIcon name="focus" :size="18" /></button>
        <slot name="tools" />
      </div>
    </div>
  </section>
</template>
<style scoped>
.scene {
  position: relative;
  isolation: isolate;
  min-width: 0;
  overflow: hidden;
  flex: 1;
  background:
    radial-gradient(ellipse at 75% 29%, #fffdfaab, transparent 57%),
    linear-gradient(145deg, #edf6fd 0%, #dfedf8 52%, #eaf2f8 100%);
}
.scene::before {
  content: '';
  position: absolute;
  inset: 0;
  background: radial-gradient(circle, #709ac939 0.8px, transparent 1px) center / 18px 18px;
  mask-image: linear-gradient(to bottom, transparent, #000 40%, #000 85%, transparent);
  pointer-events: none;
}
canvas,
.pins,
.loading {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}
canvas {
  touch-action: none;
  cursor: grab;
  outline-offset: -4px;
}
canvas:active,
.dragging canvas {
  cursor: grabbing !important;
}
.loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  font-size: 13px;
  color: var(--ui-blue);
}
.pins,
.scene-head,
.scene-foot {
  pointer-events: none;
}
.pins {
  opacity: 0;
  transition: opacity 0.25s ease-out;
}
.ready .pins {
  opacity: 1;
}
.pins button {
  visibility: hidden;
  position: absolute;
  top: 0;
  left: 0;
  pointer-events: auto;
  display: flex;
  align-items: center;
  justify-content: center;
  white-space: nowrap;
  user-select: none;
}
.dragging .pins button {
  pointer-events: none;
}
.room-pin {
  background: #fffffff2;
  color: var(--ui-ink);
  gap: 4px;
  box-shadow:
    0 4px 12px #243e602b,
    0 1px 3px #243e6021;
  border: 1px solid #fff;
  padding: 5px 7px 5px 12px;
  min-width: 62px;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 750;
  transition:
    color 0.2s,
    background 0.2s;
}
.room-pin span {
  max-width: 120px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.room-pin.hot,
.room-pin:hover {
  background: #2269b4;
  color: #fff;
  border-color: #2269b4;
}
.bed-pin {
  border: 0;
  padding: 4px;
  background: transparent;
  transition: opacity 0.2s;
}
.bed-pin.dim:not(.hot) {
  opacity: 0.25;
}
.pin-face {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  background: var(--ui-bed-tone);
  color: white;
  border: 2px solid white;
  border-radius: 50%;
  box-shadow:
    0 2px 4px #18395330,
    0 6px 13px #16396235;
  transition:
    transform 0.18s,
    box-shadow 0.18s;
}
.pin-face svg {
  stroke-width: 2.25;
}
.hot.bed-pin,
.bed-pin:focus-visible {
  z-index: 2;
}
.hot .pin-face,
.bed-pin:focus-visible .pin-face {
  transform: scale(1.15);
  box-shadow:
    0 0 0 5px #ffffff75,
    0 4px 9px #23405c38;
}
.pin-tip {
  position: absolute;
  bottom: calc(100% + 7px);
  left: 50%;
  transform: translate(-50%, 4px);
  padding: 8px 11px;
  border-radius: 9px;
  box-shadow: 0 5px 20px #132e5626;
  background: #162c45ed;
  color: #fff;
  display: flex;
  gap: 8px;
  max-width: 235px;
  overflow: hidden;
  font-size: 12px;
  opacity: 0;
  transition:
    opacity 0.15s,
    transform 0.15s;
  pointer-events: none;
}
.hot .pin-tip,
.bed-pin:focus-visible .pin-tip {
  opacity: 1;
  transform: translate(-50%, 0);
}
.scene-head,
.scene-foot {
  position: absolute;
  left: 18px;
  right: 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.scene-head {
  top: 15px;
}
.scene-head :slotted(*),
.view-tools {
  pointer-events: auto;
}
.scene-foot {
  bottom: 14px;
}
.gestures,
.view-tools {
  display: flex;
  align-items: center;
}
.gestures {
  gap: 6px;
  font-size: 12px;
}
.gestures i {
  margin: 0 5px;
  background: #9daebb;
  width: 3px;
  height: 3px;
  border-radius: 50%;
}
.view-tools {
  margin-left: auto;
  padding: 3px;
  gap: 1px;
  background: #ffffffed;
  border: 1px solid #fff;
  box-shadow:
    0 4px 16px #314d6d10,
    0 1px 3px #314d6d0e;
  border-radius: 13px;
}
.view-tools :is(button, i),
.view-tools :slotted(button) {
  flex-shrink: 0;
}
.view-tools button,
.view-tools :slotted(button) {
  display: grid;
  place-items: center;
  color: var(--ui-ink);
  border: 0;
  background: transparent;
  width: 34px;
  height: 33px;
  border-radius: 9px;
}
.view-tools button:hover,
.view-tools :slotted(button:hover),
.view-tools button[aria-pressed='true'] {
  background: #e9f3ff;
  color: var(--ui-blue);
}
.view-tools i {
  height: 16px;
  width: 1px;
  background: #d9e3ea;
  margin: 0 4px;
}
@media (max-width: 1050px) {
  .gestures span:last-child,
  .gestures i:last-of-type {
    display: none;
  }
}
@media (max-width: 800px) {
  .scene-head,
  .scene-foot {
    left: 12px;
    right: 12px;
  }
  .gestures {
    display: none;
  }
  .pin-face {
    width: 22px;
    height: 22px;
  }
  .room-pin {
    min-width: 46px;
    font-size: 12px;
    padding: 4px 6px;
  }
  .room-pin span {
    max-width: 75px;
  }
  .bed-pin {
    padding: 2px;
  }
}
</style>
