<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { residentsApi, type Resident } from '../api/residents'
import ResidentFormDialog from '../components/ResidentFormDialog.vue'

const auth = useAuthStore()
const router = useRouter()
const rows = ref<Resident[]>([])
const total = ref(0)
const loading = ref(false)
const dialogVisible = ref(false)
const editing = ref<Resident | null>(null)
const query = reactive({ keyword: '', status: '', page: 1, size: 20 })

const careLevelLabel: Record<string, string> = { HIGH: '高护理', MEDIUM: '中护理', LOW: '低护理' }
const statusLabel: Record<string, string> = { ACTIVE: '在册', LEFT: '已离院', ARCHIVED: '已归档' }

/** 护理等级 → 柔和标签色 */
const careTone: Record<string, string> = { HIGH: 'danger', MEDIUM: 'warning', LOW: 'success' }

async function load() {
  loading.value = true
  try {
    const result = await residentsApi.list(query)
    rows.value = result.items
    total.value = result.total
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  dialogVisible.value = true
}

function openEdit(row: Resident) {
  editing.value = row
  dialogVisible.value = true
}

async function removeAssignment(row: Resident, caregiverId: number, name: string) {
  try {
    await ElMessageBox.confirm(`确认取消 ${name} 对该老人的分配？`, '取消分配')
  } catch {
    return
  }
  try {
    await residentsApi.unassign(row.id, caregiverId)
    ElMessage.success('已取消分配')
    load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '操作失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">老人档案</h2>
        <div class="page-sub">
          共 {{ total }} 份档案 · {{ auth.isSupervisor ? '全机构' : '仅显示分配给我的老人' }}
        </div>
      </div>
      <el-button v-if="auth.can('resident:write')" type="primary" @click="openCreate">
        <ZyIcon name="plus" :size="15" style="margin-right: 6px" />新建档案
      </el-button>
    </div>

    <div class="panel toolbar">
      <div class="search">
        <ZyIcon name="search" :size="16" class="search-icon" />
        <el-input v-model="query.keyword" placeholder="搜索姓名或档案号" clearable
                  class="search-input" @keyup.enter="query.page = 1; load()" />
      </div>
      <el-select v-model="query.status" placeholder="档案状态" clearable style="width: 148px">
        <el-option label="在册" value="ACTIVE" />
        <el-option label="已离院" value="LEFT" />
      </el-select>
      <el-button @click="query.page = 1; load()">查询</el-button>
    </div>

    <div class="panel table-panel">
      <el-table :data="rows" v-loading="loading" row-key="id"
                @row-click="(row: Resident) => router.push(`/residents/${row.id}`)">
        <el-table-column label="老人" min-width="200">
          <template #default="{ row }">
            <div class="person">
              <span class="person-avatar" :class="row.gender === 'MALE' ? 'male' : 'female'">{{ row.name?.slice(0, 1) }}</span>
              <div class="person-text">
                <span class="person-name">{{ row.name }}</span>
                <span class="person-no">{{ row.residentNo }}</span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="性别" width="80">
          <template #default="{ row }">{{ row.gender === 'MALE' ? '男' : row.gender === 'FEMALE' ? '女' : '其他' }}</template>
        </el-table-column>
        <el-table-column prop="birthDate" label="出生日期" width="120" />
        <el-table-column label="护理等级" width="112">
          <template #default="{ row }">
            <el-tag v-if="row.careLevel" size="small" :type="careTone[row.careLevel] as any" effect="light">
              {{ careLevelLabel[row.careLevel] ?? row.careLevel }}
            </el-tag>
            <span v-else class="muted">未评估</span>
          </template>
        </el-table-column>
        <el-table-column label="护理员" min-width="190">
          <template #default="{ row }">
            <el-tag v-for="c in row.caregivers" :key="c.caregiverId" size="small" class="tag-gap"
                    closable @close="removeAssignment(row, c.caregiverId, c.caregiverName)">
              {{ c.caregiverName }}
            </el-tag>
            <span v-if="!row.caregivers.length" class="muted">未分配</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="96">
          <template #default="{ row }">
            <span class="status-dot" :class="row.status === 'ACTIVE' ? 'on' : 'off'">
              {{ statusLabel[row.status] ?? row.status }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" align="right">
          <template #default="{ row }">
            <el-button link type="primary" @click.stop="openEdit(row)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination layout="total, prev, pager, next" :total="total" :page-size="query.size"
                       v-model:current-page="query.page" @current-change="load" />
      </div>
    </div>

    <ResidentFormDialog v-model="dialogVisible" :resident="editing" @saved="load" />
  </div>
</template>

<style scoped>
.toolbar {
  display: flex; gap: 10px; align-items: center; flex-wrap: wrap;
  padding: 12px; margin-bottom: 14px; border-radius: 20px;
}
.search { position: relative; width: 280px; }
.search-icon {
  position: absolute; left: 13px; top: 50%; transform: translateY(-50%);
  color: var(--zyyh-faint); z-index: 2; pointer-events: none;
}
.search-input :deep(.el-input__wrapper) { padding-left: 34px; }

.table-panel { padding: 6px 20px 4px; }

.person { display: flex; align-items: center; gap: 11px; }
.person-avatar {
  width: 34px; height: 34px; border-radius: 12px; flex: none;
  display: grid; place-items: center; font-size: 13px; font-weight: 600;
}
.person-avatar.female { background: var(--zyyh-rose-soft); color: var(--zyyh-rose-ink); }
.person-avatar.male { background: var(--zyyh-sky-soft); color: var(--zyyh-sky-ink); }
.person-text { display: flex; flex-direction: column; line-height: 1.3; }
.person-name { font-weight: 600; color: var(--zyyh-ink); }
.person-no { font-size: 11.5px; color: var(--zyyh-muted); font-variant-numeric: tabular-nums; }

.status-dot { display: inline-flex; align-items: center; gap: 6px; font-size: 12.5px; }
.status-dot::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: var(--zyyh-faint); }
.status-dot.on::before { background: #3d9c78; box-shadow: 0 0 0 3px rgba(61, 156, 120, .14); }

.muted { color: var(--zyyh-muted); font-size: 12px; }
.tag-gap { margin-right: 4px; }
:deep(.el-table__row) { cursor: pointer; }
</style>
