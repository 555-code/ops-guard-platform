<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">文档审核中心</h1>
        <p class="page-subtitle">运维主管审核待发布运维文档，通过后可一键切片同步至安全知识库</p>
      </div>
    </div>

    <section class="surface-panel">
      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="id" label="ID" width="80" class-name="tabular-nums" />
        <el-table-column prop="title" label="待审文档标题" min-width="240" />
        <el-table-column prop="wordCount" label="字数" width="90" class-name="tabular-nums" />
        <el-table-column prop="createdAt" label="提交时间" width="170" class-name="tabular-nums" />
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openAudit(row, 2)">通过发布</el-button>
            <el-button link type="danger" @click="openAudit(row, 3)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialogVisible" :title="auditForm.auditStatus === 2 ? '审核通过并发布' : '驳回文档'" width="480px">
      <el-form :model="auditForm" label-position="top">
        <el-form-item label="审核意见">
          <el-input v-model="auditForm.auditRemark" type="textarea" :rows="3" placeholder="输入审核说明或修改建议" />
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
const dialogVisible = ref(false)
const saving = ref(false)
const targetDocId = ref(null)

const auditForm = reactive({
  auditStatus: 2,
  auditRemark: '',
  syncToKb: true
})

async function loadPending() {
  loading.value = true
  try {
    const page = await pageDocsApi({ current: 1, size: 20, auditStatus: 1 })
    rows.value = page?.records || []
  } finally {
    loading.value = false
  }
}

function openAudit(row, status) {
  targetDocId.value = row.id
  auditForm.auditStatus = status
  auditForm.auditRemark = status === 2 ? '内容完整规范，同意发布入库' : ''
  auditForm.syncToKb = true
  dialogVisible.value = true
}

async function confirmAudit() {
  saving.value = true
  try {
    await auditDocApi(targetDocId.value, auditForm)
    ElMessage.success(auditForm.auditStatus === 2 ? '文档已发布' : '文档已驳回')
    dialogVisible.value = false
    loadPending()
  } finally {
    saving.value = false
  }
}

onMounted(loadPending)
</script>
