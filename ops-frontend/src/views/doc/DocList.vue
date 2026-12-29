<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">文档与目录管理</h1>
        <p class="page-subtitle">按树形分类浏览内部运维文档与巡检记录，支持草稿提审与正文查看</p>
      </div>
      <el-button type="primary" @click="router.push('/analysis')">上传新文档并查重</el-button>
    </div>

    <div class="doc-layout">
      <aside class="surface-panel tree-pane" aria-label="文档目录树">
        <div class="tree-header">
          <span>文档目录</span>
          <button type="button" class="reset-btn" @click="selectCategory(null)">全部</button>
        </div>
        <el-tree
          :data="categories"
          :props="{ label: 'categoryName', children: 'children' }"
          node-key="id"
          default-expand-all
          highlight-current
          @node-click="(node) => selectCategory(node.id)"
        />
      </aside>

      <section class="surface-panel">
        <div class="toolbar-row">
          <div class="toolbar-filters">
            <el-input
              v-model="query.keyword"
              placeholder="按文档标题搜索"
              clearable
              style="width: 240px"
              @keyup.enter="loadDocs"
            />
            <el-select v-model="query.auditStatus" placeholder="审核状态" clearable style="width: 140px">
              <el-option label="草稿" :value="0" />
              <el-option label="待审核" :value="1" />
              <el-option label="已发布" :value="2" />
              <el-option label="已驳回" :value="3" />
            </el-select>
            <el-button @click="loadDocs">查询</el-button>
          </div>
        </div>

        <el-table :data="rows" v-loading="loading" border>
          <el-table-column prop="title" label="文档标题" min-width="220" />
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
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openPreview(row)">查看正文</el-button>
              <el-button v-if="row.auditStatus === 0 || row.auditStatus === 3" link type="primary" @click="handleSubmitAudit(row.id)">
                提交审核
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
            @current-change="loadDocs"
          />
        </div>
      </section>
    </div>

    <el-drawer v-model="drawerVisible" :title="activeDoc?.title || '文档正文'" size="46%">
      <pre class="plain-doc-view">{{ activeDoc?.plainContent }}</pre>
    </el-drawer>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getCategoryTreeApi, pageDocsApi, submitDocAuditApi } from '@/api/doc'

const router = useRouter()
const categories = ref([])
const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ current: 1, size: 10, keyword: '', categoryId: null, auditStatus: null })

const drawerVisible = ref(false)
const activeDoc = ref(null)

function auditLabel(s) {
  return { 0: '草稿', 1: '待审核', 2: '已发布', 3: '已驳回' }[s] || '-'
}

function auditClass(s) {
  if (s === 2) return 'status-pill--success'
  if (s === 1) return 'status-pill--warning'
  if (s === 3) return 'status-pill--danger'
  return 'status-pill--neutral'
}

function selectCategory(id) {
  query.categoryId = id
  query.current = 1
  loadDocs()
}

async function loadDocs() {
  loading.value = true
  try {
    const page = await pageDocsApi(query)
    rows.value = page?.records || []
    total.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

function openPreview(row) {
  activeDoc.value = row
  drawerVisible.value = true
}

async function handleSubmitAudit(id) {
  await submitDocAuditApi(id)
  ElMessage.success('已提交运维主管审核')
  loadDocs()
}

onMounted(async () => {
  try {
    categories.value = (await getCategoryTreeApi()) || []
  } catch {
    categories.value = []
  }
  loadDocs()
})
</script>

<style scoped>
.doc-layout {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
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

.reset-btn {
  border: none;
  background: transparent;
  color: var(--color-primary);
  font-size: var(--text-meta);
  cursor: pointer;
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

@media (max-width: 960px) {
  .doc-layout {
    grid-template-columns: 1fr;
  }
}
</style>
