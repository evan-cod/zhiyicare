<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import type { Bed, Building, StructureBuilding, StructureBed } from '@/features/beds/api/beds'
import type { OccupancySummary, StructureKind, StructureSummary } from '@/features/beds/composables/useBedLayout'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiModal from '@/ui/components/UiModal.vue'
import { describeBed, planRooms, states, type SpaceTone } from './floorPlan'
import type { SceneHit } from './floorScene'
import BedScene from './BedScene.vue'

const props = defineProps<{
  building: Building | StructureBuilding
  buildings: (Building | StructureBuilding)[]
  occupancy: boolean
  manage: boolean
  admit: boolean
  summary: OccupancySummary | StructureSummary
  usage: number
  pending: boolean
}>()
const emit = defineEmits<{
  building: [number]
  activate: [Bed]
  toggle: [Bed | StructureBed]
  create: [StructureKind, { floorId?: number; roomId?: number }]
  unavailable: []
}>()
const floorId = ref<number | null>(null),
  focus = ref<number | null>(null),
  filter = ref<SpaceTone | null>(null)
const page = ref(0),
  highlight = shallowRef<SceneHit | null>(null)
const floor = computed(() => props.building.floors.find((f) => f.id === floorId.value) ?? props.building.floors[0])
const compact = window.matchMedia('(max-width: 600px)')
const pageSize = ref(compact.matches ? 1 : 3)
function changePageSize() {
  const start = floor.value?.rooms.findIndex((room) => room.id === focus.value) ?? -1
  const anchor = start < 0 ? page.value * pageSize.value : start
  pageSize.value = compact.matches ? 1 : 3
  page.value = Math.floor(anchor / pageSize.value)
}
const groups = computed(() => {
  const rooms = floor.value?.rooms ?? []
  const pages: (typeof rooms)[] = []
  for (let i = 0; i < rooms.length; i += pageSize.value) pages.push(rooms.slice(i, i + pageSize.value))
  return pages
})
const plan = computed(() => planRooms(groups.value[page.value] ?? [], props.occupancy))
const beds = computed(
  () =>
    new Map<number, Bed | StructureBed>(
      (floor.value?.rooms ?? []).flatMap((room) => room.beds.map((bed) => [bed.id, bed] as const))
    )
)
const selectableBedIds = computed(() =>
  [...beds.value.values()]
    .filter(
      (bed) =>
        props.manage ||
        (props.occupancy && bed.status === 'ENABLED' && (('occupancy' in bed && bed.occupancy !== null) || props.admit))
    )
    .map((bed) => bed.id)
)
const focusedRoom = computed(() => plan.value.rooms.find((r) => r.id === focus.value))
const roomIndex = computed(() => floor.value?.rooms.findIndex((room) => room.id === focus.value) ?? -1)
const displayedRooms = computed(() => (focusedRoom.value ? [focusedRoom.value] : plan.value.rooms))
function stepRoom(direction: number) {
  const index = roomIndex.value + direction
  const room = floor.value?.rooms[index]
  if (!room) return
  page.value = Math.floor(index / pageSize.value)
  setFocus(room.id)
}
const tones = computed(() => {
  const counts = { occupied: 0, opaque: 0, free: 0, disabled: 0, enabled: 0 }
  for (const bed of beds.value.values()) counts[describeBed(bed, props.occupancy).tone]++
  const visible: SpaceTone[] = props.occupancy
    ? ['occupied', 'free', ...(counts.opaque ? ['opaque' as const] : []), 'disabled']
    : ['enabled', 'disabled']
  return visible.map((tone) => ({ tone, count: counts[tone] }))
})
const settingId = ref<number | null>(null)
const setting = computed(() => {
  const bed = settingId.value === null ? null : beds.value.get(settingId.value)
  const room = plan.value.rooms.find((r) => r.beds.some((b) => b.id === settingId.value))
  return bed && room && props.manage && (!('occupancy' in bed) || !bed.occupancy)
    ? { bed, room, number: describeBed(bed, props.occupancy).number }
    : null
})
function activate(id: number) {
  const bed = beds.value.get(id)
  if (!bed) return
  if (props.occupancy && 'occupancy' in bed && bed.status !== 'DISABLED' && (bed.occupancy || props.admit))
    emit('activate', bed)
  else if (props.manage) settingId.value = id
}
function toggle() {
  if (setting.value && !props.pending) {
    emit('toggle', setting.value.bed)
    settingId.value = null
  }
}
function setFocus(id: number | null) {
  const previous = focus.value
  if (id !== null) filter.value = null
  focus.value = id
  if (previous !== id && (previous === null || id === null)) {
    nextTick(() =>
      workspace.value
        ?.querySelector<HTMLElement>(id === null ? `[data-pin="room-${previous}"]` : '.back')
        ?.focus({ preventScroll: true })
    )
  }
  highlight.value = null
}
function filterBy(tone: SpaceTone) {
  const next = filter.value === tone ? null : tone
  filter.value = next
  if (!next) return
  const matches = groups.value.map((rooms) =>
    rooms.some((room) => room.beds.some((bed) => describeBed(bed, props.occupancy).tone === next))
  )
  if (!matches[page.value] && matches.includes(true)) page.value = matches.indexOf(true)
  if (!focusedRoom.value?.beds.some((b) => b.tone === next)) setFocus(null)
}
watch(
  () => props.building.buildingId,
  () => {
    floorId.value = null
  }
)
watch(
  () => floor.value?.id,
  () => {
    page.value = 0
    filter.value = null
    setFocus(null)
    settingId.value = null
  }
)
watch(page, () => {
  if (!focusedRoom.value) setFocus(null)
  settingId.value = null
})
watch(groups, (groups) => {
  page.value = Math.max(0, Math.min(page.value, groups.length - 1))
  if (!groups[page.value]?.some((r) => r.id === focus.value)) setFocus(null)
  if (filter.value && !tones.value.some((t) => t.tone === filter.value && t.count)) filter.value = null
})
const workspace = ref<HTMLElement>()
const full = ref(false)
const canFullscreen = !!document.fullscreenEnabled
function fullscreenChanged() {
  full.value = document.fullscreenElement === workspace.value
}
async function fullscreen() {
  try {
    if (full.value) await document.exitFullscreen()
    else await workspace.value?.requestFullscreen()
  } catch {
    fullscreenChanged()
  }
}
function escape(e: KeyboardEvent) {
  if (e.key === 'Escape' && !full.value && !document.querySelector('dialog[open]')) setFocus(null)
}
onMounted(() => {
  compact.addEventListener('change', changePageSize)
  document.addEventListener('fullscreenchange', fullscreenChanged)
  document.addEventListener('keydown', escape)
})
onBeforeUnmount(() => {
  compact.removeEventListener('change', changePageSize)
  document.removeEventListener('fullscreenchange', fullscreenChanged)
  document.removeEventListener('keydown', escape)
})
</script>
<template>
  <div ref="workspace" class="bed-space" :class="{ 'is-full': full, 'has-focus': !!focusedRoom }">
    <div class="model-shell">
      <div class="space-bar">
        <label class="building-select">
          <UiIcon name="building" :size="20" /><span>{{ building.buildingName }}</span
          ><UiIcon name="chevron-down" :size="16" />
          <select
            aria-label="选择楼栋"
            :value="building.buildingId"
            @change="emit('building', Number(($event.target as HTMLSelectElement).value))"
          >
            <option v-for="item in buildings" :key="item.buildingId" :value="item.buildingId">
              {{ item.buildingName }}
            </option>
          </select>
        </label>
        <i class="separator" />
        <nav class="floor-nav" aria-label="选择楼层">
          <button
            v-for="f in building.floors"
            :key="f.id"
            :aria-pressed="floor?.id === f.id"
            :title="f.name"
            :aria-label="`${f.floorNo}F ${f.name}`"
            @click="floorId = f.id"
          >
            {{ f.floorNo }}F
          </button>
          <button v-if="manage" title="新增楼层" aria-label="新增楼层" @click="emit('create', 'floor', {})">
            <UiIcon name="plus" :size="17" />
          </button>
        </nav>
        <div class="totals" aria-label="全楼统计">
          <span
            >全楼 <b>{{ summary.total }}</b> 床</span
          >
          <template v-if="occupancy && 'occupied' in summary">
            <span
              >在住 <b>{{ summary.occupied }}</b></span
            >
            <span
              >空闲 <b>{{ summary.free }}</b></span
            >
            <i class="separator" />
            <span class="usage"
              ><i :style="{ '--ui-bed-rate': `${usage}%` }" />入住率 <b>{{ usage }}%</b></span
            >
          </template>
          <template v-else-if="'enabled' in summary"
            ><span
              >启用 <b>{{ summary.enabled }}</b></span
            ><span
              >停用 <b>{{ summary.disabled }}</b></span
            ></template
          >
        </div>
      </div>
      <BedScene
        v-if="plan.rooms.length"
        :plan="plan"
        :focus="focus"
        :highlight="highlight"
        :filter="filter"
        :selectable="selectableBedIds"
        @select="activate"
        @focus="setFocus"
        @hover="highlight = $event"
        @unavailable="emit('unavailable')"
      >
        <template #heading>
          <div class="scene-caption">
            <template v-if="focusedRoom"
              ><button class="back" @click="setFocus(null)"><UiIcon name="chevron-left" :size="16" />楼层全景</button
              ><strong>{{ focusedRoom.no }} 室</strong></template
            >
            <template v-else
              ><strong>{{ floor?.name }}</strong
              ><i /><span>{{ floor?.rooms.length }} 间房 · {{ beds.size }} 张床</span></template
            >
          </div>
          <span v-if="focusedRoom" class="plan-notice"><UiIcon name="info" :size="14" />房间与家具为示意</span>
          <div v-else class="tone-legend" role="group" aria-label="高亮本层床位状态">
            <button
              v-for="{ tone, count } in tones"
              :key="tone"
              :data-tone="tone"
              :aria-pressed="filter === tone"
              :title="`高亮本层${states[tone].label}床位`"
              :disabled="count === 0"
              @click="filterBy(tone)"
            >
              <i />{{ states[tone].label }}<b>{{ count }}</b>
            </button>
          </div>
        </template>
        <template #tools
          ><button
            v-if="canFullscreen"
            :title="full ? '退出全屏' : '全屏查看'"
            :aria-label="full ? '退出全屏' : '全屏查看'"
            @click="fullscreen"
          >
            <UiIcon :name="full ? 'shrink' : 'expand'" :size="17" /></button
        ></template>
      </BedScene>
      <div v-else class="empty-state no-rooms">
        <UiIcon name="building" :size="34" />
        <h3>{{ floor ? '此楼层还没有房间' : '此楼栋还没有楼层' }}</h3>
        <button
          v-if="manage"
          class="btn primary"
          @click="floor ? emit('create', 'room', { floorId: floor.id }) : emit('create', 'floor', {})"
        >
          <UiIcon name="plus" />{{ floor ? '新增房间' : '新增楼层' }}
        </button>
      </div>
    </div>
    <div v-if="floor && plan.rooms.length" class="room-directory">
      <div v-if="focusedRoom" class="room-pager">
        <span>{{ floor.name }} · 第 {{ roomIndex + 1 }} / {{ floor.rooms.length }} 间</span>
        <div v-if="floor.rooms.length > 1" class="pager">
          <button aria-label="上一间房" :disabled="roomIndex <= 0" @click="stepRoom(-1)">
            <UiIcon name="chevron-left" :size="16" />
          </button>
          <button aria-label="下一间房" :disabled="roomIndex >= floor.rooms.length - 1" @click="stepRoom(1)">
            <UiIcon name="chevron-right" :size="16" />
          </button>
        </div>
      </div>
      <div v-else class="directory-bar">
        <h2>本层房间</h2>
        <button v-if="manage" class="add-room" @click="emit('create', 'room', { floorId: floor.id })">
          <UiIcon name="plus" :size="15" />新增房间
        </button>
        <span class="plan-notice"><UiIcon name="info" :size="14" />房间与家具为示意</span>
        <div v-if="groups.length > 1" class="pager">
          <button aria-label="上一组房间" :disabled="page === 0" @click="page--">
            <UiIcon name="chevron-left" :size="16" />
          </button>
          {{ page * pageSize + 1 }}–{{ page * pageSize + plan.rooms.length }} / {{ floor.rooms.length }}
          <button aria-label="下一组房间" :disabled="page + 1 >= groups.length" @click="page++">
            <UiIcon name="chevron-right" :size="16" />
          </button>
        </div>
      </div>
      <div class="room-strip" :style="{ '--ui-bed-rooms': plan.rooms.length }">
        <article
          v-for="room in displayedRooms"
          :key="room.id"
          class="room-box"
          :class="{ current: focus === room.id, hot: highlight?.room === room.id }"
          @mouseenter="highlight = { room: room.id }"
          @mouseleave="highlight = null"
        >
          <div class="box-head">
            <div v-if="focusedRoom" class="room-name">
              <h2>{{ room.no }} 室</h2>
              <span>{{ room.name }} · {{ room.beds.length }} 张床</span>
            </div>
            <button v-else class="room-open" :aria-label="`查看 ${room.no} 室`" @click="setFocus(room.id)">
              <strong>{{ room.no }} 室</strong><span>{{ room.name }}</span
              ><UiIcon name="arrow-up-right" :size="16" />
            </button>
            <button
              v-if="manage"
              class="add-bed"
              :aria-label="`在 ${room.no} 室新增床位`"
              title="新增床位"
              @click="emit('create', 'bed', { roomId: room.id })"
            >
              <UiIcon name="plus" :size="16" />
            </button>
          </div>
          <div v-if="room.beds.length" class="berths" :style="{ '--ui-bed-cols': Math.min(room.beds.length, 3) }">
            <div
              v-for="bed in room.beds"
              :key="bed.id"
              :data-tone="bed.tone"
              class="berth"
              :class="{ dim: filter && filter !== bed.tone, pointed: highlight?.bed === bed.id }"
              @mouseenter="highlight = { room: room.id, bed: bed.id }"
              @mouseleave="highlight = { room: room.id }"
            >
              <button
                class="berth-info"
                :disabled="!manage && (bed.tone === 'disabled' || (bed.tone === 'free' && !admit))"
                :title="`${room.no} 室 · ${bed.number} · ${bed.label}`"
                @click="activate(bed.id)"
                @focus="highlight = { room: room.id, bed: bed.id }"
                @blur="highlight = null"
              >
                <span v-if="focusedRoom" class="bed-glyph"><UiIcon name="bed" :size="22" /></span>
                <span><i />{{ bed.number }}</span
                ><b>{{ bed.label }}</b>
                <small v-if="focusedRoom" class="bed-action"
                  >{{
                    bed.tone === 'occupied'
                      ? '入住详情'
                      : bed.tone === 'free' && admit
                        ? '办理入住'
                        : manage
                          ? '床位设置'
                          : ''
                  }}<UiIcon name="chevron-right" :size="14"
                /></small>
              </button>
              <button
                v-if="manage && bed.tone === 'free'"
                class="setting"
                :aria-label="`设置 ${room.no} 室${bed.number}`"
                title="床位设置"
                @click="settingId = bed.id"
              >
                <UiIcon name="more" :size="16" />
              </button>
            </div>
          </div>
          <p v-else class="no-beds">暂无床位</p>
        </article>
      </div>
    </div>
    <UiModal :model-value="!!setting" title="床位设置" width="430px" @update:model-value="settingId = null">
      <div v-if="setting" class="status-settings">
        <strong
          >{{ building.buildingName }} · {{ floor?.name }} · {{ setting.room.no }} 室 · {{ setting.number }}</strong
        >
        <p>{{ setting.bed.status === 'ENABLED' ? '停用后，这张床将无法安排入住。' : '启用后，这张床将恢复使用。' }}</p>
        <div class="actions">
          <button class="btn" @click="settingId = null">取消</button
          ><button
            class="btn"
            :class="setting.bed.status === 'ENABLED' ? 'danger' : 'primary'"
            :disabled="pending"
            @click="toggle"
          >
            {{ setting.bed.status === 'ENABLED' ? '停用床位' : '启用床位' }}
          </button>
        </div>
      </div>
    </UiModal>
  </div>
</template>
<style scoped>
.bed-space {
  display: flex;
  flex-direction: column;
  gap: 15px;
  min-width: 0;
  --blue: #286fc0;
  --mint: #139e81;
}
.bed-space :deep([data-tone='free']) {
  --ui-bed-tone: var(--mint);
  --wash: #e6f7f2;
}
.bed-space :deep([data-tone='occupied']),
.bed-space :deep([data-tone='enabled']) {
  --ui-bed-tone: #377ed7;
  --wash: #eaf3fe;
}
.bed-space :deep([data-tone='disabled']) {
  --ui-bed-tone: #748392;
  --wash: #f0f2f5;
}
.bed-space :deep([data-tone='opaque']) {
  --ui-bed-tone: #8975b6;
  --wash: #f1edf8;
}
.is-full {
  height: 100dvh;
  padding: 16px;
  background: #f4f7fa;
  overflow: auto;
}
.model-shell {
  border: 1px solid #dbe6ed;
  background: white;
  border-radius: 20px;
  overflow: hidden;
  min-width: 0;
  display: flex;
  flex-direction: column;
  height: clamp(429px, calc(100dvh - 358px), 940px);
  box-shadow: 0 5px 18px #35547605;
}
.is-full .model-shell {
  flex: 1 0 460px;
}
.space-bar,
.building-select,
.floor-nav,
.totals,
.totals span,
.scene-caption,
.tone-legend,
.tone-legend button,
.back,
.directory-bar,
.add-room,
.plan-notice,
.pager,
.pager button,
.box-head,
.room-open,
.add-bed,
.berth-info span,
.setting {
  display: flex;
  align-items: center;
}
.space-bar {
  min-height: 61px;
  padding: 10px 20px;
  gap: 20px;
  flex-wrap: wrap;
}
.building-select {
  position: relative;
  gap: 9px;
  font-size: 17px;
  font-weight: 700;
  flex-shrink: 0;
  max-width: min(230px, 75%);
}
.building-select span,
.scene-caption strong,
.room-open strong,
.room-open span,
.berth-info b {
  white-space: nowrap;
  text-overflow: ellipsis;
  overflow: hidden;
}
.building-select select {
  position: absolute;
  inset: 0;
  opacity: 0;
  cursor: pointer;
  width: 100%;
  height: 100%;
  min-height: 0;
  padding: 0;
}
.building-select:focus-within {
  outline: 3px solid #3080d877;
  outline-offset: 4px;
  border-radius: 5px;
}
.building-select svg:first-child,
.building-select:hover {
  color: var(--ui-blue);
}
.separator {
  height: 18px;
  width: 1px;
  background: #dbe4eb;
}
.floor-nav {
  gap: 6px;
  overflow: auto;
  max-width: 50%;
  scrollbar-width: thin;
}
.floor-nav button,
.pager button,
.room-open,
.add-bed,
.add-room,
.back,
.setting,
.tone-legend button {
  background: none;
  border: 0;
  padding: 0;
  color: var(--ui-ink);
}
.floor-nav button {
  font-size: 14px;
  font-weight: 650;
  min-width: 40px;
  padding: 0 9px;
  border-radius: 9px;
  height: 32px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  outline-offset: -3px;
}
.floor-nav button:hover,
.add-bed:hover,
.pager button:hover:not(:disabled) {
  background: #edf4fb;
  color: var(--blue);
}
.floor-nav button[aria-pressed='true'] {
  background: #e3effe;
  color: #155da8;
}
.totals {
  margin-left: auto;
  justify-content: flex-end;
  gap: 20px;
  font-size: 12px;
  white-space: nowrap;
}
.totals span {
  gap: 6px;
}
.totals b {
  font-size: 16px;
  font-weight: 720;
  font-variant-numeric: tabular-nums;
}
.usage i {
  width: 27px;
  height: 27px;
  border-radius: 50%;
  background: conic-gradient(#367cce var(--ui-bed-rate), #e5eef8 0);
  mask: radial-gradient(circle, transparent 44%, #000 48%);
  margin-right: 3px;
}
.scene-caption {
  gap: 12px;
  font-size: 12px;
  min-width: 0;
}
.scene-caption strong {
  font-size: 16px;
  max-width: 200px;
}
.scene-caption span {
  white-space: nowrap;
}
.scene-caption i {
  width: 1px;
  height: 13px;
  background: #b8ccdc;
}
.back {
  background: #ffffffdf;
  padding: 7px 10px 7px 7px;
  color: var(--ui-blue);
  border-radius: 10px;
  font-weight: 600;
  gap: 4px;
  white-space: nowrap;
}
.tone-legend {
  gap: 4px;
  font-size: 12px;
  flex-shrink: 0;
}
.tone-legend button {
  padding: 6px 8px;
  border-radius: 9px;
  gap: 6px;
  white-space: nowrap;
  border: 1px solid transparent;
}
.tone-legend button:not(:disabled):hover {
  background: #ffffffb8;
}
.tone-legend button[aria-pressed='true'] {
  background: white;
  border-color: var(--ui-bed-tone);
}
.tone-legend button:disabled {
  cursor: default;
}
.tone-legend i,
.berth-info i {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
  background: var(--ui-bed-tone);
  flex: none;
}
.tone-legend b {
  font-size: 14px;
}
.no-rooms {
  flex: 1;
}
.directory-bar {
  gap: 16px;
  margin: 0 0 10px 2px;
  min-height: 26px;
}
.directory-bar h2 {
  font-size: 17px;
}
.add-room {
  gap: 4px;
  color: var(--ui-blue);
  font-size: 12px;
}
.plan-notice {
  gap: 6px;
  margin-left: auto;
  font-size: 12px;
}
.pager {
  gap: 9px;
  font-size: 12px;
  white-space: nowrap;
}
.pager button,
.add-bed {
  border-radius: 8px;
  width: 26px;
  height: 26px;
  justify-content: center;
}
.pager button:disabled {
  opacity: 0.35;
}
.room-strip {
  display: grid;
  grid-template-columns: repeat(var(--ui-bed-rooms), minmax(0, 1fr));
  gap: 14px;
}
.room-box {
  background: #fff;
  padding: 12px 14px 14px;
  border: 1px solid #e2eaf0;
  border-radius: 16px;
  min-width: 0;
  transition:
    border-color 0.18s,
    box-shadow 0.18s;
}
.room-box.hot,
.room-box.current {
  border-color: #8eb9ea;
  box-shadow: 0 3px 13px #2966a509;
}
.box-head {
  justify-content: space-between;
  margin-bottom: 9px;
  gap: 8px;
}
.room-open {
  gap: 10px;
  min-width: 0;
  text-align: left;
}
.room-open strong {
  font-size: 16px;
  font-weight: 720;
}
.room-open span {
  font-size: 12px;
}
.room-open svg {
  color: #477293;
}
.room-open:hover,
.room-box.current .room-open {
  color: var(--ui-blue);
}
.berths {
  display: grid;
  grid-template-columns: repeat(var(--ui-bed-cols), minmax(0, 1fr));
  gap: 7px;
}
.berth {
  background: var(--wash);
  border-radius: 10px;
  position: relative;
  min-width: 0;
  transition:
    box-shadow 0.2s,
    opacity 0.2s;
}
.berth.dim:not(:hover, :focus-within, .pointed) {
  opacity: 0.42;
}
.berth.pointed,
.berth:hover {
  box-shadow: inset 0 0 0 1px var(--ui-bed-tone);
}
.berth-info {
  color: var(--ui-ink);
  width: 100%;
  display: grid;
  justify-items: start;
  grid-template-columns: minmax(0, 1fr);
  text-align: left;
  gap: 5px;
  padding: 9px 11px 10px;
  border-radius: inherit;
  border: 0;
  background: transparent;
  font-size: 12px;
}
.berth-info span {
  gap: 6px;
  white-space: nowrap;
  overflow: hidden;
  max-width: 100%;
}
.berth-info b {
  font-size: 14px;
  font-weight: 600;
  max-width: 100%;
}
.berth-info:disabled {
  cursor: default;
}
.berth-info i {
  width: 7px;
  height: 7px;
}
.setting {
  position: absolute;
  right: 4px;
  top: 5px;
  justify-content: center;
  width: 24px;
  height: 23px;
  border-radius: 7px;
}
.setting:hover {
  background: #ffffffcf;
}
.no-beds {
  font-size: 13px;
}
.status-settings {
  display: grid;
  gap: 15px;
  font-size: 14px;
}
.status-settings .actions {
  justify-content: flex-end;
}
@media (max-height: 800px) and (min-width: 1101px) {
  .bed-space {
    gap: 10px;
  }
  .model-shell {
    height: max(369px, calc(100dvh - 327px));
  }
  .space-bar {
    min-height: 52px;
    padding-block: 7px;
  }
  .directory-bar {
    margin-bottom: 6px;
  }
  .room-box {
    padding: 9px 11px;
  }
  .box-head {
    margin-bottom: 6px;
  }
  .berth-info {
    padding-block: 7px;
  }
}
@media (max-width: 1190px) {
  .totals {
    gap: 12px;
  }
  .space-bar {
    gap: 14px;
    padding-inline: 14px;
  }
  .room-strip {
    gap: 9px;
  }
  .room-box {
    padding-inline: 10px;
  }
  .berth-info {
    padding-inline: 8px;
  }
  .berths {
    gap: 5px;
  }
  .setting {
    right: 1px;
  }
}
@media (max-width: 1100px) {
  .room-strip {
    grid-template-columns: 1fr 1fr;
  }
  .space-bar {
    gap: 10px;
  }
  .totals span:not(.usage),
  .totals .separator {
    display: none;
  }
  .building-select {
    max-width: 165px;
  }
  .floor-nav {
    max-width: 42%;
  }
  .tone-legend button {
    padding-inline: 5px;
  }
  .scene-caption {
    gap: 6px;
  }
  .scene-caption strong {
    max-width: 110px;
  }
}
@media (max-width: 800px) {
  .room-strip {
    grid-template-columns: 1fr;
  }
  .room-box {
    padding-inline: 13px;
  }
  .berth-info {
    padding-inline: 12px;
  }
  .model-shell {
    height: clamp(390px, 62dvh, 570px);
    flex-shrink: 0;
  }
  .space-bar {
    min-height: 52px;
  }
  .totals {
    display: none;
  }
  .building-select {
    max-width: 40%;
    font-size: 15px;
  }
  .floor-nav {
    flex: 1;
    max-width: none;
    gap: 2px;
  }
  .floor-nav button {
    min-width: 32px;
    padding: 0 6px;
  }
  .tone-legend {
    gap: 0;
    flex-wrap: wrap;
    justify-content: flex-end;
  }
  .tone-legend button {
    gap: 4px;
    padding: 4px;
  }
  .scene-caption span,
  .scene-caption i {
    display: none;
  }
  .scene-caption strong {
    font-size: 14px;
  }
  .plan-notice {
    font-size: 11px;
  }
  .directory-bar {
    gap: 10px;
    flex-wrap: wrap;
  }
}
@media (max-width: 530px) {
  .scene-caption strong {
    display: none;
  }
  .tone-legend {
    margin-left: auto;
    flex-shrink: 1;
  }
  .back {
    padding: 5px;
    gap: 0;
  }
  .room-strip {
    gap: 10px;
  }
  .space-bar {
    padding-inline: 10px;
    gap: 8px;
  }
  .directory-bar h2 {
    font-size: 16px;
  }
}

.room-pager,
.room-name,
.bed-action,
.berth-info .bed-glyph {
  display: flex;
  align-items: center;
}
.room-pager {
  justify-content: space-between;
  font-size: 13px;
  gap: 10px;
}
.room-pager .pager button,
.has-focus .add-bed {
  border: 1px solid var(--ui-border);
  width: 32px;
  height: 32px;
  border-radius: 10px;
}
.room-name {
  align-items: flex-start;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
  overflow-wrap: anywhere;
  font-size: 13px;
}
.room-name h2 {
  font-size: 25px;
  line-height: 1.3;
}
.has-focus .box-head {
  margin-bottom: 20px;
}
.has-focus .room-box {
  padding: 0;
  border: 0;
  box-shadow: none;
}
.has-focus .room-strip,
.has-focus .berths {
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
}
.has-focus .berth {
  border-radius: 14px;
}
.has-focus .berth-info {
  grid-template-columns: 42px minmax(0, 1fr) auto;
  grid-template-rows: auto auto;
  column-gap: 12px;
  padding: 16px;
  align-items: center;
}
.has-focus .berth-info b {
  font-size: 16px;
  grid-column: 2;
}
.berth-info .bed-glyph {
  grid-row: 1/3;
  grid-column: 1;
  width: 42px;
  height: 42px;
  justify-content: center;
  background: #ffffffdb;
  color: var(--ui-bed-tone);
  border-radius: 12px;
}
.bed-action {
  grid-row: 1/3;
  grid-column: 3;
  font-size: 12px;
  color: var(--ui-blue);
  gap: 3px;
}
.has-focus .setting {
  top: 4px;
  right: 6px;
}
.has-focus .berth-info:disabled .bed-action {
  display: none;
}
.has-focus .room-directory {
  background: white;
  padding: 22px;
  overflow: auto;
  min-width: 0;
}
.has-focus .room-pager {
  margin-bottom: 24px;
}
@media (min-width: 951px) {
  .bed-space.has-focus {
    display: grid;
    grid-template-columns: minmax(0, 1fr) clamp(292px, 23vw, 360px);
    grid-template-rows: auto minmax(0, 1fr);
    gap: 0;
    height: max(505px, calc(100dvh - 182px));
    border: 1px solid #dbe6ed;
    background: white;
    border-radius: 20px;
    overflow: hidden;
  }
  .bed-space.has-focus.is-full {
    height: 100dvh;
    padding: 0;
    border: none;
    border-radius: 0;
  }
  .has-focus .model-shell {
    display: contents;
  }
  .has-focus .space-bar {
    grid-column: 1/-1;
    border-bottom: 1px solid var(--ui-border);
  }
  .has-focus .room-directory {
    border-left: 1px solid #dbe6ed;
    animation: room-entry 0.36s var(--ui-ease-out);
  }
  .has-focus :deep(.gestures i:last-of-type),
  .has-focus :deep(.gestures span:last-child) {
    display: none;
  }
}
@keyframes room-entry {
  from {
    opacity: 0;
    transform: translateX(14px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}
@media (max-width: 950px) {
  .has-focus .room-directory {
    border-radius: 16px;
    overflow: visible;
  }
  .has-focus .room-pager {
    margin-bottom: 14px;
  }
  .has-focus .model-shell {
    flex-shrink: 0;
  }
}
@media (max-width: 600px) {
  .directory-bar .plan-notice {
    display: none;
  }
  .directory-bar .pager {
    margin-left: auto;
    gap: 5px;
  }
  .model-shell {
    height: clamp(340px, 51dvh, 460px);
  }
  .room-strip {
    grid-template-columns: 1fr;
  }
  .has-focus .room-directory {
    padding: 15px;
  }
}
</style>
