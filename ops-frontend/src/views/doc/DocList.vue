<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">文档与目录管理</h1>
        <p class="page-subtitle">按树形分类浏览内部运维文档与巡检记录，支持上传/在线录入、草稿编辑提审、正文查看与重新查重</p>
      </div>
      <div class="header-actions">
        <el-button @click="router.push('/analysis')">智能分析工作台</el-button>
        <el-button :loading="exportingDocs" @click="handleExportDocs">导出文档清单</el-button>
        <el-button type="primary" @click="openCreateDoc">新增文档</el-button>
      </div>
    </div>

    <div class="doc-layout">
      <aside class="surface-panel tree-pane" aria-label="文档目录树">
        <div class="tree-header">
          <span>文档目录</span>
          <div class="tree-header-actions">
            <button type="button" class="reset-btn" @click="selectCategory(null)">全部</button>
            <el-button v-if="canManageCategory" link type="primary" size="small" @click="openCategoryDialog()">
              新增目录
            </el-button>
          </div>
        </div>
        <el-tree
          :data="categories"
          :props="{ label: 'categoryName', children: 'children' }"
          node-key="id"
          default-expand-all
          highlight-current
          :expand-on-click-node="false"
          @node-click="(node) => selectCategory(node.id)"
        >
          <template #default="{ data }">
            <span class="tree-node">
              <span class="tree-label" :title="data.categoryName">{{ data.categoryName }}</span>
              <span v-if="canManageCategory" class="tree-node-actions" @click.stop>
                <el-button link type="primary" size="small" @click.stop="openCategoryDialog(data)">编辑</el-button>
                <el-button link type="danger" size="small" @click.stop="handleDeleteCategory(data)">删除</el-button>
              </span>
            </span>
          </template>
        </el-tree>
      </aside>

      <section class="surface-panel">
        <div class="toolbar-row">
          <div class="toolbar-filters">
            <el-input
              v-model="query.keyword"
              placeholder="按标题或正文关键词搜索"
              clearable
              style="width: 220px"
              @keyup.enter="handleSearch"
            />
            <el-select v-model="query.auditStatus" placeholder="审核状态" clearable style="width: 130px">
              <el-option label="草稿" :value="0" />
              <el-option label="待审核" :value="1" />
              <el-option label="已发布" :value="2" />
              <el-option label="已驳回" :value="3" />
            </el-select>
            <el-date-picker
              v-model="dateRange"
              type="datetimerange"
              value-format="YYYY-MM-DD HH:mm:ss"
              start-placeholder="开始时间"
              end-placeholder="结束时间"
              range-separator="至"
              style="width: 340px"
            />
            <el-button @click="handleSearch">查询</el-button>
            <el-button @click="resetQuery">重置</el-button>
          </div>
        </div>

        <el-table :data="rows" v-loading="loading" border>
          <el-table-column prop="title" label="文档标题" min-width="220" show-overflow-tooltip />
          <el-table-column prop="sourceType" label="来源" width="95">
            <template #default="{ row }">{{ row.sourceType === 'UPLOAD' ? '文件上传' : '在线录入' }}</template>
          </el-table-column>
          <el-table-column prop="wordCount" label="字数" width="90" class-name="tabular-nums" />
          <el-table-column label="审核状态" width="110">
            <template #default="{ row }">
              <span class="status-pill" :class="auditClass(row.auditStatus)">{{ auditLabel(row.auditStatus) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="createdAt" label="创建时间" width="170" class-name="tabular-nums" />
          <el-table-column label="操作" width="300" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openPreview(row)">查看</el-button>
              <el-button v-if="canEditDoc(row)" link type="primary" @click="openEditDoc(row)">编辑</el-button>
              <el-button
                v-if="row.auditStatus === 0 || row.auditStatus === 3"
                link
                type="primary"
                :disabled="!canEditDoc(row)"
                @click="handleSubmitAudit(row)"
              >
                提交审核
              </el-button>
              <el-button link type="primary" :loading="recheckingId === row.id" @click="handleRecheck(row)">
                重新查重
              </el-button>
              <el-button v-if="canEditDoc(row)" link type="danger" @click="handleDeleteDoc(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager-row">
          <el-pagination
            v-model:current-page="query.current"
            v-model:page-size="query.size"
            :total="total"
            layout="total, prev, pager, next"
            @current-change="loadDocs"
          />
        </div>
      </section>
    </div>

    <!-- 新增/编辑文档 -->
    <el-dialog
      v-model="docDialogVisible"
      :title="editingDoc ? '编辑文档草稿' : '新增运维文档'"
      width="760px"
      :close-on-click-modal="false"
    >
      <el-form :model="docForm" label-position="top">
        <div class="dialog-grid">
          <el-form-item label="文档标题" required>
            <el-input v-model="docForm.title" maxlength="200" show-word-limit placeholder="例如：3F 核心交换机广播风暴巡检记录" />
          </el-form-item>
          <el-form-item label="所属目录" required>
            <el-tree-select
              v-model="docForm.categoryId"
              :data="categories"
              :props="{ label: 'categoryName', value: 'id', children: 'children' }"
              check-strictly
              placeholder="选择文档目录"
              style="width: 100%"
            />
          </el-form-item>
        </div>

        <el-form-item v-if="!editingDoc" label="录入方式">
          <el-radio-group v-model="docForm.mode">
            <el-radio-button label="UPLOAD">上传文档文件</el-radio-button>
            <el-radio-button label="MANUAL">在线录入正文</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-form-item
          v-if="docForm.mode === 'UPLOAD'"
          :label="editingDoc ? '替换上传文件（不选则保留当前正文）' : '上传运维文档（支持 .docx / .pdf / .md / .txt）'"
        >
          <el-upload
            drag
            :auto-upload="false"
            :limit="1"
            accept=".docx,.pdf,.md,.txt"
            :on-change="handleDocFileChange"
            :on-remove="handleDocFileRemove"
            style="width: 100%"
          >
            <div class="upload-inner">
              <p>将文档拖拽至此处，或点击选择文件</p>
              <span>后端自动提取纯文本并去除 HTML/Markdown 标记后回显</span>
            </div>
          </el-upload>
          <p v-if="parseHint" class="form-hint">{{ parseHint }}</p>
        </el-form-item>

        <el-form-item v-if="docForm.mode === 'MANUAL' || editingDoc" :label="docForm.mode === 'UPLOAD' ? '文档正文（只读预览）' : '文档正文'" required>
          <el-input
            v-model="docForm.content"
            type="textarea"
            :rows="9"
            :readonly="docForm.mode === 'UPLOAD'"
            placeholder="输入现场巡检现象、设备告警日志、排查过程与处置结论..."
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="docDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingDoc" @click="handleSaveDoc">
          {{ editingDoc ? '保存修改' : '保存并查重' }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 新增/编辑目录 -->
    <el-dialog
      v-model="categoryDialogVisible"
      :title="editingCategory ? '编辑文档目录' : '新增文档目录'"
      width="520px"
      :close-on-click-modal="false"
    >
      <el-form :model="categoryForm" label-position="top">
        <el-form-item label="目录名称" required>
          <el-input v-model="categoryForm.categoryName" maxlength="80" show-word-limit placeholder="例如：交换路由故障" />
        </el-form-item>
        <el-form-item label="父目录">
          <el-tree-select
            v-model="categoryForm.parentId"
            :data="parentCategoryOptions"
            :props="{ label: 'categoryName', value: 'id', children: 'children' }"
            check-strictly
            placeholder="不选则为顶级目录"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="categoryForm.sortOrder" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="目录说明">
          <el-input v-model="categoryForm.description" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="categoryDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingCategory" @click="handleSaveCategory">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="drawerVisible" :title="activeDoc?.title || '文档正文'" size="50%">
      <div v-if="activeDoc" class="doc-meta">
        <span>来源：{{ activeDoc.sourceType === 'UPLOAD' ? '文件上传' : '在线录入' }}</span>
        <span>字数：{{ activeDoc.wordCount }}</span>
        <span>状态：{{ auditLabel(activeDoc.auditStatus) }}</span>
        <span>创建时间：{{ activeDoc.createdAt }}</span>
        <span v-if="activeDoc.auditRemark">审核意见：{{ activeDoc.auditRemark }}</span>
      </div>
      <pre class="plain-doc-view">{{ activeDoc?.plainContent }}</pre>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import {
  getCategoryTreeApi,
  createCategoryApi,
  updateCategoryApi,
  deleteCategoryApi,
  pageDocsApi,
  createDocApi,
  updateDocApi,
  deleteDocApi,
  exportDocsExcelApi,
  previewParseDocApi,
  submitDocAuditApi,
  recheckPlagiarismApi
} from '@/api/doc'

const router = useRouter()
const authStore = useAuthStore()

const canManageCategory = computed(() => authStore.hasRole('ADMIN', 'OPS_LEAD'))
const managerRoles = computed(() => authStore.hasRole('ADMIN', 'OPS_LEAD'))

const categories = ref([])
const loading = ref(false)
const rows = ref([])
const total = ref(0)
const dateRange = ref([])
const query = reactive({ current: 1, size: 10, keyword: '', categoryId: null, auditStatus: null })

const drawerVisible = ref(false)
const activeDoc = ref(null)

const docDialogVisible = ref(false)
const savingDoc = ref(false)
const editingDoc = ref(null)
const selectedDocFile = ref(null)
const parseHint = ref('')
const docForm = reactive({ title: '', categoryId: 1, mode: 'UPLOAD', content: '' })

const categoryDialogVisible = ref(false)
const savingCategory = ref(false)
const editingCategory = ref(null)
const categoryForm = reactive({ parentId: 0, categoryName: '', sortOrder: 0, description: '' })
const recheckingId = ref(null)
const exportingDocs = ref(false)

function auditLabel(s) {
  return { 0: '草稿', 1: '待审核', 2: '已发布', 3: '已驳回' }[s] || '-'
}

function auditClass(s) {
  if (s === 2) return 'status-pill--success'
  if (s === 1) return 'status-pill--warning'
  if (s === 3) return 'status-pill--danger'
  return 'status-pill--neutral'
}

function formatSim(v) {
  return Number(v || 0).toFixed(2)
}

function canEditDoc(row) {
  const editableStatus = row.auditStatus === 0 || row.auditStatus === 3
  if (!editableStatus) return false
  return managerRoles.value || row.creatorId === authStore.user?.id
}

function buildParams() {
  const params = {
    current: query.current,
    size: query.size
  }
  if (query.keyword?.trim()) params.keyword = query.keyword.trim()
  if (query.categoryId !== null && query.categoryId !== undefined && query.categoryId !== '') {
    params.categoryId = query.categoryId
  }
  if (query.auditStatus !== null && query.auditStatus !== undefined && query.auditStatus !== '') {
    params.auditStatus = query.auditStatus
  }
  if (dateRange.value?.length === 2) {
    params.startTime = dateRange.value[0]
    params.endTime = dateRange.value[1]
  }
  return params
}

function selectCategory(id) {
  query.categoryId = id
  query.current = 1
  loadDocs()
}

function handleSearch() {
  query.current = 1
  loadDocs()
}

function resetQuery() {
  query.keyword = ''
  query.auditStatus = null
  query.categoryId = null
  dateRange.value = []
  query.current = 1
  loadDocs()
}

async function loadDocs() {
  loading.value = true
  try {
    const page = await pageDocsApi(buildParams())
    rows.value = page?.records || []
    total.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

async function loadCategories() {
  try {
    categories.value = (await getCategoryTreeApi()) || []
  } catch {
    categories.value = []
  }
}

function openPreview(row) {
  activeDoc.value = row
  drawerVisible.value = true
}

function openCreateDoc() {
  editingDoc.value = null
  selectedDocFile.value = null
  parseHint.value = ''
  docForm.title = ''
  docForm.categoryId = query.categoryId || categories.value[0]?.id || 1
  docForm.mode = 'UPLOAD'
  docForm.content = ''
  docDialogVisible.value = true
}

function openEditDoc(row) {
  editingDoc.value = row
  selectedDocFile.value = null
  parseHint.value = row.sourceType === 'UPLOAD'
    ? `原文件：${row.fileName || '-'}（不重新上传则保留当前正文）`
    : ''
  docForm.title = row.title
  docForm.categoryId = row.categoryId
  docForm.mode = row.sourceType === 'MANUAL' ? 'MANUAL' : 'UPLOAD'
  docForm.content = row.plainContent || ''
  docDialogVisible.value = true
}

async function handleDocFileChange(uploadFile) {
  selectedDocFile.value = uploadFile.raw
  if (!docForm.title && uploadFile.name) {
    docForm.title = uploadFile.name.replace(/\.[^.]+$/, '')
  }
  parseHint.value = '正在解析文档正文...'
  try {
    const parsed = await previewParseDocApi(uploadFile.raw)
    docForm.content = parsed?.plainContent || ''
    parseHint.value = `已解析 ${parsed?.wordCount || 0} 字，保存时将再次校验并执行查重`
  } catch {
    parseHint.value = '文档解析失败，请检查文件格式或内容'
  }
}

function handleDocFileRemove() {
  selectedDocFile.value = null
  parseHint.value = ''
  if (!editingDoc.value) {
    docForm.content = ''
  }
}

async function handleSaveDoc() {
  if (!docForm.title.trim()) {
    ElMessage.warning('请填写文档标题')
    return
  }
  if (!docForm.categoryId) {
    ElMessage.warning('请选择所属目录')
    return
  }
  if (!editingDoc.value) {
    if (docForm.mode === 'UPLOAD' && !selectedDocFile.value) {
      ElMessage.warning('请上传运维文档文件')
      return
    }
    if (docForm.mode === 'MANUAL' && !docForm.content.trim()) {
      ElMessage.warning('请输入文档正文')
      return
    }
  } else if (!selectedDocFile.value && docForm.mode === 'MANUAL' && !docForm.content.trim()) {
    ElMessage.warning('文档正文不能为空')
    return
  }

  const fd = new FormData()
  fd.append('title', docForm.title.trim())
  fd.append('categoryId', String(docForm.categoryId))
  if (selectedDocFile.value) {
    fd.append('file', selectedDocFile.value)
  } else if (docForm.mode === 'MANUAL' || editingDoc.value) {
    fd.append('content', docForm.content)
  }

  savingDoc.value = true
  try {
    const res = editingDoc.value
      ? await updateDocApi(editingDoc.value.id, fd)
      : await createDocApi(fd)
    const plag = res?.plagiarism
    if (plag) {
      if (plag.isAlert) {
        ElMessage.warning(
          `文档已保存，触发查重预警：最高相似度 ${formatSim(plag.maxSimilarity)}%，最小海明距离 ${plag.minHammingDistance}`
        )
      } else {
        ElMessage.success(
          `文档已保存并完成查重：最高相似度 ${formatSim(plag.maxSimilarity)}%，最小海明距离 ${plag.minHammingDistance}`
        )
      }
    } else {
      ElMessage.success(editingDoc.value ? '文档修改已保存' : '文档已保存')
    }
    docDialogVisible.value = false
    await loadCategories()
    await loadDocs()
  } finally {
    savingDoc.value = false
  }
}

async function handleSubmitAudit(row) {
  try {
    await ElMessageBox.confirm(`确认将《${row.title}》提交运维主管审核吗？提交后不可编辑。`, '提交审核', {
      type: 'warning',
      confirmButtonText: '确认提交',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  await submitDocAuditApi(row.id)
  ElMessage.success('已提交运维主管审核')
  loadDocs()
}

async function handleDeleteDoc(row) {
  try {
    await ElMessageBox.confirm(`确认删除草稿《${row.title}》吗？该操作会同时清理其查重索引。`, '删除文档', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  await deleteDocApi(row.id)
  ElMessage.success('文档已删除')
  loadDocs()
}

async function handleRecheck(row) {
  recheckingId.value = row.id
  try {
    const result = await recheckPlagiarismApi(row.id)
    if (result?.isAlert) {
      ElMessage.warning(
        `重新查重完成：触发预警，最高相似度 ${formatSim(result.maxSimilarity)}%，最小海明距离 ${result.minHammingDistance}`
      )
    } else {
      ElMessage.success(
        `重新查重完成：最高相似度 ${formatSim(result.maxSimilarity)}%，最小海明距离 ${result.minHammingDistance}`
      )
    }
  } finally {
    recheckingId.value = null
  }
}

async function handleExportDocs() {
  exportingDocs.value = true
  try {
    const params = { ...buildParams() }
    delete params.current
    delete params.size
    const resp = await exportDocsExcelApi(params)
    const url = URL.createObjectURL(new Blob([resp.data]))
    const link = document.createElement('a')
    link.href = url
    link.download = '运维文档清单.xlsx'
    link.click()
    URL.revokeObjectURL(url)
    ElMessage.success('文档清单导出成功')
  } finally {
    exportingDocs.value = false
  }
}

function filterCategoryTree(nodes, excludeId) {
  const result = []
  for (const node of nodes || []) {
    if (node.id === excludeId) continue
    const copy = { ...node, children: filterCategoryTree(node.children, excludeId) }
    result.push(copy)
  }
  return result
}

const parentCategoryOptions = computed(() =>
  filterCategoryTree(categories.value, editingCategory.value?.id)
)

function openCategoryDialog(node) {
  editingCategory.value = node || null
  categoryForm.parentId = node?.parentId ?? 0
  categoryForm.categoryName = node?.categoryName || ''
  categoryForm.sortOrder = node?.sortOrder ?? 0
  categoryForm.description = node?.description || ''
  categoryDialogVisible.value = true
}

async function handleSaveCategory() {
  if (!categoryForm.categoryName.trim()) {
    ElMessage.warning('请填写目录名称')
    return
  }
  const payload = {
    parentId: categoryForm.parentId || 0,
    categoryName: categoryForm.categoryName.trim(),
    sortOrder: categoryForm.sortOrder ?? 0,
    description: categoryForm.description
  }
  savingCategory.value = true
  try {
    if (editingCategory.value) {
      await updateCategoryApi(editingCategory.value.id, payload)
      ElMessage.success('目录已更新')
    } else {
      await createCategoryApi(payload)
      ElMessage.success('目录已创建')
    }
    categoryDialogVisible.value = false
    await loadCategories()
    await loadDocs()
  } finally {
    savingCategory.value = false
  }
}

async function handleDeleteCategory(node) {
  try {
    await ElMessageBox.confirm(`确认删除目录「${node.categoryName}」吗？目录下存在子目录或文档时无法删除。`, '删除目录', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }
  await deleteCategoryApi(node.id)
  ElMessage.success('目录已删除')
  if (query.categoryId === node.id) {
    query.categoryId = null
  }
  await loadCategories()
  await loadDocs()
}

onMounted(async () => {
  await loadCategories()
  await loadDocs()
})
</script>

<style scoped>
.header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.doc-layout {
  display: grid;
  grid-template-columns: 250px minmax(0, 1fr);
  gap: 20px;
}

.tree-pane {
  padding: 16px;
}

.tree-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--text-meta);
  font-weight: 600;
  color: var(--text-muted);
  padding-bottom: 10px;
  margin-bottom: 8px;
  border-bottom: 1px solid var(--border-subtle);
}

.tree-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.reset-btn {
  border: none;
  background: transparent;
  color: var(--color-primary);
  font-size: var(--text-meta);
  cursor: pointer;
  padding: 0;
}

.tree-node {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding-right: 4px;
}

.tree-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tree-node-actions {
  display: none;
  flex-shrink: 0;
}

.tree-node:hover .tree-node-actions {
  display: inline-flex;
}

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

.doc-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  padding-bottom: 12px;
  margin-bottom: 14px;
  border-bottom: 1px solid var(--border-subtle);
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.dialog-grid {
  display: grid;
  grid-template-columns: 1.2fr 0.8fr;
  gap: 12px;
}

.upload-inner {
  padding: 14px 12px;
  color: var(--text-secondary);
}

.upload-inner p {
  margin: 0 0 4px;
  font-size: var(--text-body);
  color: var(--text-primary);
}

.upload-inner span {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.form-hint {
  margin: 6px 0 0;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

@media (max-width: 1080px) {
  .doc-layout,
  .dialog-grid {
    grid-template-columns: 1fr;
  }
}
</style>
