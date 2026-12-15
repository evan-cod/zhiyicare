<script setup lang="ts">
import { computed, ref } from 'vue'
import { useLogin } from '@/features/auth/composables/useLogin'
import type { DemoAccount } from '@/features/auth/composables/useLogin'
import UiIcon from '@/ui/components/UiIcon.vue'
import BrandMark from '@/ui/components/BrandMark.vue'
import CareSculpture from './CareSculpture.vue'
const { form, loading, errorText, showDemo, demoAccounts, fill, submit } = useLogin()
const passwordVisible = ref(false)
const chosenUsername = ref<string | null>(null)
const selectedAccount = computed(() =>
  showDemo
    ? demoAccounts.find(
        (account) =>
          account.username === chosenUsername.value &&
          account.username === form.username &&
          account.password === form.password
      )
    : undefined
)
const roleDetails: Record<string, { icon: string; title: string; description: string; features: string[] }> = {
  supervisor: {
    icon: 'clipboard',
    title: '让全机构的照护，有条不紊',
    description: '统筹护理计划，跟进任务进度，审核分析报告。',
    features: ['老人档案', '护理计划', '报告审核']
  },
  caregiver: {
    icon: 'heart',
    title: '专注每一次细致的照护',
    description: '查看分配的老人，执行本人任务，记录照护过程。',
    features: ['我的老人', '本人任务', '护理知识']
  },
  admin: {
    icon: 'shield',
    title: '为照护团队，打理好工作空间',
    description: '管理账号与系统配置，维护床位结构和知识库。',
    features: ['账号管理', '床位结构', '知识库维护']
  }
}
const workspacePreview = computed(() =>
  selectedAccount.value
    ? roleDetails[selectedAccount.value.username]!
    : {
        icon: 'sparkles',
        title: '每个角色，都有专属工作空间',
        description: '选择一个演示角色，预览你的工作内容。',
        features: ['照护协作', '专业知识', '有序管理']
      }
)

function chooseAccount(account: DemoAccount) {
  if (loading.value) return
  chosenUsername.value = account.username
  passwordVisible.value = false
  errorText.value = ''
  fill(account)
}

function submitLogin() {
  if (!loading.value) void submit()
}
</script>
<template>
  <main class="login-page">
    <section class="login-story">
      <div class="login-brand"><BrandMark :size="54" /><strong>智颐云护</strong><small>ZHIYI CARE</small></div>
      <div class="story-copy">
        <span class="eyebrow">THOUGHTFUL CARE. BEAUTIFULLY CONNECTED.</span>
        <h1>让每一份照护，<br />都有温度。</h1>
        <p>串联日常照护与专业知识，<br />把更多时间，留给身边的每一位老人。</p>
      </div>
      <CareSculpture />
    </section>
    <section class="login-form-section" aria-labelledby="login-title">
      <div class="login-atmosphere" aria-hidden="true"><i></i><i></i><i></i></div>
      <div class="login-form-wrap">
        <header class="welcome-header">
          <div class="welcome-eyebrow"><span class="welcome-dot"></span>YOUR CARE WORKSPACE</div>
          <div class="welcome-title-row">
            <div>
              <h2 id="login-title">
                欢迎回来<span class="welcome-comma">，</span><br />开启今天的<span class="title-highlight">照护。</span>
              </h2>
              <p class="login-description">让日常更有序，让关怀更专注。</p>
            </div>
            <div class="welcome-emblem" aria-hidden="true">
              <span class="emblem-orbit"></span>
              <span class="emblem-tile"><UiIcon name="heart" :size="34" /></span>
              <span class="emblem-spark"><UiIcon name="sparkles" :size="19" /></span>
              <span class="emblem-dot"></span>
            </div>
          </div>
        </header>
        <div class="credential-card">
          <div class="credential-heading">
            <span class="credential-label"
              ><span class="credential-icon"><UiIcon name="lock" :size="16" /></span>登录工作空间</span
            >
            <span class="credential-caption">从这里，开始新的一天</span>
          </div>
          <form novalidate :aria-busy="loading" @submit.prevent="submitLogin">
            <div class="login-field">
              <label for="login-username">账号<span>机构账号</span></label>
              <div class="input-shell">
                <UiIcon name="user" :size="20" />
                <input
                  id="login-username"
                  v-model="form.username"
                  autocomplete="username"
                  autocapitalize="none"
                  :spellcheck="false"
                  placeholder="请输入你的账号"
                  :aria-describedby="errorText ? 'login-error' : undefined"
                  :disabled="loading"
                />
              </div>
            </div>
            <div class="login-field">
              <label for="login-password">密码<span>你的专属通行凭证</span></label>
              <div class="input-shell">
                <UiIcon name="lock" :size="19" />
                <input
                  id="login-password"
                  v-model="form.password"
                  autocomplete="current-password"
                  :type="passwordVisible ? 'text' : 'password'"
                  placeholder="请输入密码"
                  :aria-describedby="errorText ? 'login-error' : undefined"
                  :disabled="loading"
                />
                <button
                  class="password-toggle"
                  type="button"
                  :aria-label="passwordVisible ? '隐藏密码' : '显示密码'"
                  :aria-pressed="passwordVisible"
                  aria-controls="login-password"
                  :disabled="loading"
                  @click="passwordVisible = !passwordVisible"
                >
                  <UiIcon name="eye" :size="19" /><span
                    v-if="passwordVisible"
                    class="eye-slash"
                    aria-hidden="true"
                  ></span>
                </button>
              </div>
            </div>
            <p v-if="errorText" id="login-error" role="alert" class="error-state">
              <UiIcon name="warning" :size="16" />{{ errorText }}
            </p>
            <button class="login-submit" type="submit" :disabled="loading">
              <span>{{ loading ? '正在验证…' : '进入工作台' }}</span>
              <span class="submit-arrow"
                ><span v-if="loading" class="login-spinner" aria-hidden="true"></span
                ><UiIcon v-else name="arrow-right" :size="22"
              /></span>
            </button>
          </form>
        </div>
        <div v-if="showDemo" class="demo-accounts">
          <div class="demo-heading">
            <h3>以你的角色，进入照护日常</h3>
            <span>本地演示</span>
          </div>
          <p class="demo-description">选择角色自动填入账号，再点击进入工作台。</p>
          <div class="demo-grid" role="group" aria-label="选择演示角色">
            <button
              v-for="account in demoAccounts"
              :key="account.username"
              type="button"
              :class="[
                'role-card',
                `role-${account.username}`,
                { 'is-selected': selectedAccount?.username === account.username }
              ]"
              :aria-label="`填入${account.label}演示账号`"
              :aria-pressed="selectedAccount?.username === account.username"
              :disabled="loading"
              @click="chooseAccount(account)"
            >
              <span class="role-card-top"
                ><span class="role-icon"><UiIcon :name="roleDetails[account.username]!.icon" :size="23" /></span
                ><span class="role-check"
                  ><UiIcon
                    :name="selectedAccount?.username === account.username ? 'check' : 'arrow-up-right'"
                    :size="14" /></span
              ></span>
              <strong>{{ account.label }}</strong><small>{{ account.scope }}</small>
            </button>
          </div>
          <div class="workspace-preview" aria-live="polite" aria-atomic="true">
            <div :key="selectedAccount?.username ?? 'intro'" class="preview-content">
              <span class="preview-icon"><UiIcon :name="workspacePreview.icon" :size="22" /></span>
              <div class="preview-copy">
                <strong>{{ workspacePreview.title }}</strong>
                <p>{{ workspacePreview.description }}</p>
                <div class="preview-tags">
                  <span v-for="feature in workspacePreview.features" :key="feature">{{ feature }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>
        <p class="login-hint">
          <UiIcon name="shield" :size="15" /><span
            >专属账号 · 授权访问<span class="hint-detail">工作范围由账号角色与授权决定</span></span
          >
        </p>
      </div>
    </section>
  </main>
</template>
<style scoped>
.login-page {
  min-height: 100dvh;
  padding: 18px;
  display: grid;
  grid-template-columns: minmax(0, 1.24fr) minmax(0, 1fr);
  background: #edf2f5;
  gap: 16px;
}
.login-story {
  position: relative;
  border-radius: 30px;
  background:
    radial-gradient(ellipse at 2% 0, #e8f3f8 0, transparent 56%), linear-gradient(150deg, #dcecf6, #bed7f1 65%, #aac9ed);
  padding: 38px 48px 26px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.login-brand {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 23px;
  letter-spacing: 1px;
}
.login-brand strong {
  font-weight: 700;
}
.login-brand small {
  font-size: 11px;
  letter-spacing: 2.5px;
  margin-left: 9px;
  font-weight: 500;
}
.story-copy {
  position: relative;
  z-index: 2;
  margin-top: 30px;
}
.story-copy .eyebrow {
  display: block;
  font-size: 10px;
  letter-spacing: 2px;
  margin-bottom: 20px;
}
.story-copy h1 {
  font-size: clamp(35px, 3.4vw, 54px);
  line-height: 1.35;
  letter-spacing: 1px;
  font-weight: 700;
}
.story-copy p {
  font-size: 13px;
  line-height: 1.9;
  margin-top: 14px;
}

.login-form-section {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  background:
    radial-gradient(ellipse at 100% 0, #dbeafa 0, transparent 48%),
    radial-gradient(ellipse at 0 100%, #dceaf340 0, transparent 52%), #fbfaf6;
  border: 1px solid #ffffffc9;
  border-radius: 30px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 28px 32px;
}
.login-atmosphere {
  position: absolute;
  inset: 0;
  z-index: -1;
  pointer-events: none;
  overflow: hidden;
}
.login-atmosphere i {
  position: absolute;
  width: 340px;
  height: 340px;
  right: -154px;
  top: -96px;
  border: 1px solid #93b8df30;
  border-radius: 50%;
}
.login-atmosphere i:nth-child(2) {
  width: 430px;
  height: 430px;
  right: -199px;
  top: -141px;
}
.login-atmosphere i:nth-child(3) {
  width: 520px;
  height: 520px;
  right: -244px;
  top: -186px;
}
.login-form-wrap {
  width: 100%;
  max-width: 480px;
  min-width: 0;
}
.welcome-header {
  margin-bottom: 18px;
  animation: login-arrive 650ms var(--ui-ease-out) both;
}
.welcome-eyebrow {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 10px;
  letter-spacing: 2.3px;
  font-weight: 600;
  margin-bottom: 15px;
}
.welcome-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #397cb8;
  box-shadow: 0 0 0 4px #397cb80d;
}
.welcome-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.welcome-title-row h2 {
  font-size: clamp(30px, 2.3vw, 38px);
  font-weight: 750;
  line-height: 1.3;
  letter-spacing: -1.5px;
}
.welcome-comma {
  margin-left: -3px;
}
.title-highlight {
  position: relative;
  white-space: nowrap;
  z-index: 0;
}
.title-highlight::after {
  content: '';
  position: absolute;
  left: 0;
  right: 4px;
  bottom: 3px;
  height: 12px;
  border-radius: 3px 8px 4px 8px;
  background: #afd4f1a6;
  z-index: -1;
}
.login-description {
  font-size: 13px;
  margin-top: 12px;
  line-height: 1.7;
}
.welcome-emblem {
  position: relative;
  width: 114px;
  height: 114px;
  flex-shrink: 0;
  margin: -14px 1px 0 0;
}
.emblem-tile {
  position: absolute;
  inset: 20px;
  display: grid;
  place-items: center;
  color: #2461a2;
  border-radius: 24px;
  background: linear-gradient(135deg, #ffffffed, #e7f3ffbd 40%, #aac9f0a8);
  border: 1.5px solid #fff;
  box-shadow:
    inset 1px 1px 12px #fff,
    0 12px 25px #5086b927;
  transform: rotate(-12deg);
  animation: emblem-float 6s ease-in-out infinite;
}
.emblem-tile :deep(svg) {
  fill: #c6e3fa9c;
  stroke-width: 1.5;
}
.emblem-orbit {
  position: absolute;
  inset: 2px;
  border-radius: 50%;
  border: 1px solid #acc7de8f;
  transform: rotate(-32deg) scaleY(0.7);
}
.emblem-spark {
  position: absolute;
  right: 2px;
  top: 11px;
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  color: #377cb6;
  border-radius: 11px;
  background: #fff;
  box-shadow: 0 4px 12px #618bb71a;
}
.emblem-dot {
  position: absolute;
  left: 6px;
  bottom: 18px;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: linear-gradient(135deg, #fff, #8fb9dd);
  box-shadow: 0 2px 6px #608cb22a;
}
.credential-card {
  position: relative;
  padding: 18px 20px;
  border: 1px solid #fff;
  border-radius: 24px;
  background: linear-gradient(135deg, #fffffff2, #ffffffa3);
  box-shadow:
    0 16px 45px #4b73960c,
    0 3px 8px #577d9805,
    inset 0 1px 0 #fff;
  animation: login-arrive 650ms 80ms var(--ui-ease-out) both;
}
.credential-card::before {
  content: '';
  position: absolute;
  height: 3px;
  top: -1px;
  left: 28px;
  right: 28px;
  border-radius: 50%;
  background: linear-gradient(90deg, transparent, #99bfe49c, transparent);
}
.credential-heading,
.credential-label {
  display: flex;
  align-items: center;
}
.credential-heading {
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.credential-label {
  gap: 8px;
  font-size: 13px;
  font-weight: 650;
}
.credential-icon {
  width: 29px;
  height: 29px;
  background: #eaf2fa;
  color: #326da8;
  border-radius: 9px;
  display: grid;
  place-items: center;
}
.credential-caption {
  font-size: 11px;
}
.login-form-wrap form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.login-field label {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 9px;
}
.login-field label span {
  font-size: 10px;
  font-weight: 400;
}
.input-shell {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 0 6px 0 16px;
  background: #f5f8fbbb;
  border: 1px solid #dce5ec;
  border-radius: 13px;
  transition:
    border-color 200ms,
    box-shadow 200ms,
    background-color 200ms;
}
.input-shell > svg {
  color: #527da3;
  transition: color 200ms;
}
.input-shell:focus-within {
  background: #fff;
  border-color: #538fc5;
  box-shadow:
    0 0 0 4px #7faddc1a,
    0 4px 14px #427cac0a;
}
.input-shell:focus-within > svg {
  color: #2168b0;
}
.input-shell input {
  height: 47px;
  min-width: 0;
  width: 100%;
  padding: 10px 0;
  border: 0;
  border-radius: 0;
  background: transparent;
  box-shadow: none;
  font-size: 14px;
  outline: none;
}
.password-toggle {
  position: relative;
  display: grid;
  place-items: center;
  width: 42px;
  height: 40px;
  flex-shrink: 0;
  color: #000;
  border: 0;
  border-radius: 9px;
  background: transparent;
  transition:
    background-color 180ms,
    transform var(--ui-motion-fast) var(--ui-ease-out);
}
@media (prefers-reduced-motion: no-preference) {
  .password-toggle:enabled:active {
    transform: scale(0.92);
  }
  .role-card:enabled:active {
    transform: translateY(-1px) scale(0.985);
  }
  .role-card.is-selected .role-check svg {
    animation: check-arrival var(--ui-motion-base) var(--ui-ease-out);
  }
  @keyframes check-arrival {
    from {
      transform: scale(0.65);
      opacity: 0;
    }
  }
}
.password-toggle:hover:not(:disabled) {
  background: #e5eef7;
}
.eye-slash {
  position: absolute;
  width: 22px;
  height: 1.5px;
  background: currentColor;
  transform: rotate(45deg);
  border-top: 1px solid #f5f8fb;
}
.login-submit {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 51px;
  border: 1px solid #1f5ca4;
  border-radius: 14px;
  margin-top: 2px;
  padding: 8px 11px 8px 21px;
  color: #fff;
  background: linear-gradient(110deg, #184c89, #286eb6 65%, #4c8bc4);
  box-shadow:
    0 7px 16px #2467a524,
    inset 0 1px 0 #ffffff30;
  font-size: 16px;
  font-weight: 600;
  letter-spacing: 1px;
  transition:
    transform 220ms var(--ui-ease-out),
    box-shadow 220ms,
    border-color 220ms;
}
.login-submit::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: -1;
  background: linear-gradient(110deg, transparent 20%, #ffffff1c 45%, transparent 70%);
  transform: translateX(-110%);
  transition: transform 700ms var(--ui-ease-out);
}
.login-submit:hover:not(:disabled),
.login-submit:focus-visible {
  transform: translateY(-2px);
  box-shadow:
    0 11px 22px #2467a532,
    inset 0 1px 0 #ffffff30;
}
.login-submit:hover:not(:disabled)::before,
.login-submit:focus-visible::before {
  transform: translateX(110%);
}
.login-submit:active:not(:disabled) {
  transform: translateY(0);
}
.submit-arrow {
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  background: #ffffff1c;
  border: 1px solid #ffffff21;
  border-radius: 10px;
  transition: transform 220ms;
}
.login-submit:hover:not(:disabled) .submit-arrow {
  transform: translateX(2px);
}
.login-submit:disabled {
  background: #e1eaf2;
  border-color: #cfdee9;
  box-shadow: none;
}
.login-spinner {
  width: 19px;
  height: 19px;
  border: 2px solid #0002;
  border-top-color: #000;
  border-radius: 50%;
  animation: login-spin 800ms linear infinite;
}
.demo-accounts {
  margin-top: 19px;
  animation: login-arrive 650ms 160ms var(--ui-ease-out) both;
}
.demo-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.demo-heading h3 {
  font-size: 15px;
  font-weight: 700;
}
.demo-heading > span {
  padding: 4px 8px;
  font-size: 10px;
  white-space: nowrap;
  border: 1px solid #dce4eb;
  border-radius: 7px;
  background: #ffffff8f;
}
.demo-description {
  font-size: 11px;
  margin: 6px 0 13px;
}
.demo-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}
.role-card {
  --role-tint: #d5e8f9;
  --role-color: #367bb5;
  position: relative;
  min-width: 0;
  padding: 11px 12px;
  text-align: left;
  display: flex;
  flex-direction: column;
  border: 1px solid #dfe7ec;
  background: #ffffffa8;
  border-radius: 16px;
  color: #000;
  box-shadow: 0 3px 8px #64829c03;
  transition:
    transform 240ms var(--ui-ease-out),
    background-color 240ms,
    border-color 240ms,
    box-shadow 240ms;
}
.role-caregiver {
  --role-tint: #dcf0eb;
  --role-color: #427d75;
}
.role-admin {
  --role-tint: #e6e3f7;
  --role-color: #7567a6;
}
.role-card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  width: 100%;
  margin-bottom: 7px;
}
.role-icon {
  display: grid;
  place-items: center;
  width: 33px;
  height: 33px;
  border-radius: 12px;
  background: linear-gradient(135deg, #fff, var(--role-tint));
  color: var(--role-color);
  border: 1px solid #ffffffd9;
  box-shadow: 0 3px 7px #6587a30a;
  transition: transform 240ms var(--ui-ease-out);
}
.role-check {
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  color: #466d91;
  transition:
    background-color 200ms,
    color 200ms;
}
.role-card strong {
  font-size: 14px;
  line-height: 1.4;
  font-weight: 700;
}
.role-card small {
  font-size: 11px;
  margin-top: 5px;
  line-height: 1.4;
}
.role-card:hover:not(:disabled),
.role-card:focus-visible {
  transform: translateY(-4px);
  border-color: #a3bed8;
  background: #fff;
  box-shadow: 0 9px 20px #50789912;
}
.role-card:hover:not(:disabled) .role-icon,
.role-card:focus-visible .role-icon {
  transform: rotate(-7deg);
}
.role-card.is-selected {
  border-color: #77a3cd;
  background: linear-gradient(135deg, #f4faff, #e4effa);
  box-shadow:
    0 0 0 1px #77a3cd30,
    0 6px 16px #5078990c;
}
.role-card.is-selected .role-check {
  background: #276caf;
  color: #fff;
}
.role-card:disabled {
  cursor: wait;
  filter: saturate(0.5);
}
.workspace-preview {
  margin-top: 13px;
  min-height: 94px;
  padding: 11px 13px;
  border: 1px solid #dce6ec;
  border-radius: 16px;
  background: linear-gradient(110deg, #e9f2f9b5, #f8fbfbaa);
}
.preview-content {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  animation: preview-arrive 350ms var(--ui-ease-out) both;
}
.preview-icon {
  width: 37px;
  height: 37px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  background: #ffffffb3;
  color: #467caa;
  border: 1px solid #fff;
  border-radius: 12px;
}
.preview-copy {
  min-width: 0;
}
.preview-copy strong {
  display: block;
  font-size: 12px;
  font-weight: 650;
  line-height: 1.7;
}
.preview-copy p {
  font-size: 11px;
  margin-top: 2px;
  line-height: 1.6;
}
.preview-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
.preview-tags span {
  background: #ffffffa6;
  border: 1px solid #dce6ed;
  border-radius: 5px;
  font-size: 9px;
  padding: 3px 7px;
}
.login-hint {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 11px;
  margin-top: 16px;
  text-align: center;
  animation: login-arrive 650ms 230ms var(--ui-ease-out) both;
}
.login-hint > svg {
  color: #5282a9;
}
.hint-detail {
  display: inline-block;
  margin-left: 12px;
  padding-left: 12px;
  border-left: 1px solid #cddce7;
  font-size: 10px;
}
.error-state {
  justify-content: flex-start;
  font-size: 12px;
  padding: 10px 12px;
  color: #000;
  border-radius: 10px;
  overflow-wrap: anywhere;
}
@keyframes login-arrive {
  from {
    opacity: 0;
    transform: translateY(14px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}
@keyframes preview-arrive {
  from {
    opacity: 0;
    transform: translateX(7px);
  }
  to {
    opacity: 1;
    transform: translateX(0);
  }
}
@keyframes emblem-float {
  0%,
  100% {
    transform: translateY(0) rotate(-12deg);
  }
  50% {
    transform: translateY(-5px) rotate(-6deg);
  }
}
@keyframes login-spin {
  to {
    transform: rotate(360deg);
  }
}
@media (min-width: 901px) {
  .login-page {
    height: 100dvh;
    min-height: 680px;
    padding: 14px;
    gap: 14px;
  }
  .login-story {
    padding: clamp(24px, 4vh, 38px) clamp(28px, 3vw, 48px) 20px;
  }
  .login-story :deep(.care-sculpture) {
    min-height: 0;
    margin-top: 4px;
  }
  .story-copy {
    margin-top: clamp(20px, 3.5vh, 30px);
  }
  .story-copy h1 {
    font-size: clamp(35px, 5.4vh, 50px);
  }
  .story-copy .eyebrow {
    margin-bottom: 16px;
  }
  .story-copy p {
    margin-top: 12px;
  }
}
@media (min-width: 1600px) {
  .login-story {
    padding: 36px 54px 20px;
  }
  .story-copy {
    margin-top: 28px;
  }
}
@media (max-width: 1100px) {
  .login-story {
    padding: 30px 28px 22px;
  }
  .login-brand {
    font-size: 21px;
  }
  .login-brand small {
    display: none;
  }
  .story-copy {
    margin-top: 38px;
  }
  .story-copy .eyebrow {
    max-width: 230px;
    line-height: 1.7;
  }
  .login-form-section {
    padding: 32px 22px;
  }
  .welcome-title-row h2 {
    font-size: 31px;
  }
  .welcome-emblem {
    width: 82px;
    height: 82px;
    margin-right: -8px;
  }
  .emblem-tile {
    inset: 12px;
    border-radius: 19px;
  }
  .credential-caption {
    display: none;
  }
  .credential-card {
    padding: 18px;
  }
  .role-card {
    padding: 12px 10px;
  }
  .hint-detail {
    display: block;
    border: 0;
    padding: 0;
    margin: 3px 0 0;
  }
}
@media (max-width: 900px) {
  .login-page {
    display: flex;
    flex-direction: column;
    padding: 10px;
    gap: 10px;
  }
  .login-story {
    min-height: 545px;
    padding: 22px 24px 18px;
    border-radius: 24px;
  }
  .login-brand {
    font-size: 21px;
    gap: 8px;
  }
  .login-brand :deep(svg) {
    width: 44px;
    height: 44px;
  }
  .login-brand small {
    display: block;
    font-size: 9px;
    margin-left: auto;
    letter-spacing: 1.5px;
  }
  .story-copy {
    margin-top: 24px;
  }
  .story-copy h1 {
    font-size: 32px;
    line-height: 1.35;
  }
  .story-copy .eyebrow {
    font-size: 9px;
    max-width: none;
    letter-spacing: 1.5px;
    margin-bottom: 12px;
  }
  .story-copy p {
    font-size: 12px;
    margin-top: 12px;
  }
  .story-copy p br {
    display: none;
  }
  .login-form-section {
    margin: 0;
    padding: 32px 18px 28px;
    border-radius: 24px;
  }
  .welcome-title-row h2 {
    font-size: 32px;
  }
  .welcome-eyebrow {
    font-size: 9px;
  }
  .welcome-emblem {
    width: 78px;
    height: 78px;
    margin-right: -6px;
  }
  .credential-card {
    padding: 17px;
    border-radius: 20px;
  }
  .demo-heading h3 {
    font-size: 13px;
  }
  .demo-grid {
    gap: 7px;
  }
  .role-card {
    padding: 12px 9px;
    border-radius: 13px;
  }
  .role-card strong {
    font-size: 13px;
  }
  .role-card small {
    font-size: 10px;
  }
  .role-icon {
    width: 33px;
    height: 33px;
    border-radius: 10px;
  }
  .workspace-preview {
    min-height: 124px;
    padding: 13px;
  }
  .preview-content {
    gap: 9px;
  }
}
@media (min-width: 901px) and (max-height: 900px) {
  .login-form-section {
    padding: 20px 28px;
  }
  .welcome-header {
    margin-bottom: 14px;
  }
  .welcome-eyebrow {
    margin-bottom: 10px;
  }
  .welcome-title-row h2 {
    font-size: 32px;
  }
  .welcome-emblem {
    width: 90px;
    height: 90px;
  }
  .emblem-tile {
    inset: 14px;
    border-radius: 20px;
  }
  .login-description {
    margin-top: 7px;
    font-size: 12px;
  }
  .credential-card {
    padding: 16px 18px;
  }
  .credential-heading {
    margin-bottom: 10px;
  }
  .login-form-wrap form {
    gap: 11px;
  }
  .login-field label {
    margin-bottom: 7px;
  }
  .input-shell input {
    height: 44px;
  }
  .login-submit {
    height: 48px;
    margin-top: 0;
  }
  .demo-accounts {
    margin-top: 15px;
  }
  .demo-description {
    margin: 4px 0 10px;
  }
  .role-card {
    padding: 10px 11px;
  }
  .role-card-top {
    margin-bottom: 6px;
  }
  .workspace-preview {
    min-height: 90px;
    margin-top: 10px;
    padding: 10px 12px;
  }
  .preview-tags {
    margin-top: 6px;
  }
  .login-hint {
    margin-top: 12px;
  }
}
@media (min-width: 901px) and (max-height: 780px) {
  .login-page {
    padding: 12px;
    gap: 12px;
  }
  .login-story {
    padding: 24px 32px 16px;
  }
  .login-story .login-brand :deep(svg) {
    width: 44px;
    height: 44px;
  }
  .story-copy {
    margin-top: 20px;
  }
  .story-copy .eyebrow {
    font-size: 9px;
    margin-bottom: 10px;
  }
  .story-copy h1 {
    font-size: 37px;
  }
  .story-copy p {
    font-size: 12px;
    margin-top: 8px;
  }
  .login-form-section {
    padding: 17px 24px;
  }
  .welcome-eyebrow {
    font-size: 9px;
    margin-bottom: 7px;
  }
  .welcome-title-row h2 {
    font-size: 28px;
  }
  .welcome-emblem {
    width: 76px;
    height: 76px;
  }
  .emblem-tile {
    inset: 11px;
    border-radius: 17px;
  }
  .login-description {
    margin-top: 5px;
  }
  .welcome-header {
    margin-bottom: 12px;
  }
  .credential-card {
    padding: 13px 16px;
    border-radius: 20px;
  }
  .credential-heading {
    margin-bottom: 8px;
  }
  .credential-icon {
    width: 25px;
    height: 25px;
  }
  .login-form-wrap form {
    gap: 9px;
  }
  .login-field label {
    margin-bottom: 5px;
  }
  .input-shell input {
    height: 42px;
  }
  .login-submit {
    height: 45px;
    font-size: 15px;
  }
  .submit-arrow {
    width: 31px;
    height: 31px;
  }
  .demo-accounts {
    margin-top: 12px;
  }
  .demo-heading h3 {
    font-size: 13px;
  }
  .demo-description {
    font-size: 10px;
    margin-bottom: 8px;
  }
  .role-card {
    padding: 9px 11px;
  }
  .role-icon {
    width: 29px;
    height: 29px;
    border-radius: 9px;
  }
  .role-icon :deep(svg) {
    width: 20px;
    height: 20px;
  }
  .role-card strong {
    font-size: 13px;
  }
  .role-card small {
    margin-top: 3px;
    font-size: 10px;
  }
  .workspace-preview {
    min-height: 82px;
    padding: 8px 11px;
    margin-top: 8px;
  }
  .preview-copy p {
    font-size: 10px;
  }
  .preview-tags span {
    padding: 2px 6px;
  }
  .login-hint {
    margin-top: 9px;
  }
}
@media (min-width: 901px) and (max-height: 740px) {
  .credential-heading {
    display: none;
  }
  .workspace-preview {
    min-height: 0;
  }
  .preview-tags {
    display: none;
  }
  .welcome-title-row h2 {
    font-size: 26px;
  }
  .welcome-emblem {
    width: 68px;
    height: 68px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .welcome-header,
  .credential-card,
  .demo-accounts,
  .login-hint,
  .preview-content,
  .emblem-tile,
  .login-spinner {
    animation: none;
  }
  .role-card:hover:not(:disabled),
  .role-card:focus-visible,
  .role-card:hover:not(:disabled) .role-icon,
  .role-card:focus-visible .role-icon,
  .login-submit:hover:not(:disabled),
  .login-submit:focus-visible,
  .login-submit:hover:not(:disabled) .submit-arrow {
    transform: none;
  }
}
</style>
