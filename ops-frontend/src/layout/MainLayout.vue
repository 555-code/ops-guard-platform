<template>
  <div class="layout-root">
    <!-- 移动端抽屉遮罩 -->
    <div
      v-if="mobileMenuOpen"
      class="mobile-backdrop"
      aria-hidden="true"
      @click="mobileMenuOpen = false"
    />

    <!-- 左侧纤细可折叠导航栏（移动端自动切换为抽屉） -->
    <aside
      class="layout-sidebar"
      :class="{ 'is-collapsed': collapsed, 'is-mobile-open': mobileMenuOpen }"
      aria-label="主导航"
    >
      <div class="brand-bar">
        <svg class="brand-mark" viewBox="0 0 24 24" width="22" height="22" aria-hidden="true">
          <path
            d="M12 2.5L4.5 5.8v5.7c0 4.8 3.2 9.1 7.5 10.5 4.3-1.4 7.5-5.7 7.5-10.5V5.8L12 2.5z"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linejoin="round"
          />
          <path
            d="M8.8 12.1l2.2 2.2 4.3-4.6"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
        <span v-show="!collapsed" class="brand-wordmark">OpsGuard</span>
      </div>

      <nav class="sidebar-nav">
        <el-menu
          :default-active="route.path"
          :collapse="collapsed"
          :collapse-transition="false"
          router
          class="ops-menu"
        >
          <template v-for="item in displayMenus" :key="item.routePath || item.id">
            <el-sub-menu v-if="item.children && item.children.length" :index="item.routePath || String(item.id)">
              <template #title>
                <el-icon v-if="item.icon"><component :is="item.icon" /></el-icon>
                <span>{{ item.menuName }}</span>
              </template>
              <el-menu-item
                v-for="child in item.children"
                :key="child.routePath"
                :index="child.routePath"
              >
                <el-icon v-if="child.icon"><component :is="child.icon" /></el-icon>
                <template #title>{{ child.menuName }}</template>
              </el-menu-item>
            </el-sub-menu>

            <el-menu-item v-else :index="item.routePath">
              <el-icon v-if="item.icon"><component :is="item.icon" /></el-icon>
              <template #title>{{ item.menuName }}</template>
            </el-menu-item>
          </template>
        </el-menu>
      </nav>
    </aside>

    <!-- 右侧顶栏与内容区 -->
    <div class="layout-body">
      <header class="layout-topbar">
        <div class="topbar-left">
          <button
            type="button"
            class="icon-btn"
            :aria-label="collapsed ? '展开侧边栏' : '折叠侧边栏'"
            @click="toggleSidebar"
          >
            <el-icon :size="18">
              <Expand v-if="collapsed" />
              <Fold v-else />
            </el-icon>
          </button>

          <nav class="breadcrumb" aria-label="当前位置">
            <span v-if="route.meta.group" class="breadcrumb-parent">{{ route.meta.group }}</span>
            <span v-if="route.meta.group" class="breadcrumb-sep">/</span>
            <span class="breadcrumb-current">{{ route.meta.title || '工作台' }}</span>
          </nav>
        </div>

        <div class="topbar-right">
          <span class="role-label">{{ roleDisplayName }}</span>
          <span class="user-name">{{ authStore.user?.realName || authStore.user?.username || '已登录用户' }}</span>
          <button type="button" class="text-btn" @click="handleLogout">退出</button>
        </div>
      </header>

      <main class="layout-main">
        <router-view />
      </main>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const collapsed = ref(false)
const mobileMenuOpen = ref(false)

function toggleSidebar() {
  if (window.innerWidth <= 900) {
    mobileMenuOpen.value = !mobileMenuOpen.value
  } else {
    collapsed.value = !collapsed.value
  }
}

watch(
  () => route.path,
  () => {
    mobileMenuOpen.value = false
  }
)

const fallbackMenus = [
  { id: 1, menuName: '运维态势大屏', routePath: '/dashboard', icon: 'DataBoard', children: [] },
  { id: 2, menuName: '智能分析工作台', routePath: '/analysis', icon: 'Cpu', children: [] },
  {
    id: 3,
    menuName: '运维文档中心',
    routePath: '/doc',
    icon: 'Document',
    children: [
      { id: 4, menuName: '文档与目录管理', routePath: '/doc/list', icon: 'FolderOpened' },
      { id: 5, menuName: '查重报告记录', routePath: '/doc/plagiarism', icon: 'DocumentCopy' },
      { id: 6, menuName: '文档审核中心', routePath: '/doc/audit', icon: 'Stamp' }
    ]
  },
  { id: 7, menuName: '运维设备台账', routePath: '/asset', icon: 'Monitor', children: [] },
  {
    id: 8,
    menuName: '安全知识库',
    routePath: '/kb',
    icon: 'Reading',
    children: [
      { id: 9, menuName: '智能体知识问答', routePath: '/kb/qa', icon: 'ChatDotRound' },
      { id: 10, menuName: '知识切片管理', routePath: '/kb/chunks', icon: 'Files' }
    ]
  },
  { id: 11, menuName: '风险处置工单', routePath: '/ticket', icon: 'Tickets', children: [] }
]

const displayMenus = computed(() => (authStore.menus?.length ? authStore.menus : fallbackMenus))

const roleDisplayName = computed(() => {
  const roles = authStore.roles
  if (roles.includes('ADMIN')) return '系统管理员'
  if (roles.includes('OPS_LEAD')) return '运维主管'
  return '运维工程师'
})

async function handleLogout() {
  await authStore.logout()
  router.push('/login')
}
</script>

<style scoped>
.layout-root {
  display: flex;
  min-height: 100vh;
  background-color: var(--bg-canvas);
}

.layout-sidebar {
  width: var(--sidebar-width);
  flex-shrink: 0;
  background-color: var(--bg-surface);
  border-right: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  transition: width var(--transition-fast);
}

.layout-sidebar.is-collapsed {
  width: var(--sidebar-collapsed);
}

.brand-bar {
  height: var(--topbar-height);
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 20px;
  border-bottom: 1px solid var(--border-subtle);
  color: var(--color-primary);
}

.brand-mark {
  flex-shrink: 0;
}

.brand-wordmark {
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--text-primary);
  white-space: nowrap;
}

.sidebar-nav {
  flex: 1;
  overflow-y: auto;
  padding: 10px 8px;
}

.ops-menu {
  border-right: none;
  background-color: transparent;
  --el-menu-item-height: 40px;
  --el-menu-sub-item-height: 38px;
  --el-menu-text-color: var(--text-secondary);
  --el-menu-hover-bg-color: var(--bg-subtle);
  --el-menu-active-color: var(--color-primary);
}

:deep(.el-menu-item),
:deep(.el-sub-menu__title) {
  border-radius: var(--radius-control);
  margin-bottom: 2px;
  font-size: var(--text-body);
}

:deep(.el-menu-item.is-active) {
  background-color: var(--color-primary-soft);
  font-weight: 500;
}

.layout-body {
  flex: 1;
  min-width: 0;
  overflow-x: hidden;
  display: flex;
  flex-direction: column;
}

.mobile-backdrop {
  display: none;
}

.layout-topbar {
  height: var(--topbar-height);
  background-color: var(--bg-surface);
  border-bottom: 1px solid var(--border-subtle);
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  position: sticky;
  top: 0;
  z-index: 20;
}

.topbar-left,
.topbar-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border: 1px solid transparent;
  border-radius: var(--radius-control);
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition: background-color var(--transition-fast), color var(--transition-fast);
}

.icon-btn:hover {
  background-color: var(--bg-subtle);
  color: var(--text-primary);
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--text-body);
}

.breadcrumb-parent,
.breadcrumb-sep {
  color: var(--text-muted);
}

.breadcrumb-current {
  color: var(--text-primary);
  font-weight: 500;
}

.role-label {
  font-size: var(--text-meta);
  color: var(--text-muted);
  padding-right: 10px;
  border-right: 1px solid var(--border-subtle);
}

.user-name {
  font-size: var(--text-body);
  font-weight: 500;
  color: var(--text-primary);
}

.text-btn {
  border: none;
  background: transparent;
  padding: 4px 8px;
  border-radius: var(--radius-control);
  font-size: var(--text-meta);
  color: var(--text-muted);
  cursor: pointer;
  transition: background-color var(--transition-fast), color var(--transition-fast);
}

.text-btn:hover {
  background-color: var(--bg-subtle);
  color: var(--text-primary);
}

.layout-main {
  flex: 1;
  padding: 24px;
  overflow-y: auto;
}

@media (max-width: 900px) {
  .mobile-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    background-color: rgba(15, 23, 42, 0.35);
    z-index: 35;
  }
  .layout-sidebar {
    position: fixed;
    top: 0;
    bottom: 0;
    left: 0;
    width: var(--sidebar-width);
    z-index: 40;
    transform: translateX(-100%);
    transition: transform var(--transition-fast);
  }
  .layout-sidebar.is-mobile-open {
    transform: translateX(0);
  }
  .layout-main {
    padding: 16px;
  }
  .layout-topbar {
    padding: 0 14px;
  }
  .role-label,
  .breadcrumb-parent,
  .breadcrumb-sep {
    display: none;
  }
}
</style>
