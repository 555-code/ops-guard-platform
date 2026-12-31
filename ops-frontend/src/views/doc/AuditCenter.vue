<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">文档审核中心</h1>
        <p class="page-subtitle">运维主管审核待发布运维文档，通过后可一键切片同步至安全知识库；驳回后工程师可修改重提</p>
      </div>
    </div>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-input
            v-model="keyword"
            placeholder="按标题或正文关键词搜索待审文档"
            clearable
            style="width: 260px"
            @keyup.enter="handleSearch"
          />
          <el-button @click="handleSearch">查询</el-button>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="id" label="ID" width="80" class-name="tabular-nums" />
        <el-table-column prop="title" label="待审文档标题" min-width="240" show-overflow-tooltip />
        <el-table-column prop="sourceType" label="来源" width="95">
          <template #default="{ row }">{{ row.sourceType === 'UPLOAD' ? '文件上传' : '在线录入' }}</template>
        </el-table-column>
        <el-table-column prop="wordCount" label="字数" width="90" class-name="tabular-nums" />
        <el-table-column prop="createdAt" label="创建时间" width="170" class-name="tabular-nums" />
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openPreview(row)">查看正文</el-button>
            <el-button link type="primary" @click="openAudit(row, 2)">通过发布</el-button>
            <el-button link type="danger" @click="openAudit(row, 3)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager-row">
        <el-pagination
          v-model:current-page="current"
          v-model:page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadPending"
        />
      </div>
    </section>

    <el-drawer v-model="previewVisible" :title="activeDoc?.title || '文档正文'" size="48%">
      <pre class="plain-doc-view">{{ activeDoc?.plainContent }}</pre>
    </el-drawer>

    <el-dialog v-model="dialogVisible" :title="auditForm.auditStatus === 2 ? '审核通过并发布' : '驳回文档'" width="500px">
      <p class="target-title">待审文档：{{ targetDoc?.title }}</p>
      <el-form :model="auditForm" label-position="top">
        <el-form-item :label="auditForm.auditStatus === 3 ? '驳回原因（必填）' : '审核意见'" :required="auditForm.auditStatus === 3">
          <el-input
            v-model="auditForm.auditRemark"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            :placeholder="auditForm.auditStatus === 3 ? '请说明驳回原因与修改建议' : '输入审核说明'"
          />
        </el-form-item>
        <el-form-item v-if="auditForm.auditStatus === 2">
          <el-checkbox v-model="auditForm.syncToKb">自动切片并同步写入安全知识库（供 RAG 检索问答）</el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="confirmAudit">确认提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { pageDocsApi, auditDocApi } from '@/api/doc'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const current = ref(1)
const size = ref(10)
const keyword = ref('')

const previewVisible = ref(false)
const activeDoc = ref(null)

const dialogVisible = ref(false)
const saving = ref(false)
const targetDocId = ref(null)
const targetDoc = ref(null)

const auditForm = reactive({
  auditStatus: 2,
  auditRemark: '',
  syncToKb: true
})

function handleSearch() {
  current.value = 1
  loadPending()
}

async function loadPending() {
  loading.value = true
  try {
    const params = { current: current.value, size: size.value, auditStatus: 1 }
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    const page = await pageDocsApi(params)
    rows.value = page?.records || []
    total.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

function openPreview(row) {
  activeDoc.value = row
  previewVisible.value = true
}

function openAudit(row, status) {
  targetDocId.value = row.id
  targetDoc.value = row
  auditForm.auditStatus = status
  auditForm.auditRemark = status === 2 ? '内容完整规范，同意发布入库' : ''
  auditForm.syncToKb = true
  dialogVisible.value = true
}

async function confirmAudit() {
  if (auditForm.auditStatus === 3 && !auditForm.auditRemark.trim()) {
    ElMessage.warning('驳回文档时请填写驳回原因')
    return
  }
  saving.value = true
  try {
    await auditDocApi(targetDocId.value, auditForm)
    ElMessage.success(
      auditForm.auditStatus === 2
        ? auditForm.syncToKb
          ? '文档已发布并同步至安全知识库'
          : '文档已发布'
        : '文档已驳回'
    )
    dialogVisible.value = false
    loadPending()
  } finally {
    saving.value = false
  }
}

onMounted(loadPending)
</script>

<style scoped>
.pager-row {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.plain-doc-view {
  margin: 0;
  white-space: pre-wrap;
  font-family: var(--font-sans);
  font-size: var(--text-body);
  line-height: 1.75;
  color: var(--text-primary);
}

.target-title {
  margin: 0 0 12px;
  font-size: var(--text-body);
  color: var(--text-secondary);
}
</style>
