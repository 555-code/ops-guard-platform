<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">知识切片管理</h1>
        <p class="page-subtitle">维护供混合检索 RAG 使用的安全规范、设备加固指南与故障处置 SOP 切片</p>
      </div>
      <div class="header-actions">
        <el-button @click="searchTestVisible = true">混合检索测试</el-button>
        <el-button v-if="canManage" :loading="reindexing" @click="handleReindex">重建向量索引</el-button>
        <el-button v-if="canManage" type="primary" @click="dialogVisible = true">导入运维知识</el-button>
      </div>
    </div>

    <!-- 知识库覆盖度概览条 -->
    <section class="stats-strip">
      <div class="stat-item">
        <span class="stat-label">总切片数</span>
        <strong class="stat-value tabular-nums">{{ stats.totalChunks ?? 0 }}</strong>
      </div>
      <div class="stat-item">
        <span class="stat-label">启用检索数</span>
        <strong class="stat-value tabular-nums">{{ stats.enabledChunks ?? 0 }}</strong>
      </div>
      <div class="stat-item">
        <span class="stat-label">向量缓存覆盖</span>
        <strong class="stat-value tabular-nums">{{ stats.vectorizedChunks ?? 0 }} / {{ stats.enabledChunks ?? 0 }}</strong>
      </div>
      <div class="stat-item">
        <span class="stat-label">已覆盖设备型号</span>
        <strong class="stat-value tabular-nums">{{ stats.coveredModelsCount ?? 0 }} 款</strong>
      </div>
    </section>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-input
            v-model="query.keyword"
            placeholder="搜索知识标题或切片正文"
            clearable
            style="width: 240px"
            @keyup.enter="handleSearch"
          />
          <el-select v-model="query.knowledgeType" placeholder="知识分类" clearable style="width: 145px" @change="handleSearch">
            <el-option label="应急处置 SOP" value="SOP" />
            <el-option label="设备漏洞/脆弱点" value="VULNERABILITY" />
            <el-option label="安全基线规范" value="SECURITY_POLICY" />
            <el-option label="历史故障案例" value="CASE" />
          </el-select>
          <el-select v-model="query.deviceModelTag" placeholder="关联设备型号" clearable filterable style="width: 200px" @change="handleSearch">
            <el-option
              v-for="asset in assetOptions"
              :key="asset.modelCode"
              :label="`${asset.modelCode} (${asset.vendor})`"
              :value="asset.modelCode"
            />
          </el-select>
          <el-button @click="handleSearch">查询</el-button>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="id" label="ID" width="70" class-name="tabular-nums" />
        <el-table-column prop="chunkTitle" label="切片标题" min-width="210" show-overflow-tooltip />
        <el-table-column label="类型" width="128">
          <template #default="{ row }">{{ typeLabel(row.knowledgeType) }}</template>
        </el-table-column>
        <el-table-column label="关联型号" width="155">
          <template #default="{ row }">
            <span class="mono-text">{{ row.deviceModelTag || '通用规范' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="chunkContent" label="切片正文预览" min-width="250" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-switch
              v-if="canManage"
              :model-value="row.enabled === 1"
              @change="(val) => toggleEnabled(row, val)"
            />
            <span v-else class="status-pill" :class="row.enabled === 1 ? 'status-pill--success' : 'status-pill--neutral'">
              {{ row.enabled === 1 ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="155" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openPreview(row)">查看</el-button>
            <el-button v-if="canManage" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canManage" link type="danger" @click="handleDelete(row.id)">删除</el-button>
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

    <!-- 导入知识弹窗（支持在线文本 + 文件上传双模式） -->
    <el-dialog v-model="dialogVisible" title="导入安全规范 / SOP 知识文档" width="min(92vw, 580px)">
      <el-tabs v-model="importTab">
        <el-tab-pane label="在线粘贴文本" name="text" />
        <el-tab-pane label="上传文档文件 (.md / .txt / .docx / .pdf)" name="file" />
      </el-tabs>

      <el-form :model="form" label-position="top">
        <el-form-item label="知识标题">
          <el-input v-model="form.title" placeholder="例如：华为 S5735 交换机端口环路应急 SOP" />
        </el-form-item>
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
            <el-select v-model="form.deviceModelTag" clearable filterable allow-create placeholder="选择或输入型号编码" style="width: 100%">
              <el-option
                v-for="asset in assetOptions"
                :key="asset.modelCode"
                :label="`${asset.modelName} (${asset.modelCode})`"
                :value="asset.modelCode"
              />
            </el-select>
          </el-form-item>
        </div>

        <el-form-item v-if="importTab === 'text'" label="知识正文（提交后按段落/句子边界自动滑动窗口切片）">
          <el-input v-model="form.content" type="textarea" :rows="6" />
        </el-form-item>

        <el-form-item v-else label="上传安全规范文件">
          <el-upload
            drag
            :auto-upload="false"
            :limit="1"
            accept=".md,.txt,.docx,.pdf"
            :on-change="handleKbFileChange"
            :on-remove="() => (kbFile = null)"
          >
            <div class="upload-box">
              <p>点击或拖拽文件至此处，支持 .md / .txt / .docx / .pdf</p>
              <span>自动提取纯文本并按 500 字重叠窗口切片入库</span>
            </div>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleImport">切片入库</el-button>
      </template>
    </el-dialog>

    <!-- 编辑切片弹窗 -->
    <el-dialog v-model="editVisible" title="编辑知识切片" width="min(92vw, 580px)">
      <el-form :model="editForm" label-position="top">
        <el-form-item label="切片标题"><el-input v-model="editForm.chunkTitle" /></el-form-item>
        <div class="two-cols">
          <el-form-item label="知识类型">
            <el-select v-model="editForm.knowledgeType" style="width: 100%">
              <el-option label="应急处置 SOP" value="SOP" />
              <el-option label="设备脆弱点/漏洞" value="VULNERABILITY" />
              <el-option label="安全基线规范" value="SECURITY_POLICY" />
              <el-option label="历史故障案例" value="CASE" />
            </el-select>
          </el-form-item>
          <el-form-item label="关联型号编码">
            <el-input v-model="editForm.deviceModelTag" placeholder="留空表示通用规范" />
          </el-form-item>
        </div>
        <el-form-item label="切片正文">
          <el-input v-model="editForm.chunkContent" type="textarea" :rows="7" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleUpdate">保存修改</el-button>
      </template>
    </el-dialog>

    <!-- 查看全文抽屉 -->
    <el-drawer v-model="previewVisible" title="知识切片详情" size="min(92vw, 480px)">
      <template v-if="previewRow">
        <h3 class="preview-title">{{ previewRow.chunkTitle }}</h3>
        <div class="preview-meta">
          <span>分类：{{ typeLabel(previewRow.knowledgeType) }}</span>
          <span>型号：<code class="mono-text">{{ previewRow.deviceModelTag || '通用' }}</code></span>
          <span>向量模型：{{ previewRow.embeddingModel || '未向量化（走 ngram 全文）' }}</span>
        </div>
        <div class="preview-content">{{ previewRow.chunkContent }}</div>
      </template>
    </el-drawer>

    <!-- 混合检索测试抽屉 -->
    <el-drawer v-model="searchTestVisible" title="RAG 混合检索实时调测（RRF 融合打分）" size="min(92vw, 540px)">
      <div class="test-controls">
        <el-input v-model="testQuery" placeholder="输入检索问题，如：S5735 广播风暴怎么排查" @keyup.enter="runSearchTest" />
        <el-select v-model="testModelTag" clearable placeholder="型号加权（可选）" style="width: 180px">
          <el-option
            v-for="asset in assetOptions"
            :key="asset.modelCode"
            :label="asset.modelCode"
            :value="asset.modelCode"
          />
        </el-select>
        <el-button type="primary" :loading="testing" @click="runSearchTest">检索</el-button>
      </div>

      <div v-if="testResults.length" class="test-result-list">
        <div v-for="(item, idx) in testResults" :key="item.chunkId" class="test-card">
          <div class="test-card-head">
            <strong>#{{ idx + 1 }} {{ item.title }}</strong>
            <span class="tabular-nums score-tag">RRF {{ item.score }}</span>
          </div>
          <div class="test-card-meta tabular-nums">
            <span>模式：{{ item.retrievalMode }}</span>
            <span v-if="item.bm25Rank">全文排名 #{{ item.bm25Rank }}</span>
            <span v-if="item.vectorRank">向量排名 #{{ item.vectorRank }} (cos={{ item.cosineSim }})</span>
            <span v-if="item.deviceModelTag" class="mono-text">{{ item.deviceModelTag }}</span>
          </div>
          <p class="test-card-body">{{ item.content }}</p>
        </div>
      </div>
      <el-empty v-else description="输入运维问题即可查看 MySQL ngram 与向量余弦的 RRF 召回排序结果" :image-size="60" />
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { listAssetOptionsApi } from '@/api/asset'
import {
  pageKbChunksApi,
  getKbStatsApi,
  searchKbTestApi,
  importKbTextApi,
  importKbFileApi,
  updateKbChunkApi,
  reindexKbApi,
  deleteKbChunkApi
} from '@/api/kb'

const authStore = useAuthStore()
const canManage = computed(() => authStore.hasRole('ADMIN', 'OPS_LEAD'))

const loading = ref(false)
const reindexing = ref(false)
const rows = ref([])
const total = ref(0)
const stats = ref({})
const assetOptions = ref([])
const query = reactive({ current: 1, size: 10, keyword: '', knowledgeType: '', deviceModelTag: '' })

const dialogVisible = ref(false)
const importTab = ref('text')
const kbFile = ref(null)
const saving = ref(false)
const form = reactive({ title: '', knowledgeType: 'SOP', deviceModelTag: '', content: '' })

const editVisible = ref(false)
const editId = ref(null)
const editForm = reactive({ chunkTitle: '', knowledgeType: 'SOP', deviceModelTag: '', chunkContent: '' })

const previewVisible = ref(false)
const previewRow = ref(null)

const searchTestVisible = ref(false)
const testQuery = ref('华为 S5735 交换机 STP 环路广播风暴')
const testModelTag = ref('HW-S5735-L24T4S')
const testing = ref(false)
const testResults = ref([])

function typeLabel(t) {
  return {
    SOP: '应急 SOP',
    VULNERABILITY: '漏洞/脆弱点',
    SECURITY_POLICY: '安全基线',
    CASE: '历史案例'
  }[t] || t || '-'
}

function handleSearch() {
  query.current = 1
  loadChunks()
}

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

async function loadStats() {
  try {
    stats.value = (await getKbStatsApi()) || {}
  } catch {
    stats.value = {}
  }
}

function handleKbFileChange(uploadFile) {
  kbFile.value = uploadFile.raw
  if (!form.title && uploadFile.name) {
    form.title = uploadFile.name.replace(/\.[^.]+$/, '')
  }
}

async function handleImport() {
  saving.value = true
  try {
    let res
    if (importTab.value === 'file') {
      if (!kbFile.value) {
        ElMessage.warning('请先选择需要导入的知识文件')
        return
      }
      const fd = new FormData()
      fd.append('file', kbFile.value)
      if (form.title) fd.append('title', form.title)
      fd.append('knowledgeType', form.knowledgeType)
      if (form.deviceModelTag) fd.append('deviceModelTag', form.deviceModelTag)
      res = await importKbFileApi(fd)
    } else {
      if (!form.title.trim() || !form.content.trim()) {
        ElMessage.warning('请填写知识标题和正文内容')
        return
      }
      res = await importKbTextApi(form)
    }
    ElMessage.success(`已成功切片入库 ${res?.chunksCreated || 0} 条知识片段`)
    dialogVisible.value = false
    kbFile.value = null
    Object.assign(form, { title: '', knowledgeType: 'SOP', deviceModelTag: '', content: '' })
    await Promise.all([loadChunks(), loadStats()])
  } finally {
    saving.value = false
  }
}

function openPreview(row) {
  previewRow.value = row
  previewVisible.value = true
}

function openEdit(row) {
  editId.value = row.id
  Object.assign(editForm, {
    chunkTitle: row.chunkTitle,
    knowledgeType: row.knowledgeType || 'SOP',
    deviceModelTag: row.deviceModelTag || '',
    chunkContent: row.chunkContent
  })
  editVisible.value = true
}

async function handleUpdate() {
  saving.value = true
  try {
    await updateKbChunkApi(editId.value, editForm)
    ElMessage.success('知识切片已更新')
    editVisible.value = false
    await Promise.all([loadChunks(), loadStats()])
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row, enabledBool) {
  await updateKbChunkApi(row.id, { enabled: enabledBool ? 1 : 0 })
  row.enabled = enabledBool ? 1 : 0
  ElMessage.success(enabledBool ? '已启用该知识切片' : '已停用该知识切片')
  loadStats()
}

async function handleReindex() {
  reindexing.value = true
  try {
    const res = await reindexKbApi(false)
    ElMessage.info(res?.message || '索引刷新完成')
    loadStats()
  } finally {
    reindexing.value = false
  }
}

async function handleDelete(id) {
  await ElMessageBox.confirm('确认删除该知识切片吗？', '删除确认', { type: 'warning' })
  await deleteKbChunkApi(id)
  ElMessage.success('已删除')
  await Promise.all([loadChunks(), loadStats()])
}

async function runSearchTest() {
  if (!testQuery.value.trim()) {
    ElMessage.warning('请输入测试检索词')
    return
  }
  testing.value = true
  try {
    testResults.value = (await searchKbTestApi({
      query: testQuery.value.trim(),
      deviceModelTag: testModelTag.value || undefined,
      topK: 5
    })) || []
  } finally {
    testing.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadChunks(), loadStats()])
  try {
    assetOptions.value = (await listAssetOptionsApi()) || []
  } catch {
    assetOptions.value = []
  }
})
</script>

<style scoped>
.header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.stats-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.stat-item {
  background-color: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-panel);
  padding: 14px 18px;
  box-shadow: var(--shadow-subtle);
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

.upload-box {
  padding: 16px 10px;
  color: var(--text-secondary);
}

.upload-box p {
  margin: 0 0 4px;
  color: var(--text-primary);
}

.upload-box span {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.pager-row {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.preview-title {
  margin: 0 0 10px;
  font-size: var(--text-h2);
  color: var(--text-primary);
}

.preview-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: var(--text-meta);
  color: var(--text-muted);
  margin-bottom: 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--border-subtle);
}

.preview-content {
  white-space: pre-wrap;
  line-height: 1.75;
  padding: 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-canvas);
}

.test-controls {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.test-result-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.test-card {
  padding: 12px 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-canvas);
}

.test-card-head {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  font-size: var(--text-body);
  color: var(--text-primary);
}

.score-tag {
  color: var(--color-primary);
  font-weight: 600;
  white-space: nowrap;
}

.test-card-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 12px;
  color: var(--text-muted);
  margin: 6px 0;
}

.test-card-body {
  margin: 0;
  font-size: var(--text-meta);
  color: var(--text-secondary);
  line-height: 1.65;
}

@media (max-width: 900px) {
  .stats-strip,
  .two-cols {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
