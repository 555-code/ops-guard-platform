<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">运维态势大屏</h1>
        <p class="page-subtitle">汇总运维文档查重预警、资产识别台账分布与风险工单闭环进展</p>
      </div>
      <el-button type="primary" @click="router.push('/analysis')">前往智能分析工作台</el-button>
    </div>

    <!-- 顶部 4 格精炼指标条（无装饰性图标与冗余边框） -->
    <section class="kpi-strip surface-panel" aria-label="核心运维指标">
      <div class="kpi-cell">
        <span class="kpi-label">运维文档总量</span>
        <strong class="kpi-value tabular-nums">{{ summary.docTotal }}</strong>
        <span class="kpi-note">含巡检记录与故障复盘</span>
      </div>
      <div class="kpi-cell">
        <span class="kpi-label">查重预警占比</span>
        <strong class="kpi-value tabular-nums">{{ summary.plagAlertRate }}%</strong>
        <span class="kpi-note">共检测 {{ summary.plagTotal }} 次</span>
      </div>
      <div class="kpi-cell">
        <span class="kpi-label">纳管设备台账</span>
        <strong class="kpi-value tabular-nums">{{ summary.assetTotal }}</strong>
        <span class="kpi-note">已对齐细粒度识别型号</span>
      </div>
      <div class="kpi-cell">
        <span class="kpi-label">风险工单闭环率</span>
        <strong class="kpi-value tabular-nums">{{ summary.ticketCloseRate }}%</strong>
        <span class="kpi-note">累计工单 {{ summary.ticketTotal }} 项</span>
      </div>
    </section>

    <!-- 2x2 响应式 ECharts 栅格 -->
    <section class="chart-grid">
      <article class="surface-panel">
        <div class="panel-heading">
          <h2>研判风险等级分布</h2>
          <span class="chart-meta">来源于智能体结构化结论</span>
        </div>
        <div ref="riskChartRef" class="chart-canvas" />
      </article>

      <article class="surface-panel">
        <div class="panel-heading">
          <h2>纳管设备类型构成</h2>
          <span class="chart-meta">对应台账与视觉分类范围</span>
        </div>
        <div ref="assetChartRef" class="chart-canvas" />
      </article>

      <article class="surface-panel">
        <div class="panel-heading">
          <h2>风险处置工单流转状态</h2>
          <span class="chart-meta">待分派至验收闭环</span>
        </div>
        <div ref="ticketChartRef" class="chart-canvas" />
      </article>

      <article class="surface-panel">
        <div class="panel-heading">
          <h2>三引擎协同架构状态</h2>
          <span class="chart-meta">同学 A / B / C 模块分工位</span>
        </div>
        <div class="engine-list">
          <div class="engine-row">
            <div>
              <div class="engine-name">SimHash + LSH 全文查重引擎</div>
              <div class="engine-desc">64 位指纹 · 4×16 分段桶索引 · 海明距离精算</div>
            </div>
            <span class="status-pill status-pill--success">Spring Boot 内置</span>
          </div>
          <div class="engine-row">
            <div>
              <div class="engine-name">细粒度设备图像分类服务</div>
              <div class="engine-desc">PyTorch ResNet + B-CNN + Attention · Top-3 置信度与离线降级</div>
            </div>
            <span class="status-pill status-pill--neutral">FastAPI :8001</span>
          </div>
          <div class="engine-row">
            <div>
              <div class="engine-name">混合检索 RAG 运维智能体</div>
              <div class="engine-desc">MySQL ngram 全文 + 向量余弦 RRF 融合 · SSE 流式研判</div>
            </div>
            <span class="status-pill status-pill--success">Spring Boot 内置</span>
          </div>
        </div>
      </article>
    </section>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { getDashboardOverviewApi } from '@/api/asset'

const router = useRouter()

const summary = reactive({
  docTotal: 0,
  assetTotal: 0,
  plagTotal: 0,
  plagAlertRate: 0,
  ticketTotal: 0,
  ticketCloseRate: 0
})

const riskChartRef = ref(null)
const assetChartRef = ref(null)
const ticketChartRef = ref(null)

let riskChart = null
let assetChart = null
let ticketChart = null

const PALETTE = {
  primary: '#2B5B84',
  low: '#1E7E5A',
  medium: '#B4690E',
  high: '#B83B3B',
  critical: '#7A2323',
  muted: '#64748B',
  grid: '#E5E9F0'
}

function renderCharts(data) {
  const riskData = data?.riskDistribution || [
    { name: '低危', value: 0 },
    { name: '中危', value: 0 },
    { name: '高危', value: 0 },
    { name: '严重', value: 0 }
  ]
  const assetData = data?.assetDistribution || [
    { name: '交换机', value: 0 },
    { name: '路由器', value: 0 },
    { name: '防火墙', value: 0 },
    { name: '服务器', value: 0 }
  ]
  const ticketData = data?.ticketDistribution || [
    { name: '待分派', value: 0 },
    { name: '处理中', value: 0 },
    { name: '待验收', value: 0 },
    { name: '已关闭', value: 0 }
  ]

  riskChart?.setOption({
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, textStyle: { color: PALETTE.muted, fontSize: 13 } },
    color: [PALETTE.low, PALETTE.medium, PALETTE.high, PALETTE.critical],
    series: [
      {
        type: 'pie',
        radius: ['52%', '74%'],
        center: ['50%', '44%'],
        itemStyle: { borderColor: '#fff', borderWidth: 2 },
        label: { show: false },
        data: riskData
      }
    ]
  })

  assetChart?.setOption({
    tooltip: { trigger: 'axis' },
    grid: { top: 20, right: 16, bottom: 28, left: 40 },
    xAxis: {
      type: 'category',
      data: assetData.map((d) => d.name),
      axisLine: { lineStyle: { color: PALETTE.grid } },
      axisLabel: { color: PALETTE.muted, fontSize: 13 }
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      splitLine: { lineStyle: { color: PALETTE.grid } },
      axisLabel: { color: PALETTE.muted, fontSize: 13 }
    },
    series: [
      {
        type: 'bar',
        barWidth: 32,
        itemStyle: { color: PALETTE.primary, borderRadius: [4, 4, 0, 0] },
        data: assetData.map((d) => d.value)
      }
    ]
  })

  ticketChart?.setOption({
    tooltip: { trigger: 'axis' },
    grid: { top: 20, right: 16, bottom: 28, left: 40 },
    xAxis: {
      type: 'category',
      data: ticketData.map((d) => d.name),
      axisLine: { lineStyle: { color: PALETTE.grid } },
      axisLabel: { color: PALETTE.muted, fontSize: 13 }
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      splitLine: { lineStyle: { color: PALETTE.grid } },
      axisLabel: { color: PALETTE.muted, fontSize: 13 }
    },
    series: [
      {
        type: 'bar',
        barWidth: 32,
        itemStyle: { color: '#5B82A3', borderRadius: [4, 4, 0, 0] },
        data: ticketData.map((d) => d.value)
      }
    ]
  })
}

function handleResize() {
  riskChart?.resize()
  assetChart?.resize()
  ticketChart?.resize()
}

onMounted(async () => {
  riskChart = echarts.init(riskChartRef.value)
  assetChart = echarts.init(assetChartRef.value)
  ticketChart = echarts.init(ticketChartRef.value)
  window.addEventListener('resize', handleResize)

  try {
    const data = await getDashboardOverviewApi()
    if (data?.summary) {
      Object.assign(summary, data.summary)
    }
    renderCharts(data)
  } catch {
    renderCharts(null)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  riskChart?.dispose()
  assetChart?.dispose()
  ticketChart?.dispose()
})
</script>

<style scoped>
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  padding: 0;
}

.kpi-cell {
  padding: 20px 24px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  border-right: 1px solid var(--border-subtle);
}

.kpi-cell:last-child {
  border-right: none;
}

.kpi-label {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.kpi-value {
  font-size: 28px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--text-primary);
  line-height: 1.2;
}

.kpi-note {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.chart-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
}

.chart-meta {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.chart-canvas {
  width: 100%;
  height: 250px;
}

.engine-list {
  display: flex;
  flex-direction: column;
}

.engine-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px 0;
  border-bottom: 1px solid var(--border-subtle);
}

.engine-row:first-child {
  padding-top: 6px;
}

.engine-row:last-child {
  border-bottom: none;
  padding-bottom: 4px;
}

.engine-name {
  font-size: var(--text-body);
  font-weight: 600;
  color: var(--text-primary);
}

.engine-desc {
  margin-top: 2px;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

@media (max-width: 1024px) {
  .kpi-strip {
    grid-template-columns: repeat(2, 1fr);
  }
  .kpi-cell:nth-child(2) {
    border-right: none;
  }
  .kpi-cell:nth-child(1),
  .kpi-cell:nth-child(2) {
    border-bottom: 1px solid var(--border-subtle);
  }
  .chart-grid {
    grid-template-columns: 1fr;
  }
}
</style>
