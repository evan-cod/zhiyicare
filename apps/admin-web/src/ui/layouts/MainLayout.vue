<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { getActiveNavPath, getNavItems, getRoleLabel, groupNavItems } from '@/router/navigation'
import { clickFeedback, vSlidingSelection } from '../composables/interaction'
import { useWorkspaceScroll } from '../composables/useWorkspaceScroll'
import UiIcon from '../components/UiIcon.vue'
import BrandMark from '../components/BrandMark.vue'
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const collapsed = ref(false)
const mobileOpen = ref(false)
const mobileToggle = ref<HTMLElement>()
const sidebar = ref<HTMLElement>()
watch(mobileOpen, async (open) => {
  await nextTick()
  if (!isMobile.value) return
  if (open) sidebar.value?.querySelector<HTMLElement>('.nav-link.active, .nav-link[aria-current="page"]')?.focus()
  else mobileToggle.value?.focus({ preventScroll: true })
})
const mainContent = ref<HTMLElement>()
const routeStage = ref<HTMLElement>()
const { progressBar, scrolled, showReturn, backToTop } = useWorkspaceScroll(mainContent, routeStage)
const mobileQuery = window.matchMedia('(max-width: 800px)')
const isMobile = ref(mobileQuery.matches)
function updateViewport(event: globalThis.MediaQueryListEvent) {
  isMobile.value = event.matches
  if (event.matches) {
    collapsed.value = false
    search.value = ''
  } else mobileOpen.value = false
}
mobileQuery.addEventListener('change', updateViewport)
onBeforeUnmount(() => mobileQuery.removeEventListener('change', updateViewport))
const profileOpen = ref(false)
const nav = computed(() => getNavItems(auth))
const groups = computed(() => groupNavItems(nav.value))
const activePath = computed(() => getActiveNavPath(nav.value, route.path))
const isAi = computed(() => route.path === '/ai')
const role = computed(() => getRoleLabel(auth))
const date = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  month: 'long',
  day: 'numeric',
  weekday: 'long'
}).format(new Date())
const search = ref('')
const searchInput = ref<HTMLInputElement>()
const profileButton = ref<globalThis.HTMLButtonElement>()
const highlighted = ref(0)
function dismissMenus(event: Event) {
  if (!(event.target instanceof window.Element)) return
  if (!event.target.closest('.profile')) profileOpen.value = false
  if (!event.target.closest('.nav-search')) search.value = ''
}
function closeProfile() {
  profileOpen.value = false
  profileButton.value?.focus()
}
function moveResult(direction: number) {
  const count = results.value.length
  if (count) highlighted.value = (highlighted.value + direction + count) % count
}
function focusSearch(event: KeyboardEvent) {
  if (event.key !== '/' || event.ctrlKey || event.metaKey || event.altKey || event.isComposing || isMobile.value) return
  const target = event.target as HTMLElement | null
  if (target?.closest('input, textarea, select, [contenteditable="true"]') || document.querySelector('dialog[open]'))
    return
  event.preventDefault()
  searchInput.value?.focus()
}
window.addEventListener('keydown', focusSearch)
document.addEventListener('pointerdown', dismissMenus)
document.addEventListener('focusin', dismissMenus)
onBeforeUnmount(() => {
  window.removeEventListener('keydown', focusSearch)
  document.removeEventListener('pointerdown', dismissMenus)
  document.removeEventListener('focusin', dismissMenus)
})
const results = computed(() =>
  search.value.trim() ? nav.value.filter((item) => item.label.includes(search.value.trim())) : []
)
// Keep the departing menu unchanged while clearing a query or navigating away.
const displayedResults = ref<typeof nav.value>([])
watch(results, (value) => {
  highlighted.value = 0
  if (search.value) displayedResults.value = value
})
function select(path: string) {
  search.value = ''
  void router.push(path)
}
async function logout() {
  await auth.logout()
  await router.push('/login')
}
watch(
  () => route.fullPath,
  () => {
    mobileOpen.value = false
    profileOpen.value = false
    search.value = ''
    if (mainContent.value) {
      mainContent.value.scrollTop = 0
      mainContent.value.scrollLeft = 0
    }
  },
  { flush: 'post' }
)
</script>
<template>
  <div
    class="app-shell"
    @keydown.esc="mobileOpen = false"
    @click.capture="clickFeedback"
    :class="{ 'nav-compact': collapsed, 'ai-shell': isAi }"
  >
    <Transition name="ui-fade">
      <button v-if="mobileOpen" class="mobile-backdrop" aria-label="关闭导航" @click="mobileOpen = false"></button>
    </Transition>
    <aside
      id="app-navigation"
      ref="sidebar"
      :inert="isMobile && !mobileOpen"
      class="sidebar"
      :class="{ 'mobile-open': mobileOpen }"
    >
      <RouterLink :to="auth.homePath" class="brand" aria-label="智颐云护首页"
        ><span class="brand-mark"><BrandMark :size="43" /></span
        ><span class="brand-word"><strong>智颐云护</strong><small>ZHIYI CARE</small></span></RouterLink
      >
      <button
        class="collapse-btn"
        :aria-label="collapsed ? '展开导航' : '收起导航'"
        :aria-expanded="!collapsed"
        aria-controls="app-navigation"
        @click="collapsed = !collapsed"
      >
        <UiIcon name="chevron-left" :size="14" />
      </button>
      <nav v-sliding-selection aria-label="主导航">
        <section v-for="[group, items] in groups" :key="group" class="nav-group">
          <div class="group-label">
            {{ group === '照护' ? '日常照护' : group === '智能' ? '智能支持' : '机构管理' }}
          </div>
          <RouterLink
            v-for="item in items"
            :key="item.path"
            :to="item.path"
            class="nav-link"
            @click="mobileOpen = false"
            :class="{ active: activePath === item.path }"
            :title="collapsed ? item.label : undefined"
            :aria-label="item.label"
            ><UiIcon :name="item.icon" /><span>{{ item.label }}</span
            ><UiIcon v-if="activePath === item.path" class="nav-arrow" name="arrow-up-right" :size="16"
          /></RouterLink>
        </section>
      </nav>
      <div class="sidebar-account">
        <span class="avatar">{{ auth.me?.displayName?.slice(0, 1) }}</span>
        <div>
          <strong>{{ auth.me?.displayName }}</strong><small>{{ role }}</small>
        </div>
        <button class="account-exit" :inert="collapsed" title="退出登录" aria-label="退出登录" @click="logout">
          <UiIcon name="logout" :size="18" />
        </button>
      </div>
    </aside>
    <div class="main-column" :inert="isMobile && mobileOpen">
      <header class="topbar" :class="{ scrolled: scrolled && !isAi }">
        <span ref="progressBar" class="scroll-progress" aria-hidden="true"></span>
        <div class="topbar-start">
          <button
            ref="mobileToggle"
            class="btn icon-btn mobile-toggle"
            aria-label="展开导航"
            :aria-expanded="mobileOpen"
            aria-controls="app-navigation"
            @click="mobileOpen = true"
          >
            <UiIcon name="menu" /></button
          ><span class="breadcrumb"
            >工作空间 <span>/</span> <strong>{{ route.meta.title }}</strong></span
          >
          <Transition name="ui-pop">
            <button
              v-if="showReturn && !isAi"
              class="btn small return-top"
              aria-label="返回顶部"
              title="返回顶部"
              @click="backToTop"
            >
              <UiIcon name="arrow-up" :size="15" /><span>返回顶部</span>
            </button>
          </Transition>
        </div>
        <div class="topbar-end">
          <div class="nav-search">
            <UiIcon name="search" :size="17" /><input
              ref="searchInput"
              v-model="search"
              aria-label="搜索功能"
              placeholder="搜索功能…"
              role="combobox"
              aria-autocomplete="list"
              aria-controls="function-results"
              :aria-expanded="!!search"
              :aria-activedescendant="search && results.length ? `option-${highlighted}` : undefined"
              @keydown.down.prevent="moveResult(1)"
              @keydown.up.prevent="moveResult(-1)"
              @keydown.enter="!$event.isComposing && results[highlighted] && select(results[highlighted].path)"
              @keydown.esc="search = ''"
            /><kbd>/</kbd>
            <Transition name="ui-pop">
              <div
                id="function-results"
                v-show="search"
                role="listbox"
                aria-label="匹配功能"
                :inert="!search"
                class="search-results"
              >
                <button
                  v-for="(item, index) in displayedResults"
                  :id="`option-${index}`"
                  :key="item.path"
                  role="option"
                  tabindex="-1"
                  :aria-selected="highlighted === index"
                  @pointermove="highlighted = index"
                  @mousedown.prevent
                  @click="select(item.path)"
                >
                  <UiIcon :name="item.icon" :size="17" />{{ item.label
                  }}<UiIcon name="arrow-up-right" :size="14" /></button
                ><span v-if="!displayedResults.length">没有匹配的功能</span>
              </div>
            </Transition>
          </div>
          <span class="top-date">{{ date }}</span>
          <div class="profile" @keydown.esc="closeProfile">
            <button
              ref="profileButton"
              class="profile-button"
              :aria-expanded="profileOpen"
              aria-label="当前账号"
              @click="profileOpen = !profileOpen"
            >
              <span class="avatar">{{ auth.me?.displayName?.slice(0, 1) }}</span><UiIcon
                name="chevron-down"
                :size="14"
              />
            </button>
            <Transition name="ui-pop">
              <div v-show="profileOpen" :inert="!profileOpen" class="profile-menu">
                <strong>{{ auth.me?.displayName }}</strong><small>{{ role }} · @{{ auth.me?.username }}</small
                ><button class="btn" @click="logout"><UiIcon name="logout" :size="16" />退出登录</button>
              </div>
            </Transition>
          </div>
        </div>
      </header>
      <main id="main-content" ref="mainContent" class="main-content" :class="{ 'ai-content': isAi }" tabindex="0">
        <RouterView v-slot="{ Component, route: pageRoute }">
          <!-- Enter only: outgoing pages dispose requests and streams immediately. -->
          <div :key="pageRoute.fullPath" ref="routeStage" class="route-stage"><component :is="Component" /></div>
        </RouterView>
      </main>
    </div>
  </div>
</template>
<style scoped>
.app-shell {
  position: relative;
  height: calc(100dvh - 16px);
  min-height: 0;
  margin: 8px;
  background: linear-gradient(125deg, #f2f7fa 0%, #f5f7f7 60%, #fbfaf4 100%);
  border: 1px solid #ffffffba;
  border-radius: 18px;
  display: grid;
  grid-template-columns: 210px minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  transition: grid-template-columns var(--ui-motion-slow) var(--ui-ease-out);
  overflow: clip;
}
.app-shell::before {
  content: '';
  position: absolute;
  inset: 0;
  pointer-events: none;
  background:
    radial-gradient(ellipse at 12% 48%, #deedf4b3, transparent 65%),
    radial-gradient(ellipse at 95% 80%, #e6e2f5ad, transparent 65%), linear-gradient(120deg, #f1f6f6, #faf8ef);
  opacity: 0;
  transition: opacity var(--ui-motion-slow) var(--ui-ease-out);
}
.sidebar {
  position: relative;
  min-height: 0;
  padding: 22px 14px 16px;
  border-right: 1px solid #dce5eb;
  display: flex;
  flex-direction: column;
  background: #edf3f7a3;
  z-index: 20;
  min-width: 0;
  transition: background-color var(--ui-motion-slow) var(--ui-ease-out);
}
.sidebar > nav {
  position: relative;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior-y: contain;
  margin: 24px -4px 0;
  padding: 0 4px;
}
.brand,
.sidebar-account {
  flex-shrink: 0;
}
.brand {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 0 6px;
  overflow: hidden;
}
.brand-mark {
  flex: 0 0 43px;
  position: relative;
  width: 43px;
  height: 43px;
  border-radius: 15px;
  background: linear-gradient(145deg, #ffffffc9, #e6f0f8a6);
  display: grid;
  place-items: center;
}
.brand-word {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  white-space: nowrap;
}
.brand-word strong {
  font-size: 21px;
  font-weight: 600;
  letter-spacing: 1px;
}
.brand-word small {
  font-size: 10px;
  letter-spacing: 2px;
  color: var(--ui-muted);
}
.collapse-btn {
  position: absolute;
  top: 34px;
  right: -12px;
  border: 1px solid #e0e8ee;
  background: #fff;
  border-radius: 50%;
  width: 24px;
  height: 24px;
  display: grid;
  place-items: center;
  color: var(--ui-muted);
  transition:
    color var(--ui-motion-fast),
    box-shadow var(--ui-motion-fast),
    background-color var(--ui-motion-fast);
}
.collapse-btn:hover {
  color: var(--ui-blue);
  box-shadow: 0 3px 12px #2168b025;
  background: #f6faff;
}
.collapse-btn > svg {
  transition: transform var(--ui-motion-slow) var(--ui-ease-out);
}
.nav-compact .collapse-btn > svg {
  transform: rotate(180deg);
}
.nav-group {
  margin-bottom: 18px;
}
.group-label {
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 1px;
  color: var(--ui-muted);
  margin: 0 14px 8px;
  white-space: nowrap;
  overflow: hidden;
}
.nav-link {
  position: relative;
  display: flex;
  align-items: center;
  gap: 13px;
  padding: 10px 14px;
  min-height: 40px;
  border-radius: 12px;
  margin: 3px 0;
  color: var(--ui-muted);
  font-size: 13px;
  overflow: hidden;
  transition:
    background-color var(--ui-motion-fast),
    color var(--ui-motion-fast),
    box-shadow var(--ui-motion-fast);
}
.nav-link > span {
  min-width: 0;
  white-space: nowrap;
  flex: 1;
}
.nav-link.active {
  background: #fff;
  color: var(--ui-ink);
  font-weight: 700;
  box-shadow: 0 3px 14px #748a9b05;
}
.nav-link.active > svg:first-child {
  color: var(--ui-blue);
}
.nav-link:not(.active):hover {
  background: #ffffff9e;
}
.nav-arrow {
  position: absolute;
  right: 14px;
  color: var(--ui-blue);
}
.sidebar-account {
  position: relative;
  margin-top: auto;
  display: flex;
  gap: 10px;
  align-items: center;
  border-top: 1px solid #dce5eb;
  padding: 14px 11px 2px;
  overflow: hidden;
}
.sidebar-account > div {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
  white-space: nowrap;
  padding-right: 20px;
}
.sidebar-account strong,
.sidebar-account small {
  overflow: hidden;
  text-overflow: ellipsis;
}
.sidebar-account strong {
  font-size: 12px;
  font-weight: 500;
}
.sidebar-account small {
  font-size: 12px;
  color: var(--ui-muted);
}
.sidebar-account .avatar {
  width: 33px;
  height: 33px;
  background: #dde8f3;
}
.account-exit {
  position: absolute;
  right: 4px;
  border: 0;
  background: none;
  color: var(--ui-muted);
  padding: 5px;
}
.main-column {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  min-width: 0;
}
.route-stage {
  min-width: 0;
  animation: ui-page-in var(--ui-motion-base) var(--ui-ease-out);
}
.topbar {
  position: relative;
  z-index: 10;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 24px;
  gap: 20px;
  height: 64px;
}
.topbar-start,
.topbar-end {
  display: flex;
  align-items: center;
  gap: 22px;
}
.breadcrumb {
  font-size: 12px;
  color: var(--ui-muted);
  white-space: nowrap;
}
.breadcrumb span {
  margin: 0 13px;
  color: var(--ui-muted);
}
.breadcrumb strong {
  font-weight: 600;
  color: var(--ui-muted);
}
.nav-search {
  position: relative;
  display: flex;
  align-items: center;
  gap: 9px;
  color: var(--ui-muted);
}
.nav-search input {
  width: 138px;
  min-height: 32px;
  padding: 6px 0;
  border: 0;
  background: none;
  font-size: 12px;
  box-shadow: none;
}
.nav-search kbd {
  font: 10px inherit;
  border: 1px solid #d9e2e8;
  border-radius: 5px;
  padding: 1px 5px;
}
.search-results,
.profile-menu {
  position: absolute;
  z-index: 30;
  background: #fff;
  border: 1px solid var(--ui-border);
  box-shadow: var(--ui-shadow);
  border-radius: 16px;
  padding: 12px;
  min-width: 230px;
  right: 0;
  top: 45px;
}
.search-results button {
  border: 0;
  background: none;
  padding: 12px;
  display: flex;
  gap: 10px;
  align-items: center;
  width: 100%;
  border-radius: 9px;
  font-size: 12px;
}
.search-results button[aria-selected='true'] {
  background: #eff5fa;
}
.search-results button svg:last-child {
  margin-left: auto;
}
.search-results > span {
  font-size: 12px;
  display: block;
  padding: 12px;
}
.top-date {
  font-size: 12px;
  color: var(--ui-muted);
  padding-left: 22px;
  border-left: 1px solid #dce5eb;
  white-space: nowrap;
}
.profile {
  position: relative;
}
.profile-button {
  display: flex;
  align-items: center;
  gap: 9px;
  border: 0;
  background: none;
  color: var(--ui-muted);
}
.profile-button > svg {
  transition: transform var(--ui-motion-base) var(--ui-ease-out);
}
.profile-button[aria-expanded='true'] > svg {
  transform: rotate(180deg);
}
.profile-button .avatar {
  width: 33px;
  height: 33px;
  font-size: 12px;
  background: #e0eaf4;
  border: 2px solid #fff;
}
.profile-menu {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.profile-menu strong {
  font-size: 14px;
}
.profile-menu small {
  font-size: 12px;
  color: var(--ui-muted);
}
.main-content {
  padding: 8px 24px 20px;
  flex: 1;
  min-height: 0;
  overflow: auto;
  overscroll-behavior-y: contain;
  scrollbar-gutter: stable;
}
/* Keep the fixed header quiet until content passes under it. */
.topbar {
  transition:
    box-shadow var(--ui-motion-base),
    background-color var(--ui-motion-base);
}
.topbar.scrolled {
  background: #ffffff9e;
  box-shadow: 0 5px 16px #36536b0d;
}
.scroll-progress {
  position: absolute;
  pointer-events: none;
  inset: auto 0 0;
  height: 2px;
  background: var(--ui-glass);
  transform: scaleX(0);
  transform-origin: left;
  opacity: 0;
  transition: opacity var(--ui-motion-fast);
}
.topbar.scrolled .scroll-progress {
  opacity: 1;
}
.return-top {
  color: var(--ui-blue);
  background: var(--ui-surface);
  gap: 4px;
}
.nav-link > svg:first-child,
.profile-button .avatar,
.account-exit svg,
.search-results button svg:last-child {
  transition:
    transform var(--ui-motion-base) var(--ui-ease-out),
    color var(--ui-motion-fast),
    box-shadow var(--ui-motion-fast);
}
:is(.profile-button:hover, .profile-button[aria-expanded='true']) .avatar {
  box-shadow: 0 0 0 3px #88a8d942;
}
.search-results button {
  transition: background-color var(--ui-motion-fast);
}
.search-results button[aria-selected='true'] svg:last-child,
.nav-link:is(:hover, :focus-visible) > svg:first-child,
.account-exit:hover svg {
  color: var(--ui-blue);
}
@media (prefers-reduced-motion: no-preference) {
  .nav-link:is(:hover, :focus-visible) > svg:first-child {
    transform: translateX(2px);
  }
  .account-exit:hover svg {
    transform: translateX(2px);
  }
  .search-results button[aria-selected='true'] svg:last-child {
    transform: translate(2px, -2px);
  }
}
.mobile-toggle,
.mobile-backdrop {
  display: none;
}
.nav-compact {
  grid-template-columns: 84px minmax(0, 1fr);
}
.brand-word,
.group-label,
.nav-link > span,
.nav-arrow,
.sidebar-account > div,
.account-exit {
  opacity: 1;
  transform: translateX(0);
  transition:
    opacity var(--ui-motion-base) var(--ui-ease-out) 70ms,
    transform var(--ui-motion-slow) var(--ui-ease-out),
    visibility 0s;
}
.nav-compact .brand-word,
.nav-compact .group-label,
.nav-compact .nav-link span,
.nav-compact .nav-arrow,
.nav-compact .sidebar-account > div,
.nav-compact .account-exit {
  opacity: 0;
  transform: translateX(-6px);
  visibility: hidden;
  pointer-events: none;
  transition:
    opacity var(--ui-motion-fast) var(--ui-ease-out),
    transform var(--ui-motion-base) var(--ui-ease-out),
    visibility 0s var(--ui-motion-fast);
}
.ai-shell::before {
  opacity: 1;
}
.ai-shell .sidebar {
  background: #edf1f78c;
}
.ai-content {
  padding-top: 0;
  /* The transcript owns scrolling; the workspace and composer stay inside the viewport. */
  overflow: hidden;
  scrollbar-gutter: auto;
}
.ai-content .route-stage {
  height: 100%;
  min-height: 0;
}
@media (min-width: 1600px) {
  .app-shell {
    grid-template-columns: 220px minmax(0, 1fr);
  }
  .main-content {
    padding-left: 28px;
    padding-right: 28px;
  }
  .topbar {
    padding-left: 28px;
    padding-right: 28px;
  }
  .nav-link {
    font-size: 14px;
  }
  .brand-word strong {
    font-size: 23px;
  }
  .nav-compact {
    grid-template-columns: 84px minmax(0, 1fr);
  }
}
@media (max-width: 1150px) {
  .app-shell {
    grid-template-columns: 200px minmax(0, 1fr);
  }
  .sidebar {
    padding-left: 13px;
    padding-right: 13px;
  }
  .brand-word strong {
    font-size: 19px;
  }
  .brand {
    padding: 0 6px;
  }
  .topbar {
    padding: 12px 20px;
  }
  .main-content {
    padding: 8px 20px 20px;
  }
  .top-date {
    display: none;
  }
  .nav-compact {
    grid-template-columns: 84px minmax(0, 1fr);
  }
}
@media (max-width: 800px) {
  .app-shell,
  .nav-compact {
    display: block;
    margin: 0;
    border-radius: 0;
    height: 100dvh;
  }
  .sidebar,
  .nav-compact .sidebar {
    position: fixed;
    top: 0;
    bottom: 0;
    left: 0;
    width: 230px;
    height: 100dvh;
    transform: translateX(calc(-100% - 16px));
    visibility: hidden;
    transition:
      transform var(--ui-motion-slow) var(--ui-ease-out),
      visibility 0s var(--ui-motion-slow);
    background: #edf3f7;
  }
  .sidebar.mobile-open {
    transform: translateX(0);
    visibility: visible;
    transition-delay: 0s;
  }
  .breadcrumb span {
    margin-inline: 6px;
  }
  .return-top span {
    display: none;
  }
  .return-top {
    width: 32px;
    padding: 0;
  }
  .mobile-toggle {
    display: flex;
  }
  .mobile-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    border: 0;
    background: #20334445;
    z-index: 19;
  }
  .topbar {
    height: 64px;
    padding: 12px 16px;
  }
  .main-content {
    padding: 8px 16px 20px;
  }
  .topbar-start {
    gap: 10px;
  }
  .nav-search {
    display: none;
  }
  .topbar-end {
    gap: 10px;
  }
  .collapse-btn {
    display: none;
  }
  .breadcrumb {
    font-size: 12px;
  }
}
</style>
