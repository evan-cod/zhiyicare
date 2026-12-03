<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { bedsApi, type Bed, type BedOption, type Building, type StructureBuilding } from '../api/beds'
import { residentsApi, type Resident } from '@/features/residents/api/residents'

const auth = useAuthStore()
const buildings = ref<Building[]>([])
const structure = ref<StructureBuilding[]>([])
const loading = ref(false)
const activeTab = ref<number | null>(null)

/** 有业务查看权时显示含入住信息的布局；只有配置权时显示纯结构。 */
const canViewOccupancy = computed(() => auth.can('facility:read'))

const admitVisible = ref(false)
const targetBed = ref<Bed | null>(null)
const residentOptions = ref<Resident[]>([])
const selectedResident = ref<number | null>(null)
const admitLoading = ref(false)

const structureVisible = ref(false)
const availableBeds = ref<BedOption[]>([])
const selectedTransferBed = ref<number | null>(null)
const transferTarget = ref<{ admissionId: number; name: string } | null>(null)

async function load() {
  loading.value = true
  try {
    if (canViewOccupancy.value) {
      buildings.value = await bedsApi.layout()
      if (activeTab.value === null && buildings.value.length) activeTab.value = buildings.value[0].buildingId
    } else {
      structure.value = await bedsApi.structure()
      if (activeTab.value === null && structure.value.length) activeTab.value = structure.value[0].buildingId
    }
  } catch (e: any) {
    ElMessage.error(e?.message ?? '床位数据加载失败')
  } finally {
    loading.value = false
  }
}

const structureTab = computed(() => structure.value.find((b) => b.buildingId === activeTab.value) ?? null)

const currentBuilding = computed(() => buildings.value.find((b) => b.buildingId === activeTab.value) ?? null)

/** 当前楼栋的床位统计，用于顶部概览条 */
const occupancySummary = computed(() => {
  const beds = (currentBuilding.value?.floors ?? []).flatMap((f) => f.rooms.flatMap((r) => r.beds))
  const total = beds.length
  const free = beds.filter((b) => bedTone(b) === 'free').length
  const occupied = beds.filter((b) => bedTone(b) === 'occupied' || bedTone(b) === 'opaque').length
  const disabled = beds.filter((b) => bedTone(b) === 'disabled').length
  return { total, free, occupied, disabled }
})

function bedTone(bed: Bed): string {
  if (bed.status === 'DISABLED') return 'disabled'
  if (bed.occupancy && (bed.occupancy.residentId || bed.occupancy.residentName)) return 'occupied'
  // 已占用但无授权：字段全为空
  if (bed.occupancy) return 'opaque'
  return 'free'
}

function bedLabel(bed: Bed) {
  const tone = bedTone(bed)
  if (tone === 'disabled') return '停用'
  if (tone === 'opaque') return '已占用'
  return bed.occupancy?.residentName ?? '空闲'
}

async function openAdmit(bed: Bed) {
  if (!auth.can('admission:manage')) {
    ElMessage.info('床位办理入住需要护理主管权限')
    return
  }
  if (bedTone(bed) !== 'free') {
    ElMessage.warning(bedTone(bed) === 'disabled' ? '该床位已停用' : '该床位已被占用')
    return
  }
  targetBed.value = bed
  selectedResident.value = null
  admitVisible.value = true
  try {
    const result = await residentsApi.list({ status: 'ACTIVE', size: 100 })
    residentOptions.value = result.items
  } catch {
    residentOptions.value = []
  }
}

async function confirmAdmit() {
  if (!selectedResident.value || !targetBed.value) return
  admitLoading.value = true
  try {
    await bedsApi.admit(selectedResident.value, targetBed.value.id)
    ElMessage.success('入住登记完成')
    admitVisible.value = false
    load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '入住失败')
  } finally {
    admitLoading.value = false
  }
}

async function openBedActions(bed: Bed) {
  const tone = bedTone(bed)
  if (tone === 'free') return openAdmit(bed)
  if (tone === 'disabled') {
    if (!auth.can('facility:manage')) return
    await bedsApi.setBedStatus(bed.id, 'ENABLED').then(() => { ElMessage.success('床位已启用'); load() })
      .catch((e: any) => ElMessage.error(e?.message ?? '操作失败'))
    return
  }
  if (tone === 'opaque' || !bed.occupancy?.residentId) {
    ElMessage.info('该床位已占用，但入住老人不在你的负责范围内')
    return
  }
  const residentId = bed.occupancy.residentId
  const admission = await bedsApi.currentAdmission(residentId).catch(() => null)
  if (!admission) {
    ElMessage.warning('未找到在住记录')
    return
  }
  const canManage = auth.can('admission:manage')
  try {
    await ElMessageBox.confirm(
      `床位：${bed.bedNo}　老人：${bed.occupancy.residentName ?? ''}`,
      '在住老人',
      {
        showCancelButton: canManage,
        confirmButtonText: canManage ? '办理退住' : '关闭',
        cancelButtonText: '转床',
        distinguishCancelAndClose: true
      }
    )
    if (!canManage) return
    await bedsApi.discharge(admission.id, '床位管理页操作')
    ElMessage.success('已办理退住')
    load()
  } catch (action) {
    if (action === 'cancel' && canManage) {
      transferTarget.value = { admissionId: admission.id, name: bed.occupancy?.residentName ?? '' }
      const options = await bedsApi.available().catch(() => ({ items: [] }))
      availableBeds.value = options.items
      selectedTransferBed.value = null
      structureVisible.value = true
    }
  }
}

async function confirmTransfer() {
  if (!transferTarget.value || !selectedTransferBed.value) return
  try {
    await bedsApi.transfer(transferTarget.value.admissionId, selectedTransferBed.value)
    ElMessage.success('转床完成')
    structureVisible.value = false
    load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '转床失败')
  }
}

/** 结构模式下启用/停用床位；停用有人床位会被后端拒绝。 */
async function toggleStructureBed(bed: { id: number; bedNo: string; status: 'ENABLED' | 'DISABLED' }) {
  const next = bed.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  try {
    await bedsApi.setBedStatus(bed.id, next)
    ElMessage.success(next === 'DISABLED' ? '已停用' : '已启用')
    load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '操作失败')
  }
}

async function disableBed(bed: Bed) {
  try {
    await ElMessageBox.confirm(`确认停用床位 ${bed.bedNo}？`, '停用床位')
    await bedsApi.setBedStatus(bed.id, 'DISABLED')
    ElMessage.success('已停用')
    load()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.message ?? '操作失败')
  }
}

// 结构配置
const structureForm = reactive({
  buildingName: '', buildingCode: '', floorName: '', floorNo: 1,
  roomName: '', roomNo: '', roomType: 'SINGLE',
  bedRoomId: null as number | null, bedNo: ''
})
const structureDialog = ref(false)

async function createBuilding() {
  if (!structureForm.buildingName || !structureForm.buildingCode) return ElMessage.warning('请填写楼栋名称与编码')
  await bedsApi.createBuilding({ name: structureForm.buildingName, code: structureForm.buildingCode })
    .then(() => { ElMessage.success('楼栋已创建'); structureForm.buildingName = ''; structureForm.buildingCode = ''; load() })
    .catch((e: any) => ElMessage.error(e?.message ?? '创建失败'))
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ canViewOccupancy ? '床位管理' : '床位结构' }}</h2>
        <div class="page-sub">
          {{ canViewOccupancy
            ? '点击空闲床位办理入住；点击在住床位可转床或退住'
            : '仅显示楼栋、房间与床位结构，不含入住老人信息' }}
        </div>
      </div>
      <div class="head-actions">
        <el-button v-if="auth.can('facility:manage')" @click="structureDialog = true">结构配置</el-button>
        <el-button :loading="loading" @click="load">
          <ZyIcon name="refresh" :size="15" style="margin-right: 6px" />刷新
        </el-button>
      </div>
    </div>

    <!-- 结构模式：只有配置权限时使用，不展示任何入住信息 -->
    <template v-if="!canViewOccupancy">
      <el-empty v-if="!loading && !structure.length" description="尚未配置楼栋与床位" />
      <template v-else>
        <el-tabs v-model="activeTab" class="building-tabs">
          <el-tab-pane v-for="b in structure" :key="b.buildingId" :name="b.buildingId" :label="b.buildingName" />
        </el-tabs>
        <div v-for="floor in structureTab?.floors ?? []" :key="floor.id" class="floor-block">
          <div class="floor-title">{{ floor.name }}</div>
          <div class="room-grid">
            <div v-for="room in floor.rooms" :key="room.id" class="room-card">
              <div class="room-head">
                <span class="room-name">{{ room.name }}</span>
                <span class="room-meta">{{ room.beds.length }} 床</span>
              </div>
              <div class="bed-row">
                <div
                  v-for="bed in room.beds"
                  :key="bed.id"
                  class="bed"
                  :class="bed.status === 'DISABLED' ? 'disabled' : 'free'"
                  @click="toggleStructureBed(bed)"
                >
                  <div class="bed-no">{{ bed.bedNo }}</div>
                  <div class="bed-name">{{ bed.status === 'DISABLED' ? '停用' : '可用' }}</div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>
    </template>

    <!-- 布局模式：有业务查看权时使用 -->
    <template v-else>
      <el-empty v-if="!loading && !buildings.length" description="尚未配置楼栋与床位，请先在结构配置中创建" />
      <template v-else>
        <div class="panel tabs-panel">
          <el-tabs v-model="activeTab" class="building-tabs">
            <el-tab-pane v-for="b in buildings" :key="b.buildingId" :name="b.buildingId" :label="b.buildingName" />
          </el-tabs>

          <div class="legend-row">
            <div class="legend-stat">
              <span class="legend-num">{{ occupancySummary.occupied }}</span>
              <span class="legend-cap">已入住</span>
            </div>
            <div class="legend-stat">
              <span class="legend-num">{{ occupancySummary.free }}</span>
              <span class="legend-cap">空闲</span>
            </div>
            <div class="legend-stat">
              <span class="legend-num">{{ occupancySummary.disabled }}</span>
              <span class="legend-cap">停用</span>
            </div>
            <div class="legend-key">
              <span class="key"><i class="dot free" />空闲</span>
              <span class="key"><i class="dot occupied" />在住</span>
              <span class="key"><i class="dot opaque" />无权查看</span>
              <span class="key"><i class="dot disabled" />停用</span>
            </div>
          </div>
        </div>

        <div v-for="floor in currentBuilding?.floors ?? []" :key="floor.id" class="floor-block">
          <div class="floor-title">
            <span class="floor-rule" />
            {{ floor.name }}
            <span class="floor-count">{{ floor.rooms.length }} 间房</span>
          </div>
          <div class="room-grid">
            <div v-for="room in floor.rooms" :key="room.id" class="room-card">
              <div class="room-head">
                <span class="room-name">{{ room.name }}</span>
                <span class="room-meta">{{ room.beds.length }} 床</span>
              </div>
              <div class="bed-row">
                <div
                  v-for="bed in room.beds"
                  :key="bed.id"
                  class="bed"
                  :class="bedTone(bed)"
                  @click="openBedActions(bed)"
                  @contextmenu.prevent="auth.can('facility:manage') && bed.status === 'ENABLED' && disableBed(bed)"
                >
                  <div class="bed-no">{{ bed.bedNo }}</div>
                  <div class="bed-name">{{ bedLabel(bed) }}</div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>
    </template>

    <el-dialog v-model="admitVisible" title="办理入住" width="420px">
      <el-form label-width="80px">
        <el-form-item label="床位">
          <span>{{ targetBed?.bedNo }} 号床</span>
        </el-form-item>
        <el-form-item label="老人">
          <el-select v-model="selectedResident" filterable placeholder="选择在册老人" style="width: 100%">
            <el-option v-for="r in residentOptions" :key="r.id" :label="`${r.name}（${r.residentNo}）`" :value="r.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="admitVisible = false">取消</el-button>
        <el-button type="primary" :loading="admitLoading" @click="confirmAdmit">确认入住</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="structureVisible" title="转床" width="420px">
      <el-form label-width="80px">
        <el-form-item label="老人">{{ transferTarget?.name }}</el-form-item>
        <el-form-item label="目标床位">
          <el-select v-model="selectedTransferBed" filterable placeholder="选择空闲床位" style="width: 100%">
            <el-option v-for="b in availableBeds" :key="b.id" :label="b.label" :value="b.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="structureVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmTransfer">确认转床</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="structureDialog" title="床位结构配置" width="520px">
      <el-tabs>
        <el-tab-pane label="新增楼栋">
          <el-form label-width="90px">
            <el-form-item label="楼栋名称"><el-input v-model="structureForm.buildingName" placeholder="如 A栋" /></el-form-item>
            <el-form-item label="楼栋编码"><el-input v-model="structureForm.buildingCode" placeholder="如 A" /></el-form-item>
            <el-button type="primary" @click="createBuilding">创建楼栋</el-button>
          </el-form>
        </el-tab-pane>
        <el-tab-pane label="楼层/房间/床位">
          <p class="muted">楼层与房间的批量配置可在后续迭代中通过表格维护；此处演示接口已就绪。</p>
        </el-tab-pane>
      </el-tabs>
    </el-dialog>
  </div>
</template>

<style scoped>
.head-actions { display: flex; gap: 8px; }

.tabs-panel { padding: 6px 22px 16px; margin-bottom: 18px; }
.building-tabs :deep(.el-tabs__header) { margin-bottom: 6px; }

.legend-row { display: flex; align-items: center; gap: 26px; padding: 10px 0 2px; flex-wrap: wrap; }
.legend-stat { display: flex; align-items: baseline; gap: 6px; }
.legend-num { font-size: 19px; font-weight: 650; letter-spacing: -.02em; font-variant-numeric: tabular-nums; }
.legend-cap { font-size: 11.5px; color: var(--zyyh-muted); }
.legend-key { margin-left: auto; display: flex; gap: 16px; flex-wrap: wrap; }
.key { display: inline-flex; align-items: center; gap: 6px; font-size: 11.5px; color: var(--zyyh-muted); }
.dot { width: 9px; height: 9px; border-radius: 4px; display: inline-block; }
.dot.free { background: #e3f1ec; border: 1px solid #b9dfd2; }
.dot.occupied { background: #6a5fdc; }
.dot.opaque { background: #e9e7ef; }
.dot.disabled { background: #f7f2ec; border: 1px solid #e5dcd1; }

.floor-block { margin-bottom: 20px; }
.floor-title {
  display: flex; align-items: center; gap: 9px;
  font-size: 13px; font-weight: 600; color: var(--zyyh-ink-2); margin-bottom: 10px;
}
.floor-rule { width: 3px; height: 14px; border-radius: 2px; background: var(--zyyh-primary); }
.floor-count { font-size: 11.5px; font-weight: 400; color: var(--zyyh-muted); }

.room-grid { display: grid; gap: 12px; grid-template-columns: repeat(auto-fill, minmax(250px, 1fr)); }
.room-card {
  background: #fff; border-radius: 20px; padding: 14px 15px;
  border: 1px solid rgba(255, 255, 255, .9);
  box-shadow: var(--zyyh-shadow-card);
}
.room-head { display: flex; justify-content: space-between; align-items: baseline; margin-bottom: 10px; }
.room-name { font-weight: 600; font-size: 13.5px; }
.room-meta { color: var(--zyyh-muted); font-size: 11.5px; }

.bed-row { display: grid; gap: 8px; grid-template-columns: 1fr 1fr; }
.bed {
  border-radius: 14px; padding: 10px 11px; cursor: pointer; border: 1px solid transparent;
  transition: transform .14s var(--zyyh-ease), box-shadow .14s var(--zyyh-ease);
}
.bed:hover { transform: translateY(-1px); box-shadow: 0 10px 18px -14px rgba(44, 36, 96, .6); }
.bed-no { font-size: 10.5px; opacity: .7; font-variant-numeric: tabular-nums; }
.bed-name { font-size: 12.5px; margin-top: 3px; font-weight: 550; }

.bed.free { background: var(--zyyh-mint-soft); border-color: #d6ece3; color: var(--zyyh-mint-ink); }
.bed.occupied {
  background: linear-gradient(150deg, #7a6fe6 0%, #5c51d0 100%);
  color: #fff;
  box-shadow: 0 10px 18px -14px rgba(92, 81, 208, .9);
}
.bed.occupied .bed-no { opacity: .7; }
.bed.opaque { background: #f1eff5; color: #7b7790; }
.bed.disabled { background: #faf6f1; border-color: #ebe2d7; color: #a2978a; }

.muted { color: var(--zyyh-muted); font-size: 12px; }
</style>
