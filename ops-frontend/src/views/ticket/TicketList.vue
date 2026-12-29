<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">风险处置工单</h1>
        <p class="page-subtitle">承接智能体研判发现的运维安全风险，完成提单、分派、处置反馈与主管验收闭环</p>
      </div>
      <el-button type="primary" @click="openCreateDialog">新建风险工单</el-button>
    </div>

    <!-- 工单状态汇总条 -->
    <section class="stats-strip">
      <button type="button" class="stat-card" :class="{ 'is-active': query.ticketStatus === 0 }" @click="filterByStatus(0)">
        <span class="stat-label">待分派</span>
        <strong class="stat-value tabular-nums">{{ stats.pendingAssign ?? 0 }}</strong>
      </button>
      <button type="button" class="stat-card" :class="{ 'is-active': query.ticketStatus === 1 }" @click="filterByStatus(1)">
        <span class="stat-label">处理中</span>
        <strong class="stat-value tabular-nums">{{ stats.processing ?? 0 }}</strong>
      </button>
      <button type="button" class="stat-card" :class="{ 'is-active': query.ticketStatus === 2 }" @click="filterByStatus(2)">
        <span class="stat-label">待验收</span>
        <strong class="stat-value tabular-nums">{{ stats.pendingVerify ?? 0 }}</strong>
      </button>
      <button type="button" class="stat-card" :class="{ 'is-active': query.ticketStatus === 3 }" @click="filterByStatus(3)">
        <span class="stat-label">已闭环关闭</span>
        <strong class="stat-value tabular-nums">{{ stats.closed ?? 0 }}</strong>
      </button>
    </section>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-input
            v-model="query.keyword"
            placeholder="搜索工单号、标题或风险描述"
            clearable
            style="width: 240px"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="query.ticketStatus" placeholder="工单状态" clearable style="width: 135px" @change="handleSearch">
            <el-option label="待分派" :value="0" />
            <el-option label="处理中" :value="1" />
            <el-option label="待验收" :value="2" />
            <el-option label="已关闭" :value="3" />
          </el-select>
          <el-select v-model="query.riskLevel" placeholder="风险等级" clearable style="width: 135px" @change="handleSearch">
            <el-option label="低危" value="LOW" />
            <el-option label="中危" value="MEDIUM" />
            <el-option label="高危" value="HIGH" />
            <el-option label="严重" value="CRITICAL" />
          </el-select>
          <el-button @click="handleSearch">查询</el-button>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="ticketNo" label="工单编号" width="165" class-name="mono-text" />
        <el-table-column prop="title" label="工单标题" min-width="200" show-overflow-tooltip />
        <el-table-column label="风险等级" width="100">
          <template #default="{ row }">
            <span class="status-pill" :class="`status-pill--${(row.riskLevel || 'medium').toLowerCase()}`">
              {{ row.riskLevel }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="流转状态" width="102">
          <template #default="{ row }">
            <span class="status-pill" :class="statusClass(row.ticketStatus)">{{ statusLabel(row.ticketStatus) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="creatorName" label="提单人" width="130" show-overflow-tooltip />
        <el-table-column prop="assigneeName" label="责任处理人" width="130" show-overflow-tooltip />
        <el-table-column prop="createdAt" label="创建时间" width="165" class-name="tabular-nums" />
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row.id)">详情</el-button>
            <el-button v-if="isLead && (row.ticketStatus === 0 || row.ticketStatus === 1)" link type="primary" @click="openAction(row, 'assign')">
              {{ row.ticketStatus === 0 ? '分派' : '改派' }}
            </el-button>
            <el-button v-if="row.ticketStatus === 1" link type="primary" @click="openAction(row, 'handle')">
              提交处置
            </el-button>
            <el-button v-if="isLead && row.ticketStatus === 2" link type="primary" @click="openAction(row, 'verify')">
              验收
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager-row">
        <el-pagination
          v-model:current-page="query.current"
          v-model:page-size="query.size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadTickets"
        />
      </div>
    </section>

    <!-- 新建工单弹窗 -->
    <el-dialog v-model="createVisible" title="新建风险处置工单" width="min(92vw, 540px)">
      <el-form :model="createForm" label-position="top">
        <el-form-item label="工单标题">
          <el-input v-model="createForm.title" placeholder="例如：核心交换机 Telnet 明文服务整改" />
        </el-form-item>
        <div class="two-cols">
          <el-form-item label="风险等级">
            <el-select v-model="createForm.riskLevel" style="width: 100%">
              <el-option label="低危 (LOW)" value="LOW" />
              <el-option label="中危 (MEDIUM)" value="MEDIUM" />
              <el-option label="高危 (HIGH)" value="HIGH" />
              <el-option label="严重 (CRITICAL)" value="CRITICAL" />
            </el-select>
          </el-form-item>
          <el-form-item label="关联设备台账（可选）">
            <el-select v-model="createForm.assetId" clearable filterable placeholder="选择受影响设备" style="width: 100%">
              <el-option
                v-for="asset in assetOptions"
                :key="asset.id"
                :label="`${asset.assetName} (${asset.modelCode})`"
                :value="asset.id"
              />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="风险描述与依据">
          <el-input v-model="createForm.riskDescription" type="textarea" :rows="4" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitCreate">创建工单</el-button>
      </template>
    </el-dialog>

    <!-- 流转操作弹窗（分派 / 处置 / 验收） -->
    <el-dialog v-model="actionVisible" :title="actionTitle" width="min(92vw, 500px)">
      <el-form label-position="top">
        <el-form-item v-if="actionMode === 'assign'" label="选择责任运维人员">
          <el-select v-model="actionForm.assigneeId" filterable placeholder="请选择工程师" style="width: 100%">
            <el-option
              v-for="u in assignableUsers"
              :key="u.id"
              :label="`${u.realName} (${u.username}) · ${u.deptName || '网络运维部'}`"
              :value="u.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item v-if="actionMode === 'handle'" label="处置过程与结果说明">
          <el-input
            v-model="actionForm.handleResult"
            type="textarea"
            :rows="4"
            placeholder="填写现场执行命令、整改步骤与验证结果..."
          />
        </el-form-item>
        <template v-if="actionMode === 'verify'">
          <el-form-item label="验收结论">
            <el-radio-group v-model="actionForm.approved">
              <el-radio :value="true">验收通过并闭环关闭</el-radio>
              <el-radio :value="false">退回继续处置</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="验收意见">
            <el-input v-model="actionForm.verifyRemark" type="textarea" :rows="3" placeholder="填写复查验收结论..." />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="actionVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitAction">确认提交</el-button>
      </template>
    </el-dialog>

    <!-- 工单全流程详情抽屉 -->
    <el-drawer v-model="detailVisible" title="风险处置工单详情" size="min(92vw, 560px)">
      <template v-if="detailRow">
        <div class="detail-head">
          <span class="mono-text">{{ detailRow.ticketNo }}</span>
          <div class="detail-badges">
            <span class="status-pill" :class="`status-pill--${(detailRow.riskLevel || 'medium').toLowerCase()}`">
              {{ detailRow.riskLevel }}
            </span>
            <span class="status-pill" :class="statusClass(detailRow.ticketStatus)">
              {{ statusLabel(detailRow.ticketStatus) }}
            </span>
          </div>
        </div>
        <h3 class="detail-title">{{ detailRow.title }}</h3>

        <dl class="detail-kv">
          <div><dt>提单人</dt><dd>{{ detailRow.creatorName }}</dd></div>
          <div><dt>责任处理人</dt><dd>{{ detailRow.assigneeName }}</dd></div>
          <div><dt>创建时间</dt><dd class="tabular-nums">{{ detailRow.createdAt }}</dd></div>
          <div><dt>闭环时间</dt><dd class="tabular-nums">{{ detailRow.closedAt || '未关闭' }}</dd></div>
          <div v-if="detailRow.assetName" class="kv-full">
            <dt>关联设备台账</dt>
            <dd>{{ detailRow.assetName }} · <code class="mono-text">{{ detailRow.assetModelCode }}</code> ({{ detailRow.assetLocation || '-' }})</dd>
          </div>
          <div v-if="detailRow.docTitle" class="kv-full">
            <dt>来源巡检文档</dt>
            <dd>{{ detailRow.docTitle }}</dd>
          </div>
        </dl>

        <div class="detail-block">
          <h4>风险描述与依据</h4>
          <p>{{ detailRow.riskDescription }}</p>
        </div>

        <div v-if="detailRow.aiSuggestion" class="detail-block">
          <h4>RAG 智能体研判与处置建议</h4>
          <div class="md-prose suggestion-box" v-html="renderSafeMarkdown(detailRow.aiSuggestion)" />
        </div>

        <div v-if="detailRow.handleResult" class="detail-block">
          <h4>工程师处置反馈</h4>
          <p>{{ detailRow.handleResult }}</p>
        </div>

        <div v-if="detailRow.verifyRemark" class="detail-block">
          <h4>主管验收意见（{{ detailRow.verifierName }}）</h4>
          <p>{{ detailRow.verifyRemark }}</p>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { listAssetOptionsApi } from '@/api/asset'
import {
  getTicketStatsApi,
  pageTicketsApi,
  getTicketDetailApi,
  createTicketApi,
  assignTicketApi,
  handleTicketApi,
  verifyTicketApi,
  listSystemUsersApi
} from '@/api/kb'
import { renderSafeMarkdown } from '@/utils/markdown'

const authStore = useAuthStore()
const isLead = computed(() => authStore.hasRole('ADMIN', 'OPS_LEAD'))

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const stats = ref({})
const assignableUsers = ref([])
const assetOptions = ref([])
const query = reactive({ current: 1, size: 10, ticketStatus: null, riskLevel: '', keyword: '' })

const createVisible = ref(false)
const createForm = reactive({ title: '', riskLevel: 'HIGH', assetId: null, riskDescription: '' })

const actionVisible = ref(false)
const actionMode = ref('assign')
const activeId = ref(null)
const saving = ref(false)
const actionForm = reactive({ assigneeId: null, handleResult: '', approved: true, verifyRemark: '' })

const detailVisible = ref(false)
const detailRow = ref(null)

const actionTitle = computed(() => ({
  assign: '分派风险处置工单',
  handle: '提交处置结果反馈',
  verify: '主管验收闭环'
}[actionMode.value]))

function statusLabel(s) {
  return { 0: '待分派', 1: '处理中', 2: '待验收', 3: '已关闭' }[s] || '-'
}

function statusClass(s) {
  if (s === 3) return 'status-pill--success'
  if (s === 2 || s === 1) return 'status-pill--warning'
  return 'status-pill--neutral'
}

function filterByStatus(status) {
  query.ticketStatus = query.ticketStatus === status ? null : status
  handleSearch()
}

function handleSearch() {
  query.current = 1
  loadTickets()
}

async function loadTickets() {
  loading.value = true
  try {
    const page = await pageTicketsApi(query)
    rows.value = page?.records || []
    total.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  try {
    stats.value = (await getTicketStatsApi()) || {}
  } catch {
    stats.value = {}
  }
}

async function openDetail(id) {
  detailRow.value = await getTicketDetailApi(id)
  detailVisible.value = true
}

function openCreateDialog() {
  Object.assign(createForm, { title: '', riskLevel: 'HIGH', assetId: null, riskDescription: '' })
  createVisible.value = true
}

async function submitCreate() {
  if (!createForm.title.trim() || !createForm.riskDescription.trim()) {
    ElMessage.warning('请填写工单标题与风险描述')
    return
  }
  saving.value = true
  try {
    await createTicketApi(createForm)
    ElMessage.success('风险处置单已创建')
    createVisible.value = false
    await Promise.all([loadTickets(), loadStats()])
  } finally {
    saving.value = false
  }
}

function openAction(row, mode) {
  activeId.value = row.id
  actionMode.value = mode
  actionForm.assigneeId = row.assigneeId || assignableUsers.value[0]?.id || 3
  actionForm.handleResult = row.handleResult || ''
  actionForm.approved = true
  actionForm.verifyRemark = ''
  actionVisible.value = true
}

async function submitAction() {
  saving.value = true
  try {
    if (actionMode.value === 'assign') {
      await assignTicketApi(activeId.value, { assigneeId: actionForm.assigneeId })
    } else if (actionMode.value === 'handle') {
      await handleTicketApi(activeId.value, { handleResult: actionForm.handleResult })
    } else {
      await verifyTicketApi(activeId.value, {
        approved: actionForm.approved,
        verifyRemark: actionForm.verifyRemark
      })
    }
    ElMessage.success('工单状态已更新')
    actionVisible.value = false
    await Promise.all([loadTickets(), loadStats()])
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadTickets(), loadStats()])
  try {
    assetOptions.value = (await listAssetOptionsApi()) || []
  } catch {
    assetOptions.value = []
  }
  if (isLead.value) {
    try {
      const users = (await listSystemUsersApi()) || []
      assignableUsers.value = users.filter((u) => u.status === 1)
    } catch {
      assignableUsers.value = []
    }
  }
})
</script>

<style scoped>
.stats-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.stat-card {
  text-align: left;
  background-color: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-panel);
  padding: 14px 18px;
  box-shadow: var(--shadow-subtle);
  cursor: pointer;
  transition: border-color var(--transition-fast), background-color var(--transition-fast);
}

.stat-card:hover {
  border-color: var(--border-strong);
}

.stat-card.is-active {
  border-color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.stat-label {
  display: block;
  font-size: var(--text-meta);
  color: var(--text-muted);
  margin-bottom: 4px;
}

.stat-value {
  font-size: 20px;
  font-weight: 600;
  color: var(--text-primary);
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

.detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.detail-badges {
  display: flex;
  gap: 8px;
}

.detail-title {
  margin: 0 0 14px;
  font-size: var(--text-h2);
  color: var(--text-primary);
}

.detail-kv {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 14px;
  margin: 0 0 16px;
  padding: 12px 14px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
}

.detail-kv dt {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.detail-kv dd {
  margin: 2px 0 0;
  font-size: var(--text-body);
  color: var(--text-primary);
}

.kv-full {
  grid-column: 1 / -1;
}

.detail-block {
  margin-bottom: 16px;
}

.detail-block h4 {
  margin: 0 0 6px;
  font-size: var(--text-meta);
  font-weight: 600;
  color: var(--text-secondary);
}

.detail-block p {
  margin: 0;
  padding: 10px 12px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-canvas);
  line-height: 1.7;
  white-space: pre-wrap;
}

.suggestion-box {
  padding: 12px 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-canvas);
}

@media (max-width: 900px) {
  .stats-strip,
  .two-cols {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
