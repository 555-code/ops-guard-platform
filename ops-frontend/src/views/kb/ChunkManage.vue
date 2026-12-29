<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">知识切片管理</h1>
        <p class="page-subtitle">维护供混合检索 RAG 使用的安全规范、设备加固指南与故障处置 SOP 切片</p>
      </div>
      <el-button v-if="canManage" type="primary" @click="dialogVisible = true">导入运维知识</el-button>
    </div>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-input
            v-model="query.keyword"
            placeholder="搜索知识标题或切片正文"
            clearable
            style="width: 260px"
            @keyup.enter="loadChunks"
          />
          <el-button @click="loadChunks">查询</el-button>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="id" label="ID" width="76" class-name="tabular-nums" />
        <el-table-column prop="chunkTitle" label="切片标题" min-width="200" />
        <el-table-column prop="knowledgeType" label="类型" width="120" />
        <el-table-column prop="deviceModelTag" label="关联型号标签" width="160" class-name="mono-text" />
        <el-table-column prop="chunkContent" label="切片正文预览" min-width="280" show-overflow-tooltip />
        <el-table-column v-if="canManage" label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="danger" @click="handleDelete(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager-row">
        <el-pagination
          v-model:current-page="query.current"
          v-model:page-size="query.size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadChunks"
        />
      </div>
    </section>

    <el-dialog v-model="dialogVisible" title="导入安全规范 / SOP 知识文档" width="560px">
      <el-form :model="form" label-position="top">
        <el-form-item label="知识标题"><el-input v-model="form.title" placeholder="例如：华为 S5735 交换机端口环路应急 SOP" /></el-form-item>
        <div class="two-cols">
          <el-form-item label="知识类型">
            <el-select v-model="form.knowledgeType" style="width: 100%">
              <el-option label="应急处置 SOP" value="SOP" />
              <el-option label="设备脆弱点/漏洞" value="VULNERABILITY" />
              <el-option label="安全基线规范" value="SECURITY_POLICY" />
              <el-option label="历史故障案例" value="CASE" />
            </el-select>
          </el-form-item>
          <el-form-item label="关联设备型号编码（可选）">
            <el-input v-model="form.deviceModelTag" placeholder="如 HW-S5735-L24T4S" />
          </el-form-item>
        </div>
        <el-form-item label="知识正文（提交后按 500 字滑动窗口自动切片）">
          <el-input v-model="form.content" type="textarea" :rows="6" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleImport">切片入库</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { pageKbChunksApi, importKbTextApi, deleteKbChunkApi } from '@/api/kb'

const authStore = useAuthStore()
const canManage = computed(() => authStore.hasRole('ADMIN', 'OPS_LEAD'))

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ current: 1, size: 10, keyword: '' })

const dialogVisible = ref(false)
const saving = ref(false)
const form = reactive({ title: '', knowledgeType: 'SOP', deviceModelTag: '', content: '' })

async function loadChunks() {
  loading.value = true
  try {
    const page = await pageKbChunksApi(query)
    rows.value = page?.records || []
    total.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

async function handleImport() {
  saving.value = true
  try {
    const res = await importKbTextApi(form)
    ElMessage.success(`已成功切片入库 ${res?.chunksCreated || 0} 条知识片段`)
    dialogVisible.value = false
    Object.assign(form, { title: '', knowledgeType: 'SOP', deviceModelTag: '', content: '' })
    loadChunks()
  } finally {
    saving.value = false
  }
}

async function handleDelete(id) {
  await ElMessageBox.confirm('确认删除该知识切片吗？', '删除确认', { type: 'warning' })
  await deleteKbChunkApi(id)
  ElMessage.success('已删除')
  loadChunks()
}

onMounted(loadChunks)
</script>

<style scoped>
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
</style>
