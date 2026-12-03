<script setup lang="ts">
import { reactive, ref } from 'vue'
import { isNavigationFailure, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import PulseArt from '@/shared/components/PulseArt.vue'
import ZyIcon from '@/shared/components/ZyIcon.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const loading = ref(false)
const form = reactive({ username: '', password: '' })
const errorText = ref('')

const demoAccounts = [
  { label: '护理主管', username: 'supervisor', password: 'Super@123456' },
  { label: '护理员', username: 'caregiver', password: 'Care@123456' },
  { label: '管理员', username: 'admin', password: 'Admin@123456' }
]

function fill(account: { username: string; password: string }) {
  form.username = account.username
  form.password = account.password
}

async function submit() {
  if (!form.username || !form.password) {
    errorText.value = '请输入账号和密码'
    return
  }
  loading.value = true
  errorText.value = ''
  try {
    await auth.login(form.username.trim(), form.password)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : auth.homePath
    const failure = await router.push(redirect)
    if (isNavigationFailure(failure)) {
      throw new Error('当前账号无法进入该页面，请联系管理员检查首页权限')
    }
  } catch (e: any) {
    errorText.value = e?.message ?? '登录失败'
    ElMessage.error(errorText.value)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-shell">
      <!-- 左：玻璃心脏 / DNA / 心电线 -->
      <section class="art-panel">
        <div class="art-head">
          <div class="art-brand">
            <div class="brand-mark">智</div>
            <span>智颐云护</span>
          </div>
          <span class="art-badge">和孝养老 · 机构管理平台</span>
        </div>

        <div class="art-stage">
          <PulseArt />
          <div class="art-caption">
            <h2>让每一次照护<br />都有迹可循</h2>
            <p>老人档案、护理计划、任务执行与体检分析，在一处闭环。</p>
          </div>
        </div>

        <div class="art-foot">
          <div class="art-stat"><b>3</b><span>角色权限分域</span></div>
          <div class="art-stat"><b>100%</b><span>任务执行留痕</span></div>
          <div class="art-stat"><b>AI</b><span>报告与问答辅助</span></div>
        </div>
      </section>

      <!-- 右：登录表单 -->
      <section class="form-panel">
        <div class="form-inner">
          <div class="form-head">
            <h1>欢迎回来</h1>
            <p>使用机构分配的账号登录工作台</p>
          </div>

          <el-form @submit.prevent="submit" class="login-form" label-position="top">
            <el-form-item label="账号">
              <el-input v-model="form.username" size="large" autocomplete="username" placeholder="请输入账号">
                <template #prefix><ZyIcon name="user" :size="16" /></template>
              </el-input>
            </el-form-item>
            <el-form-item label="密码">
              <el-input v-model="form.password" type="password" size="large" show-password
                        autocomplete="current-password" placeholder="请输入密码" @keyup.enter="submit">
                <template #prefix><ZyIcon name="shield" :size="16" /></template>
              </el-input>
            </el-form-item>
            <div v-if="errorText" class="login-error">{{ errorText }}</div>
            <el-button type="primary" size="large" class="login-submit" :loading="loading" @click="submit">
              登录工作台
            </el-button>
          </el-form>

          <div class="demo">
            <div class="demo-title">演示账号 · 点击直接填入</div>
            <div class="demo-list">
              <button v-for="account in demoAccounts" :key="account.username" class="demo-item" type="button" @click="fill(account)">
                <span class="demo-label">{{ account.label }}</span>
                <code>{{ account.username }}</code>
              </button>
            </div>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100%;
  display: grid;
  place-items: center;
  padding: 22px;
  background:
    radial-gradient(900px 520px at 12% 0%, #eef0fb 0%, transparent 60%),
    radial-gradient(820px 460px at 92% 100%, #f5f0f7 0%, transparent 58%),
    var(--zyyh-bg);
}

.login-shell {
  width: min(1040px, 100%);
  min-height: min(660px, calc(100vh - 44px));
  display: grid;
  grid-template-columns: 1.08fr .92fr;
  gap: 18px;
  padding: 18px;
  background: rgba(255, 255, 255, .55);
  border: 1px solid rgba(255, 255, 255, .9);
  border-radius: 34px;
  box-shadow: 0 50px 90px -60px rgba(44, 36, 96, .6);
}

/* ---------- 左侧艺术面板 ---------- */

.art-panel {
  position: relative;
  border-radius: 24px;
  padding: 26px 28px 22px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  color: #fff;
  background:
    radial-gradient(520px 320px at 78% 18%, rgba(255, 255, 255, .55) 0%, transparent 62%),
    radial-gradient(420px 300px at 12% 92%, rgba(255, 255, 255, .35) 0%, transparent 60%),
    linear-gradient(158deg, #b9c4ef 0%, #a8b4ea 38%, #b7bdf0 70%, #cfd3f5 100%);
}
.art-panel::after {
  content: '';
  position: absolute; inset: 0;
  background: linear-gradient(120deg, rgba(255, 255, 255, .28) 0%, transparent 42%);
  pointer-events: none;
}

.art-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; position: relative; z-index: 2; }
.art-brand { display: flex; align-items: center; gap: 10px; font-weight: 650; letter-spacing: .01em; }
.brand-mark {
  width: 34px; height: 34px; border-radius: 12px; display: grid; place-items: center;
  background: rgba(255, 255, 255, .9); color: #4a44a8; font-size: 14px; font-weight: 700;
}
.art-badge {
  font-size: 11px; padding: 5px 12px; border-radius: 999px;
  background: rgba(255, 255, 255, .28); border: 1px solid rgba(255, 255, 255, .4);
  color: #2b2a52;
}

.art-stage {
  position: relative; z-index: 2;
  flex: 1;
  display: grid;
  align-items: center;
  margin: -6px -6px 0;
}
.art-stage :deep(.pulse-art) { width: 100%; max-height: 380px; }

.art-caption { position: relative; z-index: 2; margin-top: -14px; }
.art-caption h2 {
  margin: 0; font-size: 27px; line-height: 1.28; font-weight: 650;
  letter-spacing: -.015em; color: #232242;
}
.art-caption p { margin: 10px 0 0; font-size: 13px; line-height: 1.7; color: #454473; max-width: 330px; }

.art-foot {
  position: relative; z-index: 2;
  display: flex; gap: 10px; margin-top: 18px;
}
.art-stat {
  flex: 1; display: flex; flex-direction: column; gap: 2px;
  background: rgba(255, 255, 255, .32);
  border: 1px solid rgba(255, 255, 255, .45);
  border-radius: 14px; padding: 10px 12px;
}
.art-stat b { font-size: 15px; color: #232242; font-weight: 650; }
.art-stat span { font-size: 11px; color: #43416f; }

/* ---------- 右侧表单 ---------- */

.form-panel { display: grid; place-items: center; padding: 10px 14px; }
.form-inner { width: 100%; max-width: 348px; }

.form-head h1 { font-size: 26px; font-weight: 650; letter-spacing: -.02em; margin: 0; }
.form-head p { margin: 8px 0 0; font-size: 13px; color: var(--zyyh-muted); }

.login-form { margin-top: 28px; }
.login-form :deep(.el-form-item) { margin-bottom: 18px; }
.login-form :deep(.el-form-item__label) {
  color: var(--zyyh-ink-2); font-size: 12.5px; font-weight: 500; padding-bottom: 6px;
}
.login-form :deep(.el-input__prefix) { color: var(--zyyh-faint); }
.login-submit { width: 100%; height: 46px; margin-top: 4px; font-size: 14px; border-radius: 14px; }

.login-error {
  color: var(--zyyh-danger); font-size: 12.5px;
  background: var(--zyyh-rose-soft); border-radius: 12px;
  padding: 8px 12px; margin-bottom: 12px;
}

.demo { margin-top: 26px; padding-top: 18px; border-top: 1px solid var(--zyyh-line-soft); }
.demo-title { font-size: 11.5px; color: var(--zyyh-muted); margin-bottom: 10px; }
.demo-list { display: grid; gap: 6px; }
.demo-item {
  display: flex; justify-content: space-between; align-items: center;
  border: 1px solid transparent; background: var(--zyyh-bg-2);
  border-radius: 12px; padding: 9px 12px; cursor: pointer;
  font-size: 12.5px; color: var(--zyyh-ink); font-family: inherit;
  transition: background .16s var(--zyyh-ease), border-color .16s var(--zyyh-ease);
}
.demo-item:hover { background: var(--zyyh-lilac-soft); border-color: #ddd6f7; }
.demo-label { font-weight: 500; }
.demo-item code { color: var(--zyyh-muted); font-size: 11px; }

@media (max-width: 900px) {
  .login-shell { grid-template-columns: 1fr; min-height: 0; }
  .art-panel { display: none; }
  .form-panel { padding: 40px 18px; }
}
</style>
