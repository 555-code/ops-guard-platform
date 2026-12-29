<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">查重报告记录</h1>
        <p class="page-subtitle">基于 64 位 SimHash 与 LSH 分桶召回记录，支持历史相似文档并排对比及 Excel 导出</p>
      </div>
      <el-button type="primary" :loading="exporting" @click="handleExport">导出查重 Excel 报表</el-button>
    </div>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-checkbox v-model="alertOnly" @change="loadRecords">仅查看疑似重复预警记录</el-checkbox>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="id" label="记录ID" width="90" class-name="tabular-nums" />
        <el-table-column prop="docId" label="文档ID" width="90" class-name="tabular-nums" />
        <el-table-column prop="simhashHex" label="64 位 SimHash 指纹" width="180" class-name="mono-text" />
        <el-table-column prop="candidateCount" label="LSH 召回候选" width="120" class-name="tabular-nums" />
        <el-table-column prop="minHammingDistance" label="最小海明距离" width="120" class-name="tabular-nums" />
        <el-table-column label="最高相似度" width="110" class-name="tabular-nums">
          <template #default="{ row }">{{ row.maxSimilarity }}%</template>
        </el-table-column>
        <el-table-column label="预警状态" width="120">
          <template #default="{ row }">
            <span class="status-pill" :class="row.isDuplicateAlert === 1 ? 'status-pill--danger' : 'status-pill--success'">
              {{ row.isDuplicateAlert === 1 ? '疑似重复预警' : '正常' }}
            </span>
          </template>
        </el-table-column>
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

    <el-drawer v-model="drawerVisible" title="查重相似文档对比详情" size="68%">
      <div v-if="detail" class="compare-grid">
        <div class="compare-pane">
          <h3>被检文档：{{ detail.document?.title }}</h3>
          <pre class="compare-body">{{ detail.document?.plainContent }}</pre>
        </div>
        <div class="compare-pane">
          <h3>Top-K 相似历史文档（LSH 召回）</h3>
          <div v-if="detail.matchedDocs?.length" class="match-cards">
            <div v-for="m in detail.matchedDocs" :key="m.docId" class="match-entry">
              <div class="match-top">
                <strong>{{ m.title }}</strong>
                <span class="tabular-nums">相似度 {{ m.similarity }}% · 距离 {{ m.hammingDistance }}</span>
              </div>
              <p>{{ m.summary }}</p>
            </div>
          </div>
          <el-empty v-else description="无相似历史文档" :image-size="60" />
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

const drawerVisible = ref(false)
const detail = ref(null)

async function loadRecords() {
  loading.value = true
  try {
    const page = await pagePlagiarismRecordsApi({
      current: current.value,
      size: size.value,
      alertOnly: alertOnly.value ? 1 : 0
    })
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
    const resp = await exportPlagiarismExcelApi()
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

.compare-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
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
  font-family: var(--font-sans);
  font-size: var(--text-body);
  line-height: 1.7;
}

.match-entry {
  padding: 12px 0;
  border-bottom: 1px solid var(--border-subtle);
}

.match-top {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.match-top span {
  font-size: var(--text-meta);
  color: var(--color-primary);
}

.match-entry p {
  margin: 6px 0 0;
  font-size: var(--text-meta);
  color: var(--text-muted);
}
</style>
