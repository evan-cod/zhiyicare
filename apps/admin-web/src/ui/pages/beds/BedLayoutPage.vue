<script setup lang="ts">
import { vSlidingSelection } from '@/ui/composables/interaction'
import { computed, reactive, ref, watch } from 'vue'
import BedSpace from './BedSpace.vue'
import { bedNumber, buildingCapacity } from './floorPlan'
import {
  useBedLayout,
  bedTone,
  bedLabel,
  floorBedCount,
  type StructureKind
} from '@/features/beds/composables/useBedLayout'
import { formatDateTime } from '@/shared/types'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiModal from '@/ui/components/UiModal.vue'
import { toast } from '@/ui/composables/toast'
const b = reactive(useBedLayout({ notify: (tone, message) => toast[tone](message) }))
const selectedBuilding = computed(() => (b.canViewOccupancy ? b.currentBuilding : b.currentStructureBuilding))
const mode = ref<'space' | 'grid'>('space')
function unavailable() {
  mode.value = 'grid'
  toast.info('当前无法显示 3D 场景，已切换到平面布局')
}
// Start in the building with the most beds. A refresh preserves the user's selection.
watch(
  () => b.directoryBuildings,
  (items, previous) => {
    if (mode.value === 'space' && items.length && !previous.length) {
      b.activeBuildingId = items.reduce((a, c) => (buildingCapacity(c) > buildingCapacity(a) ? c : a)).buildingId
    }
  }
)
const structureLabels: Record<StructureKind, string> = { building: '楼栋', floor: '楼层', room: '房间', bed: '床位' }
const roomType: Record<string, string> = { SINGLE: '单人房', DOUBLE: '双人房', MULTI: '多人房' }
</script>
<template>
  <div class="page-stack">
    <header class="page-heading beds-heading">
      <div class="heading-start">
        <h1>{{ b.canViewOccupancy ? '床位管理' : '床位结构' }}</h1>
        <div v-sliding-selection class="view-modes" role="group" aria-label="床位视图">
          <button :class="{ active: mode === 'space' }" :aria-pressed="mode === 'space'" @click="mode = 'space'">
            <UiIcon name="cube" :size="16" />3D 空间
          </button>
          <button :class="{ active: mode === 'grid' }" :aria-pressed="mode === 'grid'" @click="mode = 'grid'">
            <UiIcon name="grid" :size="15" />平面布局
          </button>
        </div>
      </div>
      <div class="actions">
        <button class="btn" :disabled="b.loading" @click="b.load"><UiIcon name="refresh" />刷新</button
        ><button v-if="b.canStructure" class="btn primary" @click="b.openStructure('building')">
          <UiIcon name="plus" /> 新增楼栋
        </button>
      </div>
    </header>
    <div v-if="b.loadError || b.statusError" class="error-state" role="alert">
      {{ b.loadError || b.statusError }} <button class="btn small" @click="b.load">重试</button>
    </div>
    <div v-if="b.loading && !selectedBuilding" class="empty-state" role="status" aria-busy="true">
      正在加载床位布局…
    </div>
    <div v-else-if="!b.directoryBuildings.length && !b.loadError" class="panel empty-state">
      <UiIcon name="building" :size="40" />
      <h3>还没有楼栋信息</h3>
      <p>{{ b.canStructure ? '从创建第一栋楼开始，逐步添加楼层、房间与床位。' : '请联系管理员配置居住空间。' }}</p>
    </div>
    <BedSpace
      v-else-if="mode === 'space' && selectedBuilding"
      :building="selectedBuilding"
      :buildings="b.directoryBuildings"
      :occupancy="b.canViewOccupancy"
      :manage="b.canStructure"
      :admit="b.canManageAdmission"
      :summary="b.canViewOccupancy ? b.occupancySummary : b.structureSummary"
      :usage="b.usagePct"
      :pending="b.statusPendingId !== null"
      :inert="b.loading"
      :aria-busy="b.loading"
      @building="b.activeBuildingId = $event"
      @activate="b.activateBed"
      @toggle="b.toggleBedStatus"
      @create="b.openStructure"
      @unavailable="unavailable"
    />
    <template v-else-if="selectedBuilding">
      <section class="space-overview">
        <div class="space-intro">
          <span class="space-icon"><UiIcon name="building" :size="30" /></span>
          <div>
            <h2>{{ selectedBuilding?.buildingName || '选择楼栋' }}</h2>
            <p>
              {{ selectedBuilding?.floors.length || 0 }} 个楼层 · {{ b.canViewOccupancy ? '入住布局' : '床位结构' }}
            </p>
          </div>
        </div>
        <template v-if="b.canViewOccupancy"
          ><div class="space-count">
            <strong>{{ b.occupancySummary.total }}</strong><span>全部床位</span>
          </div>
          <div class="space-count">
            <strong>{{ b.occupancySummary.occupied }}</strong><span>已入住</span>
          </div>
          <div class="space-count">
            <strong class="blue">{{ b.occupancySummary.free }}</strong><span>可安排入住</span>
          </div>
          <div class="space-rate">
            <div class="rate-track"><span :style="{ width: `${b.usagePct}%` }" /></div>
            <p>
              床位入住率 <strong>{{ b.usagePct }}%</strong>
            </p>
          </div></template
        ><template v-else
          ><div class="space-count">
            <strong>{{ b.structureSummary.total }}</strong><span>全部床位</span>
          </div>
          <div class="space-count">
            <strong class="blue">{{ b.structureSummary.enabled }}</strong><span>已启用</span>
          </div>
          <div class="space-count">
            <strong>{{ b.structureSummary.disabled }}</strong><span>已停用</span>
          </div></template
        >
      </section>
      <div class="building-toolbar">
        <nav v-sliding-selection class="tabs" aria-label="选择楼栋">
          <button
            v-for="building in b.directoryBuildings"
            :key="building.buildingId"
            :aria-pressed="b.activeBuildingId === building.buildingId"
            :class="{ active: b.activeBuildingId === building.buildingId }"
            @click="b.activeBuildingId = building.buildingId"
          >
            <UiIcon name="building" />{{ building.buildingName }}
          </button>
        </nav>
        <button v-if="b.canStructure && selectedBuilding" class="btn" @click="b.openStructure('floor')">
          <UiIcon name="plus" />新增楼层
        </button>
      </div>
      <div class="bed-legend">
        <span><i class="free" />{{ b.canViewOccupancy ? '空闲' : '启用' }}</span
        ><span v-if="b.canViewOccupancy"><i class="occupied" />已入住</span
        ><span v-if="b.canViewOccupancy"><i class="opaque" />信息受限</span><span><i class="disabled" />停用</span>
      </div>
      <section v-for="floor in selectedBuilding?.floors" :key="floor.id" class="panel floor-panel">
        <div class="panel-head">
          <div class="floor-title">
            <span class="floor-number">{{ floor.floorNo }}F</span>
            <div>
              <h2>{{ floor.name }}</h2>
              <p>{{ floor.rooms.length }} 个房间 · {{ floorBedCount(floor) }} 张床位</p>
            </div>
          </div>
          <button v-if="b.canStructure" class="btn small" @click="b.openStructure('room', { floorId: floor.id })">
            <UiIcon name="plus" />新增房间
          </button>
        </div>
        <div v-if="!floor.rooms.length" class="empty-state">此楼层还没有房间</div>
        <div class="rooms-grid">
          <article v-for="room in floor.rooms" :key="room.id" class="room-card">
            <div class="room-heading">
              <div>
                <h3>{{ room.name }}</h3>
                <span>{{ room.roomNo }} · {{ roomType[room.roomType] || room.roomType }}</span>
              </div>
              <button
                v-if="b.canStructure"
                class="btn icon-btn small"
                aria-label="新增床位"
                @click="b.openStructure('bed', { roomId: room.id })"
              >
                <UiIcon name="plus" />
              </button>
            </div>
            <div class="beds-grid">
              <template v-for="bed in room.beds" :key="bed.id">
                <div v-if="b.canViewOccupancy && 'occupancy' in bed" class="bed-cell">
                  <button
                    class="bed-tile"
                    :class="bedTone(bed)"
                    :aria-label="`${bedNumber(bed.bedNo)}，${bedLabel(bed)}`"
                    :disabled="bed.status === 'DISABLED'"
                    @click="b.activateBed(bed)"
                  >
                    <span class="bed-top"
                      ><UiIcon name="bed" :size="25" /><span>{{ bed.bedNo }}</span></span
                    >
                    <strong>{{ bedLabel(bed) }}</strong>
                    <small>{{
                      bedTone(bed) === 'free'
                        ? '可安排入住'
                        : bedTone(bed) === 'occupied'
                          ? '查看入住详情'
                          : bedTone(bed) === 'disabled'
                            ? '暂不使用'
                            : '已占用'
                    }}</small>
                  </button>
                  <button
                    v-if="b.canStructure && !bed.occupancy"
                    class="structure-toggle bed-toggle"
                    :disabled="b.statusPendingId !== null"
                    :aria-label="`${bed.status === 'ENABLED' ? '停用' : '启用'}${bed.bedNo}床`"
                    @click="b.toggleBedStatus(bed)"
                  >
                    {{ b.statusPendingId === bed.id ? '更新中…' : bed.status === 'ENABLED' ? '停用床位' : '启用床位' }}
                  </button>
                </div>
                <div v-else class="bed-tile" :class="bed.status === 'ENABLED' ? 'free' : 'disabled'">
                  <span class="bed-top"
                    ><UiIcon name="bed" :size="25" /><span>{{ bed.bedNo }}</span></span
                  >
                  <strong>{{ bed.status === 'ENABLED' ? '已启用' : '已停用' }}</strong>
                  <button
                    v-if="b.canStructure"
                    class="structure-toggle"
                    :disabled="b.statusPendingId !== null"
                    @click="b.toggleBedStatus(bed)"
                  >
                    {{ b.statusPendingId === bed.id ? '更新中…' : bed.status === 'ENABLED' ? '停用床位' : '启用床位' }}
                  </button>
                </div>
              </template>
            </div>
            <p v-if="!room.beds.length" class="muted room-empty">暂无床位</p>
          </article>
        </div>
      </section>
      <section v-if="selectedBuilding && !selectedBuilding.floors.length" class="panel empty-state">
        此楼栋还没有楼层
      </section>
    </template>
    <UiModal
      :model-value="b.admitDialogOpen"
      :title="`办理入住 · ${b.admitBed ? bedNumber(b.admitBed.bedNo) : ''}`"
      width="540px"
      :busy="b.admitPending"
      @update:model-value="b.closeAdmit"
      ><form class="operation-form" @submit.prevent="b.submitAdmit">
        <div v-if="b.admitError" class="error-state">
          {{ b.admitError }}
          <button type="button" class="btn small" @click="b.loadResidentOptions">重新加载名单</button>
        </div>
        <label class="field"
          >入住老人<select v-model="b.selectedResidentId" required :disabled="b.residentsLoading || b.admitPending">
            <option :value="null">{{ b.residentsLoading ? '加载中…' : '选择在册老人' }}</option>
            <option v-for="resident in b.residentOptions" :key="resident.id" :value="resident.id">
              {{ resident.name }} · {{ resident.residentNo }}
            </option>
          </select></label
        ><label class="field">入住备注<textarea v-model="b.admitNote" rows="3" placeholder="可记录交接事项" /></label>
        <footer class="actions">
          <button type="button" class="btn" :disabled="b.admitPending" @click="b.closeAdmit">取消</button
          ><button class="btn primary" :disabled="b.admitPending || b.residentsLoading">
            {{ b.admitPending ? '办理中…' : '确认入住' }}
          </button>
        </footer>
      </form></UiModal
    >
    <UiModal
      :model-value="b.detailDialogOpen"
      title="入住详情"
      width="560px"
      :busy="b.dischargePending"
      @update:model-value="b.closeDetail"
      ><div class="operation-form">
        <div class="occupant">
          <span class="avatar">{{ b.detailBed?.occupancy?.residentName?.slice(-2) }}</span>
          <div>
            <h3>{{ b.detailBed?.occupancy?.residentName }}</h3>
            <p>{{ b.detailBed?.occupancy?.residentNo }}</p>
          </div>
          <RouterLink :to="`/residents/${b.detailBed?.occupancy?.residentId}`" class="btn small"
            >查看档案<UiIcon name="arrow-up-right"
          /></RouterLink>
        </div>
        <div v-if="b.detailLoading" class="empty-state" role="status" aria-busy="true">正在加载入住记录…</div>
        <div v-if="b.detailError" class="error-state">
          {{ b.detailError }} <button class="btn small" @click="b.loadCurrentAdmission">重试</button>
        </div>
        <dl v-if="b.currentAdmission" class="admission-info">
          <div>
            <dt>当前床位</dt>
            <dd>{{ b.currentAdmission.bedLabel || b.detailBed?.bedNo }}</dd>
          </div>
          <div>
            <dt>入住时间</dt>
            <dd>{{ formatDateTime(b.currentAdmission.admitAt) }}</dd>
          </div>
          <div>
            <dt>入住备注</dt>
            <dd>{{ b.currentAdmission.note || '无' }}</dd>
          </div>
        </dl>
        <div v-if="b.admissionActionError" class="error-state">{{ b.admissionActionError }}</div>
        <footer v-if="b.canManageAdmission && b.currentAdmission" class="actions">
          <button class="btn danger" :disabled="b.dischargePending" @click="b.discharge">
            {{ b.dischargePending ? '办理中…' : '办理退住' }}</button><button
            class="btn primary"
            :disabled="b.dischargePending"
            @click="b.openTransfer"
          >
            更换床位
          </button>
        </footer>
      </div></UiModal
    >
    <UiModal
      :model-value="b.transferDialogOpen"
      :title="`更换床位 · ${b.transferTarget?.name || ''}`"
      width="540px"
      :busy="b.transferPending"
      @update:model-value="b.closeTransfer"
      ><form class="operation-form" @submit.prevent="b.submitTransfer">
        <div v-if="b.transferError" class="error-state">
          {{ b.transferError }}
          <button type="button" class="btn small" @click="b.loadAvailableBeds">重新加载床位</button>
        </div>
        <label class="field"
          >目标床位<select v-model="b.selectedTransferBedId" required :disabled="b.availableLoading">
            <option :value="null">{{ b.availableLoading ? '加载中…' : '选择空闲床位' }}</option>
            <option v-for="bed in b.availableBeds" :key="bed.id" :value="bed.id">{{ bed.label }}</option>
          </select></label
        ><label class="field"
          >转床原因<textarea v-model="b.transferReason" rows="3" placeholder="记录本次床位调整原因" />
        </label>
        <footer class="actions">
          <button type="button" class="btn" :disabled="b.transferPending" @click="b.closeTransfer">取消</button
          ><button class="btn primary" :disabled="b.transferPending || b.availableLoading">
            {{ b.transferPending ? '调整中…' : '确认转床' }}
          </button>
        </footer>
      </form></UiModal
    >
    <UiModal
      :model-value="b.structureDialogOpen"
      :title="`新增${structureLabels[b.structureKind]}`"
      width="560px"
      :busy="b.structurePending"
      @update:model-value="b.closeStructure"
      ><form class="operation-form" @submit.prevent="b.submitStructure">
        <div v-if="b.structureError" class="error-state">{{ b.structureError }}</div>
        <template v-if="b.structureKind === 'building'"
          ><label class="field"
            >楼栋名称<input v-model="b.structureForm.buildingName" required placeholder="例如：颐养一号楼" /></label
          ><label class="field"
            >楼栋编码<input v-model="b.structureForm.buildingCode" required placeholder="例如：B01" /></label></template
        ><template v-else-if="b.structureKind === 'floor'"
          ><label class="field"
            >所属楼栋<select v-model="b.structureForm.buildingId" required>
              <option v-for="building in b.directoryBuildings" :key="building.buildingId" :value="building.buildingId">
                {{ building.buildingName }}
              </option>
            </select></label
          ><label class="field"
            >楼层名称<input v-model="b.structureForm.floorName" required placeholder="例如：二楼" /></label
          ><label class="field"
            >楼层号<input v-model.number="b.structureForm.floorNo" required type="number" step="1" /></label></template
        ><template v-else-if="b.structureKind === 'room'"
          ><label class="field"
            >所属楼层<select v-model="b.structureForm.floorId" required>
              <option v-for="floor in b.floorOptions" :key="floor.id" :value="floor.id">{{ floor.label }}</option>
            </select></label
          >
          <div class="form-grid">
            <label class="field"
              >房间名称<input v-model="b.structureForm.roomName" required placeholder="例如：201 室" /></label
            ><label class="field"
              >房号<input v-model="b.structureForm.roomNo" required placeholder="例如：201"
            /></label>
          </div>
          <label class="field"
            >房间类型<select v-model="b.structureForm.roomType">
              <option value="SINGLE">单人房</option>
              <option value="DOUBLE">双人房</option>
              <option value="MULTI">多人房</option>
            </select></label
          ></template
        ><template v-else
          ><label class="field"
            >所属房间<select v-model="b.structureForm.roomId" required>
              <option v-for="room in b.roomOptions" :key="room.id" :value="room.id">{{ room.label }}</option>
            </select></label
          ><label class="field">床号<input v-model="b.structureForm.bedNo" required placeholder="例如：01" /></label
        ></template>
        <footer class="actions">
          <button type="button" class="btn" :disabled="b.structurePending" @click="b.closeStructure">取消</button
          ><button class="btn primary" :disabled="b.structurePending">
            {{ b.structurePending ? '保存中…' : '确认创建' }}
          </button>
        </footer>
      </form></UiModal
    >
  </div>
</template>
<style scoped>
.beds-heading,
.heading-start,
.view-modes,
.view-modes button {
  display: flex;
  align-items: center;
}
.heading-start {
  gap: 22px;
}
.view-modes {
  gap: 3px;
  border: 1px solid #e1eaf0;
  background: #eaf0f4;
  border-radius: 13px;
  padding: 3px;
}
.view-modes button {
  gap: 6px;
  padding: 8px 13px;
  font-weight: 500;
  line-height: 1.3;
  font-size: 13px;
  white-space: nowrap;
  color: var(--ui-ink);
  background: none;
  border: 0;
  border-radius: 10px;
  transition:
    background 0.2s,
    color 0.2s;
}
.view-modes button[aria-pressed='true'] {
  background: white;
  color: #175fa9;
  font-weight: 650;
  box-shadow: 0 2px 5px #1e406315;
}
.view-modes button:hover {
  color: var(--ui-blue);
}
@media (max-width: 700px) {
  .beds-heading {
    align-items: stretch;
  }
  .heading-start {
    justify-content: space-between;
    gap: 8px;
  }
  .view-modes button {
    padding: 7px 9px;
    font-size: 12px;
  }
  .beds-heading .actions {
    justify-content: flex-end;
  }
  .beds-heading .actions button {
    min-height: 34px;
    padding: 7px 13px;
  }
}

.actions {
  display: flex;
  gap: 10px;
  align-items: center;
}
.space-overview {
  display: flex;
  align-items: center;
  gap: 24px;
  background: linear-gradient(110deg, var(--ui-mist), var(--ui-cream));
  border-radius: 16px;
  padding: 16px 18px;
}
.space-intro {
  display: flex;
  align-items: center;
  gap: 18px;
  margin-right: auto;
}
.space-icon {
  width: 44px;
  height: 44px;
  display: grid;
  place-items: center;
  background: white;
  border-radius: 16px;
  color: var(--ui-blue);
}
.space-intro h2 {
  font-size: 22px;
  margin: 0 0 9px;
}
.space-intro p {
  font-size: 13px;
  color: var(--ui-muted);
  margin: 0;
}
.space-count {
  display: grid;
  gap: 8px;
  min-width: 60px;
}
.space-count strong {
  font-size: 26px;
  font-weight: 700;
}
.space-count span {
  font-size: 12px;
  color: var(--ui-muted);
}
.blue {
  color: var(--ui-blue);
}
.space-rate {
  width: 150px;
}
.rate-track {
  height: 8px;
  background: #ffffff90;
  border-radius: 20px;
  overflow: hidden;
}
.rate-track span {
  display: block;
  height: 100%;
  background: var(--ui-blue);
  border-radius: 20px;
}
.space-rate p {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--ui-muted);
}
.building-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.tabs button {
  display: flex;
  align-items: center;
  gap: 8px;
}
.bed-legend {
  display: flex;
  gap: 16px;
  font-size: 12px;
  color: var(--ui-muted);
}
.bed-legend span {
  display: flex;
  align-items: center;
  gap: 8px;
}
.bed-legend i {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--ui-border);
}
.bed-legend .free {
  background: var(--ui-blue);
}
.bed-legend .occupied {
  background: var(--ui-glass);
}
.bed-legend .opaque {
  background: #a9a7bd;
}
.floor-panel {
  padding: 18px;
}
.floor-panel .panel-head {
  margin-bottom: 14px;
}
.floor-title {
  display: flex;
  align-items: center;
  gap: 14px;
}
.floor-number {
  font-size: 20px;
  width: 40px;
  height: 40px;
  display: grid;
  place-items: center;
  background: var(--ui-cream);
  border-radius: 14px;
}
.floor-title h2 {
  font-size: 19px;
  margin: 0 0 7px;
}
.floor-title p {
  font-size: 12px;
  color: var(--ui-muted);
  margin: 0;
}
.rooms-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
  gap: 18px;
  margin-top: 16px;
}
.room-card {
  border: 1px solid var(--ui-border);
  border-radius: 16px;
  padding: 16px;
}
.room-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 14px;
}
.room-heading h3 {
  font-size: 16px;
  margin: 0 0 6px;
}
.room-heading span {
  font-size: 12px;
  color: var(--ui-muted);
}
.beds-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.bed-cell {
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 10px;
}
.bed-cell .bed-tile {
  width: 100%;
  flex: 1;
}
.bed-toggle {
  align-self: center;
  padding: 4px 0;
}
.bed-tile {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
  text-align: left;
  border: 1px solid color-mix(in srgb, var(--ui-blue) 22%, white);
  border-radius: 14px;
  padding: 14px;
  background: var(--ui-surface);
  font-family: inherit;
  color: var(--ui-ink);
  min-width: 0;
}
.bed-tile:is(button) {
  cursor: pointer;
  transition:
    transform var(--ui-motion-base) var(--ui-ease-out),
    border-color var(--ui-motion-fast),
    box-shadow var(--ui-motion-base);
}
.bed-tile:is(button):enabled:is(:hover, :focus-visible) {
  border-color: var(--ui-glass);
  box-shadow: 0 8px 20px #143b6410;
}
@media (hover: hover) and (prefers-reduced-motion: no-preference) {
  button.bed-tile:enabled:hover {
    transform: translateY(-3px);
  }
  button.bed-tile:enabled:hover .bed-top svg {
    transform: translateY(-1px) scale(1.08);
  }
  button.bed-tile:enabled:active {
    transform: translateY(0);
  }
}
.bed-tile.free {
  background: color-mix(in srgb, var(--ui-mist) 20%, white);
}
.bed-tile.occupied {
  background: color-mix(in srgb, var(--ui-glass) 24%, white);
  border-color: transparent;
}
.bed-tile.opaque {
  background: #f0eef7;
  border-color: transparent;
}
.bed-tile.disabled {
  background: #f0f2f2;
  border-color: transparent;
  color: var(--ui-muted);
}
.bed-top {
  display: flex;
  justify-content: space-between;
  width: 100%;
  align-items: center;
  color: var(--ui-blue);
  font-size: 12px;
  margin-bottom: 4px;
}
.bed-tile.disabled .bed-top {
  color: var(--ui-muted);
}
.bed-tile strong {
  font-size: 14px;
  font-weight: 500;
}
.bed-tile small {
  font-size: 12px;
  color: var(--ui-muted);
}
.structure-toggle {
  background: transparent;
  border: 0;
  padding: 0;
  color: var(--ui-blue);
  cursor: pointer;
  font-size: 12px;
}
.operation-form {
  display: grid;
  gap: 16px;
}
.operation-form footer {
  justify-content: flex-end;
  margin-top: 10px;
}
.occupant {
  display: flex;
  align-items: center;
  gap: 15px;
}
.occupant h3 {
  margin: 0;
  font-size: 19px;
}
.occupant p {
  margin: 7px 0 0;
  color: var(--ui-muted);
  font-size: 12px;
}
.occupant > a {
  margin-left: auto;
}
.admission-info {
  display: grid;
  gap: 16px;
}
.admission-info div {
  display: flex;
  justify-content: space-between;
  font-size: 14px;
  gap: 16px;
}
.admission-info dt {
  color: var(--ui-muted);
}
.admission-info dd {
  margin: 0;
}
.room-empty {
  font-size: 13px;
}
@media (max-width: 1100px) {
  .space-overview {
    gap: 16px;
    flex-wrap: wrap;
  }
  .space-rate {
    display: none;
  }
}
@media (max-width: 650px) {
  .space-intro {
    width: 100%;
  }
  .building-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }
  .space-overview {
    padding: 16px;
  }
  .floor-panel {
    padding: 18px;
  }
  .rooms-grid {
    grid-template-columns: 1fr;
  }
  .bed-legend {
    flex-wrap: wrap;
  }
}
</style>
