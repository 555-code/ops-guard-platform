<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">{{ route.meta.title || '系统管理' }}</h1>
        <p class="page-subtitle">维护 RBAC 账号角色、系统数据字典与 AOP 操作审计日志</p>
      </div>
    </div>

    <section class="surface-panel">
      <el-tabs v-model="activeTab" @tab-change="loadActiveTab">
        <el-tab-pane label="用户管理" name="users">
          <el-table :data="users" border>
            <el-table-column prop="id" label="ID" width="76" class-name="tabular-nums" />
            <el-table-column prop="username" label="账号" width="130" class-name="mono-text" />
            <el-table-column prop="realName" label="姓名" width="130" />
            <el-table-column prop="deptName" label="部门" min-width="150" />
            <el-table-column prop="email" label="邮箱" min-width="180" />
            <el-table-column prop="lastLoginAt" label="最后登录" width="170" class-name="tabular-nums" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="角色管理" name="roles">
          <el-table :data="roles" border>
            <el-table-column prop="roleCode" label="角色编码" width="160" class-name="mono-text" />
            <el-table-column prop="roleName" label="角色名称" width="140" />
            <el-table-column prop="description" label="权限说明" min-width="260" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="数据字典" name="dicts">
          <el-table :data="dicts" border>
            <el-table-column prop="dictType" label="字典类型" width="150" class-name="mono-text" />
            <el-table-column prop="dictLabel" label="展示名称" width="140" />
            <el-table-column prop="dictValue" label="字典值" width="140" class-name="mono-text" />
            <el-table-column prop="sortOrder" label="排序" width="80" class-name="tabular-nums" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="操作审计日志" name="logs">
          <el-table :data="logs" border>
            <el-table-column prop="username" label="操作人" width="110" />
            <el-table-column prop="moduleName" label="模块" width="120" />
            <el-table-column prop="actionDesc" label="操作行为" min-width="180" />
            <el-table-column prop="requestUri" label="请求路径" min-width="190" class-name="mono-text" />
            <el-table-column prop="costMs" label="耗时(ms)" width="96" class-name="tabular-nums" />
            <el-table-column prop="createdAt" label="时间" width="170" class-name="tabular-nums" />
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </section>
  </div>
</template>

<script setup>
import { onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { listSystemUsersApi, listSystemRolesApi, listSystemDictsApi, pageOperLogsApi } from '@/api/kb'

const route = useRoute()
const activeTab = ref(route.meta.tab || 'users')

const users = ref([])
const roles = ref([])
const dicts = ref([])
const logs = ref([])

async function loadActiveTab(tab = activeTab.value) {
  try {
    if (tab === 'users') users.value = (await listSystemUsersApi()) || []
    if (tab === 'roles') roles.value = (await listSystemRolesApi()) || []
    if (tab === 'dicts') dicts.value = (await listSystemDictsApi()) || []
    if (tab === 'logs') {
      const page = await pageOperLogsApi({ current: 1, size: 20 })
      logs.value = page?.records || []
    }
  } catch {
    // 权限不足时静默交由拦截器提示
  }
}

watch(
  () => route.meta.tab,
  (val) => {
    if (val) {
      activeTab.value = val
      loadActiveTab(val)
    }
  }
)

onMounted(() => loadActiveTab(activeTab.value))
</script>
