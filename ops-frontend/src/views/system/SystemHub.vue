<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">{{ route.meta.title || '系统管理' }}</h1>
        <p class="page-subtitle">维护 RBAC 账号角色、动态菜单权限、系统数据字典与 AOP 操作审计日志</p>
      </div>
    </div>

    <section class="surface-panel">
      <el-tabs v-model="activeTab" @tab-change="loadActiveTab">
        <!-- 1. 用户管理 -->
        <el-tab-pane label="用户管理" name="users">
          <div class="toolbar-row">
            <div class="toolbar-filters">
              <el-input
                v-model="userKeyword"
                placeholder="搜索账号、姓名或部门"
                clearable
                style="width: 240px"
                @keyup.enter="loadUsers"
              />
              <el-button @click="loadUsers">查询</el-button>
            </div>
            <el-button type="primary" @click="openCreateUser">新增用户</el-button>
          </div>

          <el-table :data="users" v-loading="loading" border>
            <el-table-column prop="id" label="ID" width="68" class-name="tabular-nums" />
            <el-table-column prop="username" label="账号" width="120" class-name="mono-text" />
            <el-table-column prop="realName" label="姓名" width="110" />
            <el-table-column prop="deptName" label="部门" min-width="130" />
            <el-table-column label="所属角色" min-width="160">
              <template #default="{ row }">
                <span v-for="rName in row.roleNames || []" :key="rName" class="role-chip">{{ rName }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <span class="status-pill" :class="row.status === 1 ? 'status-pill--success' : 'status-pill--danger'">
                  {{ row.status === 1 ? '启用' : '停用' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="lastLoginAt" label="最后登录" width="165" class-name="tabular-nums" />
            <el-table-column label="操作" width="155" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEditUser(row)">编辑</el-button>
                <el-button link type="primary" @click="openResetPwd(row)">重置密码</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 2. 角色与菜单 -->
        <el-tab-pane label="角色与菜单" name="roles">
          <el-table :data="roles" v-loading="loading" border>
            <el-table-column prop="roleCode" label="角色编码" width="160" class-name="mono-text" />
            <el-table-column prop="roleName" label="角色名称" width="130" />
            <el-table-column prop="description" label="权限说明" min-width="260" />
            <el-table-column label="已授权菜单数" width="130" class-name="tabular-nums">
              <template #default="{ row }">{{ (row.menuIds || []).length }} 项</template>
            </el-table-column>
            <el-table-column label="操作" width="130" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openRoleMenuDrawer(row)">配置权限</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 3. 数据字典 -->
        <el-tab-pane label="数据字典" name="dicts">
          <div class="toolbar-row">
            <div class="toolbar-filters">
              <el-select v-model="dictTypeFilter" clearable placeholder="按字典类型筛选" style="width: 180px" @change="loadDicts">
                <el-option label="风险等级 (risk_level)" value="risk_level" />
                <el-option label="设备大类 (device_type)" value="device_type" />
                <el-option label="工单状态 (ticket_status)" value="ticket_status" />
              </el-select>
              <el-button @click="loadDicts">刷新</el-button>
            </div>
            <el-button type="primary" @click="openCreateDict">新增字典项</el-button>
          </div>

          <el-table :data="dicts" v-loading="loading" border>
            <el-table-column prop="dictType" label="字典类型" width="150" class-name="mono-text" />
            <el-table-column prop="dictLabel" label="展示名称" width="140" />
            <el-table-column prop="dictValue" label="字典值" width="140" class-name="mono-text" />
            <el-table-column prop="tagStyle" label="样式标识" width="110" />
            <el-table-column prop="sortOrder" label="排序" width="80" class-name="tabular-nums" />
            <el-table-column label="操作" width="130" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEditDict(row)">编辑</el-button>
                <el-button link type="danger" @click="handleDeleteDict(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 4. AOP 操作审计日志 -->
        <el-tab-pane label="操作审计日志" name="logs">
          <div class="toolbar-row">
            <div class="toolbar-filters">
              <el-input v-model="logQuery.username" placeholder="操作人账号" clearable style="width: 150px" @keyup.enter="searchLogs" />
              <el-input v-model="logQuery.moduleName" placeholder="功能模块" clearable style="width: 150px" @keyup.enter="searchLogs" />
              <el-select v-model="logQuery.status" placeholder="执行状态" clearable style="width: 120px" @change="searchLogs">
                <el-option label="成功" :value="1" />
                <el-option label="失败" :value="0" />
              </el-select>
              <el-button @click="searchLogs">查询</el-button>
            </div>
          </div>

          <el-table :data="logs" v-loading="loading" border>
            <el-table-column prop="username" label="操作人" width="105" />
            <el-table-column prop="moduleName" label="模块" width="115" />
            <el-table-column prop="actionDesc" label="操作行为" min-width="165" show-overflow-tooltip />
            <el-table-column prop="requestUri" label="请求路径" min-width="180" class-name="mono-text" show-overflow-tooltip />
            <el-table-column label="状态" width="82">
              <template #default="{ row }">
                <span class="status-pill" :class="row.status === 1 ? 'status-pill--success' : 'status-pill--danger'">
                  {{ row.status === 1 ? '成功' : '失败' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="costMs" label="耗时(ms)" width="94" class-name="tabular-nums" />
            <el-table-column prop="createdAt" label="时间" width="165" class-name="tabular-nums" />
            <el-table-column label="详情" width="76" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openLogDetail(row)">查看</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="pager-row">
            <el-pagination
              v-model:current-page="logQuery.current"
              v-model:page-size="logQuery.size"
              :total="logTotal"
              layout="total, prev, pager, next"
              @current-change="loadLogs"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </section>

    <!-- 用户新增/编辑弹窗 -->
    <el-dialog v-model="userDialogVisible" :title="editingUserId ? '编辑用户信息' : '新增系统用户'" width="min(92vw, 520px)">
      <el-form :model="userForm" label-position="top">
        <div class="two-cols">
          <el-form-item label="登录账号">
            <el-input v-model="userForm.username" :disabled="Boolean(editingUserId)" placeholder="如 eng02" />
          </el-form-item>
          <el-form-item label="真实姓名">
            <el-input v-model="userForm.realName" placeholder="如 王工" />
          </el-form-item>
        </div>
        <el-form-item v-if="!editingUserId" label="初始密码（至少 6 位，BCrypt 加密存储）">
          <el-input v-model="userForm.password" type="password" show-password />
        </el-form-item>
        <div class="two-cols">
          <el-form-item label="所属部门">
            <el-input v-model="userForm.deptName" placeholder="网络运维部" />
          </el-form-item>
          <el-form-item label="邮箱">
            <el-input v-model="userForm.email" placeholder="user@opsguard.local" />
          </el-form-item>
        </div>
        <div class="two-cols">
          <el-form-item label="分配角色">
            <el-select v-model="userForm.roleIds" multiple style="width: 100%">
              <el-option v-for="r in roles" :key="r.id" :label="`${r.roleName} (${r.roleCode})`" :value="r.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="账号状态">
            <el-radio-group v-model="userForm.status">
              <el-radio :value="1">启用</el-radio>
              <el-radio :value="0">停用</el-radio>
            </el-radio-group>
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="userDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveUser">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码弹窗 -->
    <el-dialog v-model="resetPwdVisible" title="重置用户密码" width="min(92vw, 420px)">
      <el-form label-position="top">
        <el-form-item :label="`为账号 ${resetTargetName} 设置新密码（至少 6 位）`">
          <el-input v-model="newPassword" type="password" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetPwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="confirmResetPwd">确认重置</el-button>
      </template>
    </el-dialog>

    <!-- 角色菜单授权抽屉 -->
    <el-drawer v-model="roleDrawerVisible" :title="`配置角色权限 · ${activeRole?.roleName || ''}`" size="min(92vw, 460px)">
      <template v-if="activeRole">
        <el-form label-position="top">
          <el-form-item label="角色权限说明">
            <el-input v-model="roleDesc" type="textarea" :rows="2" />
          </el-form-item>
          <el-form-item label="可访问菜单树（勾选即授权）">
            <el-tree
              ref="menuTreeRef"
              :data="menuTree"
              node-key="id"
              show-checkbox
              default-expand-all
              check-strictly
              :props="{ label: 'menuName', children: 'children' }"
            />
          </el-form-item>
        </el-form>
        <div class="drawer-footer">
          <el-button @click="roleDrawerVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="saveRoleMenus">保存授权</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 字典新增/编辑弹窗 -->
    <el-dialog v-model="dictDialogVisible" :title="editingDictId ? '编辑数据字典' : '新增数据字典'" width="min(92vw, 480px)">
      <el-form :model="dictForm" label-position="top">
        <div class="two-cols">
          <el-form-item label="字典类型"><el-input v-model="dictForm.dictType" placeholder="如 risk_level" /></el-form-item>
          <el-form-item label="字典值"><el-input v-model="dictForm.dictValue" placeholder="如 HIGH" /></el-form-item>
        </div>
        <div class="two-cols">
          <el-form-item label="展示名称"><el-input v-model="dictForm.dictLabel" placeholder="如 高危" /></el-form-item>
          <el-form-item label="排序号"><el-input-number v-model="dictForm.sortOrder" :min="0" style="width: 100%" /></el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dictDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveDict">保存</el-button>
      </template>
    </el-dialog>

    <!-- 审计日志详情抽屉 -->
    <el-drawer v-model="logDetailVisible" title="操作审计日志详情" size="min(92vw, 480px)">
      <template v-if="activeLog">
        <dl class="log-kv">
          <div><dt>操作人</dt><dd>{{ activeLog.username || '匿名' }}</dd></div>
          <div><dt>模块 / 行为</dt><dd>{{ activeLog.moduleName }} · {{ activeLog.actionDesc }}</dd></div>
          <div><dt>请求接口</dt><dd class="mono-text">{{ activeLog.requestMethod }} {{ activeLog.requestUri }}</dd></div>
          <div><dt>客户端 IP / 耗时</dt><dd class="tabular-nums">{{ activeLog.clientIp }} · {{ activeLog.costMs }} ms</dd></div>
          <div><dt>执行时间</dt><dd class="tabular-nums">{{ activeLog.createdAt }}</dd></div>
        </dl>
        <div class="log-block">
          <h4>脱敏请求参数</h4>
          <pre class="log-pre">{{ activeLog.requestParams || '（无参数）' }}</pre>
        </div>
        <div v-if="activeLog.errorMsg" class="log-block">
          <h4>异常摘要</h4>
          <pre class="log-pre is-error">{{ activeLog.errorMsg }}</pre>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listSystemUsersApi,
  createSystemUserApi,
  updateSystemUserApi,
  resetSystemUserPasswordApi,
  listSystemRolesApi,
  updateRoleMenusApi,
  listSystemMenusApi,
  listSystemDictsApi,
  createSystemDictApi,
  updateSystemDictApi,
  deleteSystemDictApi,
  pageOperLogsApi
} from '@/api/kb'

const route = useRoute()
const activeTab = ref(route.meta.tab || 'users')
const loading = ref(false)
const saving = ref(false)

const users = ref([])
const userKeyword = ref('')
const roles = ref([])
const menuTree = ref([])
const dicts = ref([])
const dictTypeFilter = ref('')

const logs = ref([])
const logTotal = ref(0)
const logQuery = reactive({ current: 1, size: 15, username: '', moduleName: '', status: null })

const userDialogVisible = ref(false)
const editingUserId = ref(null)
const userForm = reactive({
  username: '',
  password: '',
  realName: '',
  deptName: '网络运维部',
  email: '',
  status: 1,
  roleIds: [3]
})

const resetPwdVisible = ref(false)
const resetTargetId = ref(null)
const resetTargetName = ref('')
const newPassword = ref('')

const roleDrawerVisible = ref(false)
const activeRole = ref(null)
const roleDesc = ref('')
const menuTreeRef = ref(null)

const dictDialogVisible = ref(false)
const editingDictId = ref(null)
const dictForm = reactive({ dictType: '', dictLabel: '', dictValue: '', tagStyle: 'info', sortOrder: 1 })

const logDetailVisible = ref(false)
const activeLog = ref(null)

async function loadUsers() {
  loading.value = true
  try {
    users.value = (await listSystemUsersApi({ keyword: userKeyword.value || undefined })) || []
    if (!roles.value.length) {
      roles.value = (await listSystemRolesApi()) || []
    }
  } finally {
    loading.value = false
  }
}

async function loadRoles() {
  loading.value = true
  try {
    const [rList, mTree] = await Promise.all([listSystemRolesApi(), listSystemMenusApi(true)])
    roles.value = rList || []
    menuTree.value = mTree || []
  } finally {
    loading.value = false
  }
}

async function loadDicts() {
  loading.value = true
  try {
    dicts.value = (await listSystemDictsApi({ dictType: dictTypeFilter.value || undefined })) || []
  } finally {
    loading.value = false
  }
}

function searchLogs() {
  logQuery.current = 1
  loadLogs()
}

async function loadLogs() {
  loading.value = true
  try {
    const page = await pageOperLogsApi(logQuery)
    logs.value = page?.records || []
    logTotal.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

async function loadActiveTab(tab = activeTab.value) {
  try {
    if (tab === 'users') await loadUsers()
    if (tab === 'roles') await loadRoles()
    if (tab === 'dicts') await loadDicts()
    if (tab === 'logs') await loadLogs()
  } catch {
    // 权限不足时交由全局拦截器提示
  }
}

function openCreateUser() {
  editingUserId.value = null
  Object.assign(userForm, { username: '', password: '', realName: '', deptName: '网络运维部', email: '', status: 1, roleIds: [3] })
  userDialogVisible.value = true
}

function openEditUser(row) {
  editingUserId.value = row.id
  Object.assign(userForm, {
    username: row.username,
    password: '',
    realName: row.realName,
    deptName: row.deptName || '',
    email: row.email || '',
    status: row.status,
    roleIds: [...(row.roleIds || [])]
  })
  userDialogVisible.value = true
}

async function saveUser() {
  saving.value = true
  try {
    if (editingUserId.value) {
      await updateSystemUserApi(editingUserId.value, {
        realName: userForm.realName,
        deptName: userForm.deptName,
        email: userForm.email,
        status: userForm.status,
        roleIds: userForm.roleIds
      })
      ElMessage.success('用户信息已更新')
    } else {
      await createSystemUserApi(userForm)
      ElMessage.success('新用户创建成功')
    }
    userDialogVisible.value = false
    loadUsers()
  } finally {
    saving.value = false
  }
}

function openResetPwd(row) {
  resetTargetId.value = row.id
  resetTargetName.value = `${row.realName} (${row.username})`
  newPassword.value = ''
  resetPwdVisible.value = true
}

async function confirmResetPwd() {
  if (!newPassword.value || newPassword.value.length < 6) {
    ElMessage.warning('新密码长度至少 6 位')
    return
  }
  saving.value = true
  try {
    await resetSystemUserPasswordApi(resetTargetId.value, { newPassword: newPassword.value })
    ElMessage.success('密码已重置')
    resetPwdVisible.value = false
  } finally {
    saving.value = false
  }
}

async function openRoleMenuDrawer(role) {
  activeRole.value = role
  roleDesc.value = role.description || ''
  if (!menuTree.value.length) {
    menuTree.value = (await listSystemMenusApi(true)) || []
  }
  roleDrawerVisible.value = true
  await nextTick()
  menuTreeRef.value?.setCheckedKeys(role.menuIds || [])
}

async function saveRoleMenus() {
  saving.value = true
  try {
    const checkedKeys = menuTreeRef.value?.getCheckedKeys() || []
    await updateRoleMenusApi(activeRole.value.id, {
      description: roleDesc.value,
      menuIds: checkedKeys
    })
    ElMessage.success('角色菜单权限已更新')
    roleDrawerVisible.value = false
    loadRoles()
  } finally {
    saving.value = false
  }
}

function openCreateDict() {
  editingDictId.value = null
  Object.assign(dictForm, { dictType: dictTypeFilter.value || '', dictLabel: '', dictValue: '', tagStyle: 'info', sortOrder: 1 })
  dictDialogVisible.value = true
}

function openEditDict(row) {
  editingDictId.value = row.id
  Object.assign(dictForm, {
    dictType: row.dictType,
    dictLabel: row.dictLabel,
    dictValue: row.dictValue,
    tagStyle: row.tagStyle || 'info',
    sortOrder: row.sortOrder ?? 0
  })
  dictDialogVisible.value = true
}

async function saveDict() {
  saving.value = true
  try {
    if (editingDictId.value) {
      await updateSystemDictApi(editingDictId.value, dictForm)
      ElMessage.success('数据字典已更新')
    } else {
      await createSystemDictApi(dictForm)
      ElMessage.success('数据字典已新增')
    }
    dictDialogVisible.value = false
    loadDicts()
  } finally {
    saving.value = false
  }
}

async function handleDeleteDict(row) {
  await ElMessageBox.confirm(`确认删除字典项「${row.dictLabel}」吗？`, '删除确认', { type: 'warning' })
  await deleteSystemDictApi(row.id)
  ElMessage.success('已删除')
  loadDicts()
}

function openLogDetail(row) {
  activeLog.value = row
  logDetailVisible.value = true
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

<style scoped>
.role-chip {
  display: inline-block;
  margin-right: 6px;
  padding: 2px 8px;
  border-radius: var(--radius-control);
  background-color: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: 12px;
}

.two-cols {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 12px;
}

.pager-row {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.drawer-footer {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.log-kv {
  display: grid;
  gap: 10px;
  margin: 0 0 16px;
  padding: 12px 14px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
}

.log-kv dt {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.log-kv dd {
  margin: 2px 0 0;
  color: var(--text-primary);
}

.log-block {
  margin-bottom: 14px;
}

.log-block h4 {
  margin: 0 0 6px;
  font-size: var(--text-meta);
  color: var(--text-secondary);
}

.log-pre {
  margin: 0;
  padding: 12px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border-subtle);
  background-color: var(--bg-canvas);
  font-family: var(--font-mono);
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}

.log-pre.is-error {
  border-color: #f3c8c8;
  background-color: var(--color-danger-soft);
  color: var(--color-danger);
}
</style>
