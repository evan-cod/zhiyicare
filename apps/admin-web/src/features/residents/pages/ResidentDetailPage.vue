<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { residentsApi, type Admission, type Caregiver, type Resident } from '../api/residents'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const resident = ref<Resident | null>(null)
const admissions = ref<Admission[]>([])
const caregivers = ref<Caregiver[]>([])
const loading = ref(true)
const assignVisible = ref(false)
const selectedCaregiver = ref<number | null>(null)

const residentId = computed(() => Number(route.params.id))
const currentAdmission = computed(() => admissions.value.find((a) => a.status === 'ACTIVE') ?? null)
const careLevelLabel: Record<string, string> = { HIGH: '高护理', MEDIUM: '中护理', LOW: '低护理' }
const careTone: Record<string, string> = { HIGH: 'danger', MEDIUM: 'warning', LOW: 'success' }
const genderLabel = computed(() => {
  const g = resident.value?.gender
  return g === 'MALE' ? '男' : g === 'FEMALE' ? '女' : '其他'
})

async function load() {
  loading.value = true
  try {
    resident.value = await residentsApi.get(residentId.value)
    admissions.value = await residentsApi.admissionHistory(residentId.value).catch(() => [])
    if (auth.isSupervisor) caregivers.value = await residentsApi.caregivers().catch(() => [])
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载失败')
  } finally {
    loading.value = false
  }
}

async function doAssign() {
  if (!selectedCaregiver.value) return
  try {
    await residentsApi.assign(residentId.value, selectedCaregiver.value)
    ElMessage.success('已分配')
    assignVisible.value = false
    selectedCaregiver.value = null
    load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '分配失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="page" v-loading="loading">
    <button class="back" type="button" @click="router.back()">
      <ZyIcon name="chevron" :size="14" class="back-icon" />返回列表
    </button>

    <el-empty v-if="!loading && !resident" description="档案不存在或无权访问" />

    <template v-else-if="resident">
      <!-- 档案头卡 -->
      <div class="panel hero">
        <div class="hero-main">
          <div class="hero-avatar" :class="resident.gender === 'MALE' ? 'male' : 'female'">
            {{ resident.name?.slice(0, 1) }}
          </div>
          <div class="hero-text">
            <h2 class="hero-name">{{ resident.name }}</h2>
            <div class="hero-meta">
              <span class="chip">档案号 {{ resident.residentNo }}</span>
              <span class="chip">{{ genderLabel }}</span>
              <span class="chip" v-if="resident.birthDate">出生 {{ resident.birthDate }}</span>
              <span class="chip">{{ currentAdmission?.bedLabel ?? '未入住' }}</span>
            </div>
          </div>
        </div>
        <div class="hero-side">
          <el-tag v-if="resident.careLevel" :type="careTone[resident.careLevel] as any" size="large">
            {{ careLevelLabel[resident.careLevel] ?? resident.careLevel }}
          </el-tag>
          <span v-else class="muted">护理等级未评估</span>
        </div>
      </div>

      <div class="detail-grid">
        <div class="panel">
          <div class="panel-head">
            <span>基本信息</span>
            <span class="head-icon"><ZyIcon name="user" :size="15" /></span>
          </div>
          <div class="panel-body">
            <dl class="kv">
              <dt>出生日期</dt><dd>{{ resident.birthDate ?? '未填写' }}</dd>
              <dt>身份证号</dt><dd class="mono">{{ resident.idCardMasked ?? '未登记' }}</dd>
              <dt>联系电话</dt><dd>{{ resident.phone ?? '未填写' }}</dd>
              <dt>当前床位</dt><dd>{{ currentAdmission?.bedLabel ?? '未入住' }}</dd>
              <dt>紧急联系人</dt>
              <dd>
                {{ resident.contactName ?? '未登记' }}
                <span v-if="resident.contactRelation" class="muted">（{{ resident.contactRelation }}）</span>
                <span v-if="resident.contactPhone" class="muted contact-phone">{{ resident.contactPhone }}</span>
              </dd>
            </dl>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head">
            <span>护理员分配</span>
            <el-button v-if="auth.can('assignment:manage')" size="small" @click="assignVisible = true">分配</el-button>
          </div>
          <div class="panel-body">
            <div v-if="!resident.caregivers.length" class="empty-line">尚未分配护理员</div>
            <div v-for="c in resident.caregivers" :key="c.caregiverId" class="caregiver-item">
              <span class="caregiver-avatar">{{ c.caregiverName?.slice(0, 1) }}</span>
              <span class="caregiver-name">{{ c.caregiverName }}</span>
              <span class="muted">自 {{ c.startDate }}</span>
            </div>
          </div>
        </div>
      </div>

      <div class="panel" style="margin-top: 16px">
        <div class="panel-head">
          <span>健康与病史</span>
          <span class="head-icon"><ZyIcon name="heart" :size="15" /></span>
        </div>
        <div class="panel-body health">
          <div class="health-block">
            <div class="health-label">健康备注</div>
            <div class="health-text">{{ resident.healthNotes || '无' }}</div>
          </div>
          <div class="health-block" :class="{ 'allergy': resident.allergyNotes }">
            <div class="health-label">过敏信息</div>
            <div class="health-text">{{ resident.allergyNotes || '无' }}</div>
          </div>
        </div>
      </div>

      <div class="panel" style="margin-top: 16px">
        <div class="panel-head">
          <span>入住记录</span>
          <span class="head-icon"><ZyIcon name="bed" :size="15" /></span>
        </div>
        <div class="panel-body" style="padding-top: 0">
          <el-table :data="admissions" size="small">
            <el-table-column label="入住时间" min-width="150">
              <template #default="{ row }">{{ row.admitAt?.replace('T', ' ') }}</template>
            </el-table-column>
            <el-table-column label="退住时间" min-width="150">
              <template #default="{ row }">{{ row.dischargeAt?.replace('T', ' ') ?? '—' }}</template>
            </el-table-column>
            <el-table-column prop="bedLabel" label="床位" min-width="150" />
            <el-table-column label="状态" width="96">
              <template #default="{ row }">
                <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">
                  {{ row.status === 'ACTIVE' ? '在住' : '已退住' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </template>

    <el-dialog v-model="assignVisible" title="分配护理员" width="380px">
      <el-select v-model="selectedCaregiver" placeholder="选择护理员" style="width: 100%">
        <el-option v-for="c in caregivers" :key="c.id" :label="c.displayName" :value="c.id" />
      </el-select>
      <template #footer>
        <el-button @click="assignVisible = false">取消</el-button>
        <el-button type="primary" @click="doAssign">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.back {
  display: inline-flex; align-items: center; gap: 2px;
  background: none; border: none; cursor: pointer; font-family: inherit;
  color: var(--zyyh-muted); font-size: 12.5px; padding: 0; margin-bottom: 12px;
}
.back:hover { color: var(--zyyh-ink); }
.back-icon { transform: rotate(180deg); }

.hero {
  display: flex; align-items: center; justify-content: space-between; gap: 18px;
  padding: 20px 24px; margin-bottom: 16px;
  background: linear-gradient(150deg, #ffffff 0%, #f6f4fd 62%, #ece7fb 100%);
}
.hero-main { display: flex; align-items: center; gap: 16px; }
.hero-avatar {
  width: 58px; height: 58px; border-radius: 20px; flex: none;
  display: grid; place-items: center; font-size: 22px; font-weight: 650;
}
.hero-avatar.female { background: linear-gradient(155deg, #fbe3ec, #f3c6d8); color: var(--zyyh-rose-ink); }
.hero-avatar.male { background: linear-gradient(155deg, #e3eefd, #c6dbf7); color: var(--zyyh-sky-ink); }
.hero-name { margin: 0; font-size: 22px; font-weight: 650; letter-spacing: -.02em; }
.hero-meta { display: flex; flex-wrap: wrap; gap: 7px; margin-top: 8px; }
.hero-meta .chip { background: rgba(255, 255, 255, .75); }
.hero-side { display: flex; align-items: center; gap: 10px; }

.detail-grid { display: grid; gap: 16px; grid-template-columns: 1.5fr 1fr; }
@media (max-width: 960px) { .detail-grid { grid-template-columns: 1fr; } }

.head-icon {
  width: 28px; height: 28px; border-radius: 9px; display: grid; place-items: center;
  background: var(--zyyh-bg-2); color: var(--zyyh-muted);
}

.kv { display: grid; grid-template-columns: 92px 1fr; gap: 11px 12px; margin: 0; }
.kv dt { color: var(--zyyh-muted); font-size: 12.5px; }
.kv dd { margin: 0; font-size: 13.5px; color: var(--zyyh-ink-2); }
.mono { font-variant-numeric: tabular-nums; letter-spacing: .01em; }
.contact-phone { margin-left: 8px; }

.empty-line { color: var(--zyyh-muted); font-size: 13px; padding: 6px 0; }
.caregiver-item {
  display: flex; align-items: center; gap: 10px;
  padding: 9px 0; border-bottom: 1px solid var(--zyyh-line-soft); font-size: 13.5px;
}
.caregiver-item:last-child { border-bottom: none; }
.caregiver-avatar {
  width: 30px; height: 30px; border-radius: 50%; flex: none;
  display: grid; place-items: center; font-size: 12px; font-weight: 600;
  background: var(--zyyh-lilac-soft); color: var(--zyyh-lilac-ink);
}
.caregiver-name { flex: 1; font-weight: 500; }

.health { display: grid; gap: 14px; }
.health-block { border-radius: 16px; background: var(--zyyh-bg-2); padding: 14px 16px; }
.health-block.allergy { background: var(--zyyh-rose-soft); }
.health-label { font-size: 11.5px; color: var(--zyyh-muted); margin-bottom: 5px; }
.health-block.allergy .health-label { color: var(--zyyh-rose-ink); }
.health-text { font-size: 13.5px; line-height: 1.65; }
.health-block.allergy .health-text { color: var(--zyyh-danger); }

.muted { color: var(--zyyh-muted); font-size: 12px; }
</style>
