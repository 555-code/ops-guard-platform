<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">风险处置工单</h1>
        <p class="page-subtitle">承接智能体研判发现的运维安全风险，完成提单、分派、处置反馈与主管验收闭环</p>
      </div>
    </div>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-select v-model="query.ticketStatus" placeholder="工单状态" clearable style="width: 140px">
            <el-option label="待分派" :value="0" />
            <el-option label="处理中" :value="1" />
            <el-option label="待验收" :value="2" />
            <el-option label="已关闭" :value="3" />
          </el-select>
          <el-select v-model="query.riskLevel" placeholder="风险等级" clearable style="width: 140px">
            <el-option label="低危" value="LOW" />
            <el-option label="中危" value="MEDIUM" />
            <el-option label="高危" value="HIGH" />
            <el-option label="严重" value="CRITICAL" />
          </el-select>
          <el-button @click="loadTickets">查询</el-button>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="ticketNo" label="工单编号" width="165" class-name="mono-text" />
        <el-table-column prop="title" label="工单标题" min-width="210" />
        <el-table-column label="风险等级" width="100">
          <template #default="{ row }">
            <span class="status-pill" :class="`status-pill--${(row.riskLevel || 'medium').toLowerCase()}`">
              {{ row.riskLevel }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="流转状态" width="105">
          <template #default="{ row }">
            <span class="status-pill" :class="statusClass(row.ticketStatus)">{{ statusLabel(row.ticketStatus) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="170" class-name="tabular-nums" />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="isLead && row.ticketStatus === 0" link type="primary" @click="openAction(row, 'assign')">
              分派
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

    <el-dialog v-model="actionVisible" :title="actionTitle" width="480px">
      <el-form label-position="top">
        <el-form-item v-if="actionMode === 'assign'" label="指派责任工程师 ID（如 3 为李工）">
          <el-input-number v-model="actionForm.assigneeId" :min="1" style="width: 100%" />
        </el-form-item>
        <el-form-item v-if="actionMode === 'handle'" label="处置过程与结果说明">
          <el-input v-model="actionForm.handleResult" type="textarea" :rows="4" />
        </el-form-item>
        <template v-if="actionMode === 'verify'">
          <el-form-item label="验收结果">
            <el-radio-group v-model="actionForm.approved">
              <el-radio :value="true">验收通过并闭环关闭</el-radio>
              <el-radio :value="false">退回继续处置</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="验收备注">
            <el-input v-model="actionForm.verifyRemark" type="textarea" :rows="3" />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="actionVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitAction">确认</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { pageTicketsApi, assignTicketApi, handleTicketApi, verifyTicketApi } from '@/api/kb'

const authStore = useAuthStore()
const isLead = computed(() => authStore.hasRole('ADMIN', 'OPS_LEAD'))

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ current: 1, size: 10, ticketStatus: null, riskLevel: '' })

const actionVisible = ref(false)
const actionMode = ref('assign')
const activeId = ref(null)
const saving = ref(false)
const actionForm = reactive({ assigneeId: 3, handleResult: '', approved: true, verifyRemark: '' })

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

function openAction(row, mode) {
  activeId.value = row.id
  actionMode.value = mode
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
    loadTickets()
  } finally {
    saving.value = false
  }
}

onMounted(loadTickets)
</script>

<style scoped>
.pager-row {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
