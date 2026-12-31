<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">查重报告记录</h1>
        <p class="page-subtitle">基于 64 位 SimHash 与 4×16 LSH 分桶召回记录，支持历史相似文档左右全文对比及 Excel 导出</p>
      </div>
      <el-button type="primary" :loading="exporting" @click="handleExport">导出查重 Excel 报表</el-button>
    </div>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-input
            v-model="keyword"
            placeholder="按文档标题搜索"
            clearable
            style="width: 220px"
            @keyup.enter="handleSearch"
          />
          <el-button @click="handleSearch">查询</el-button>
          <el-checkbox v-model="alertOnly" @change="handleSearch">仅查看疑似重复预警记录</el-checkbox>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="id" label="记录ID" width="85" class-name="tabular-nums" />
        <el-table-column prop="docId" label="文档ID" width="85" class-name="tabular-nums" />
        <el-table-column prop="simhashHex" label="64 位 SimHash 指纹" width="180" class-name="mono-text" />
        <el-table-column prop="candidateCount" label="LSH 召回候选" width="120" class-name="tabular-nums" />
        <el-table-column prop="minHammingDistance" label="最小海明距离" width="120" class-name="tabular-nums" />
        <el-table-column label="最高相似度" width="110" class-name="tabular-nums">
          <template #default="{ row }">{{ formatSim(row.maxSimilarity) }}%</template>
        </el-table-column>
        <el-table-column label="预警状态" width="125">
          <template #default="{ row }">
            <span class="status-pill" :class="row.isDuplicateAlert === 1 ? 'status-pill--danger' : 'status-pill--success'">
              {{ row.isDuplicateAlert === 1 ? '疑似重复预警' : '正常' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="costMs" label="耗时(ms)" width="95" class-name="tabular-nums" />
        <el-table-column prop="createdAt" label="检测时间" width="170" class-name="tabular-nums" />
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openCompare(row.id)">查看对比</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager-row">
        <el-pagination
          v-model:current-page="current"
          v-model:page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadRecords"
        />
      </div>
    </section>

    <el-drawer v-model="drawerVisible" title="查重相似文档对比详情" size="78%">
      <div v-if="detail">
        <div class="report-summary">
          <div>
            <span class="summary-label">被检文档</span>
            <strong>{{ detail.document?.title || '文档#' + detail.record?.docId }}</strong>
          </div>
          <div>
            <span class="summary-label">最高相似度</span>
            <strong class="tabular-nums">{{ formatSim(detail.record?.maxSimilarity) }}%</strong>
          </div>
          <div>
            <span class="summary-label">最小海明距离</span>
            <strong class="tabular-nums">{{ detail.record?.minHammingDistance }} / 64</strong>
          </div>
          <div>
            <span class="summary-label">64 位指纹</span>
            <code class="mono-text">{{ detail.record?.simhashHex }}</code>
          </div>
          <div>
            <span class="summary-label">计算耗时</span>
            <strong class="tabular-nums">{{ detail.record?.costMs }} ms</strong>
          </div>
        </div>

        <div class="compare-grid">
          <div class="compare-pane">
            <h3>被检文档：{{ detail.document?.title }}</h3>
            <pre class="compare-body">{{ detail.document?.plainContent || '（文档正文为空或已被删除）' }}</pre>
          </div>
          <div class="compare-pane">
            <h3>Top-K 相似历史文档（LSH 召回）</h3>
            <div v-if="detail.matchedDocs?.length" class="match-cards">
              <div v-for="m in detail.matchedDocs" :key="m.docId" class="match-entry">
                <div class="match-top">
                  <strong>{{ m.title || '文档#' + m.docId }}</strong>
                  <span class="tabular-nums">相似度 {{ formatSim(m.similarity) }}% · 距离 {{ m.hammingDistance }}</span>
                </div>
                <p>{{ m.summary }}</p>
                <pre v-if="m.content" class="compare-body matched-body">{{ m.content }}</pre>
              </div>
            </div>
            <el-empty v-else description="无相似历史文档" :image-size="60" />
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { pagePlagiarismRecordsApi, getPlagiarismDetailApi, exportPlagiarismExcelApi } from '@/api/doc'

const loading = ref(false)
const exporting = ref(false)
const rows = ref([])
const total = ref(0)
const current = ref(1)
const size = ref(10)
const alertOnly = ref(false)
const keyword = ref('')

const drawerVisible = ref(false)
const detail = ref(null)

function formatSim(v) {
  return Number(v || 0).toFixed(2)
}

function buildParams() {
  const params = {
    current: current.value,
    size: size.value,
    alertOnly: alertOnly.value ? 1 : 0
  }
  if (keyword.value.trim()) {
    params.keyword = keyword.value.trim()
  }
  return params
}

function handleSearch() {
  current.value = 1
  loadRecords()
}

async function loadRecords() {
  loading.value = true
  try {
    const page = await pagePlagiarismRecordsApi(buildParams())
    rows.value = page?.records || []
    total.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

async function openCompare(id) {
  detail.value = await getPlagiarismDetailApi(id)
  drawerVisible.value = true
}

async function handleExport() {
  exporting.value = true
  try {
    const params = {}
    if (alertOnly.value) params.alertOnly = 1
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    const resp = await exportPlagiarismExcelApi(params)
    const url = URL.createObjectURL(new Blob([resp.data]))
    const link = document.createElement('a')
    link.href = url
    link.download = '运维文档查重报告.xlsx'
    link.click()
    URL.revokeObjectURL(url)
    ElMessage.success('Excel 报表导出成功')
  } finally {
    exporting.value = false
  }
}

onMounted(loadRecords)
</script>

<style scoped>
.pager-row {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.report-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 28px;
  padding: 12px 16px;
  margin-bottom: 16px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
}

.report-summary > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.summary-label {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.compare-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
  align-items: start;
}

.compare-pane h3 {
  margin: 0 0 12px;
  font-size: var(--text-h2);
  font-weight: 600;
}

.compare-body {
  margin: 0;
  padding: 14px;
  background-color: var(--bg-canvas);
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  white-space: pre-wrap;
  word-break: break-word;
  font-family: var(--font-sans);
  font-size: var(--text-body);
  line-height: 1.7;
  max-height: 70vh;
  overflow-y: auto;
}

.matched-body {
  margin-top: 8px;
  max-height: 360px;
  background-color: var(--bg-surface);
}

.match-entry {
  padding: 12px 0;
  border-bottom: 1px solid var(--border-subtle);
}

.match-entry:first-child {
  padding-top: 0;
}

.match-top {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.match-top span {
  font-size: var(--text-meta);
  color: var(--color-primary);
  white-space: nowrap;
}

.match-entry p {
  margin: 6px 0 0;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

@media (max-width: 960px) {
  .compare-grid {
    grid-template-columns: 1fr;
  }
}
</style>
