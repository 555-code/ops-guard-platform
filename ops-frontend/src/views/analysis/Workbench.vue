<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">智能分析工作台</h1>
        <p class="page-subtitle">上传运维文档与设备照片，分阶段执行 SimHash 查重、细粒度设备识别与 RAG 风险研判</p>
      </div>
      <div class="header-actions">
        <span class="engine-badge" :class="engineStatus.chatConfigured ? 'is-live' : 'is-demo'">
          {{ engineStatus.chatConfigured ? `大模型直连 · ${engineStatus.chatModel}` : 'RAG 检索增强演示模式' }}
        </span>
        <el-button @click="openHistoryDrawer">历史任务 ({{ recentTasks.length }})</el-button>
        <template v-if="stageOne">
          <el-button @click="handleSubmitAudit" :loading="auditSubmitting">提交主管审核</el-button>
          <el-button type="primary" :disabled="!sessionId" @click="openTicketDialog">一键转风险处置单</el-button>
        </template>
      </div>
    </div>

    <!-- 提交区：左文档输入 + 右设备照片 -->
    <section class="surface-panel">
      <div class="panel-heading">
        <h2>提交运维记录与设备照片</h2>
        <el-segmented v-model="inputMode" :options="modeOptions" size="default" />
      </div>

      <div class="submit-grid">
        <div class="submit-col">
          <div class="form-row-two">
            <div class="field-group">
              <label class="field-label" for="doc-title-input">文档/巡检标题</label>
              <el-input
                id="doc-title-input"
                v-model="form.title"
                placeholder="例如：3F 核心交换机广播风暴巡检记录"
              />
            </div>
            <div class="field-group">
              <label class="field-label">所属目录</label>
              <el-tree-select
                v-model="form.categoryId"
                :data="categoryTree"
                :props="{ label: 'categoryName', value: 'id', children: 'children' }"
                check-strictly
                placeholder="选择文档目录"
                style="width: 100%"
              />
            </div>
          </div>

          <div v-if="inputMode === 'UPLOAD'" class="field-group">
            <label class="field-label">上传运维文档（支持 .docx / .pdf / .md / .txt）</label>
            <el-upload
              drag
              :auto-upload="false"
              :limit="1"
              accept=".docx,.pdf,.md,.txt"
              :on-change="handleDocFileChange"
              :on-remove="() => (docFile = null)"
            >
              <div class="upload-inner">
                <el-icon :size="24"><UploadFilled /></el-icon>
                <p>将文档拖拽至此处，或点击选择文件</p>
                <span>支持自动提取 Word / PDF / Markdown / TXT 纯文本</span>
              </div>
            </el-upload>
          </div>

          <div v-else class="field-group">
            <label class="field-label" for="doc-content-input">在线录入巡检/故障正文</label>
            <el-input
              id="doc-content-input"
              v-model="form.content"
              type="textarea"
              :rows="6"
              placeholder="输入现场巡检现象、设备告警日志、端口状态与排查过程..."
            />
          </div>
        </div>

        <div class="submit-col">
          <div class="field-group">
            <label class="field-label">设备现场照片（触发 PyTorch 细粒度型号识别）</label>
            <el-upload
              drag
              :auto-upload="false"
              :limit="1"
              accept="image/jpeg,image/png,image/webp"
              :on-change="handleImageChange"
              :on-remove="handleImageRemove"
              :show-file-list="false"
            >
              <div v-if="imagePreviewUrl" class="image-preview-wrap">
                <img :src="imagePreviewUrl" alt="已上传运维设备照片预览" class="image-preview" />
                <span class="preview-hint">点击重新选择设备照片</span>
              </div>
              <div v-else class="upload-inner">
                <el-icon :size="24"><Picture /></el-icon>
                <p>上传设备铭牌或机柜正面照片</p>
                <span>支持 JPG / PNG / WebP（≤ 10MB），未上传也可仅执行文档查重</span>
              </div>
            </el-upload>
          </div>
        </div>
      </div>

      <div class="submit-footer">
        <span class="submit-hint">
          阶段一并发执行查重与识图（约 0.5–2 秒），确认设备型号后进入阶段二流式风险研判。
        </span>
        <div class="footer-btns">
          <el-button v-if="inputMode === 'MANUAL'" @click="fillSampleIncident">填入演示巡检样例</el-button>
          <el-button type="primary" :loading="submitting" @click="handleStartAnalysis">
            开始阶段一查重与识图
          </el-button>
        </div>
      </div>
    </section>

    <!-- 阶段一并排结果：左查重 + 右设备识别 -->
    <section v-if="stageOne" class="stage-one-grid">
      <!-- 左侧：同学 C SimHash + LSH 查重结果 -->
      <article class="surface-panel">
        <div class="panel-heading">
          <h2>文档查重报告（SimHash + LSH）</h2>
          <span
            class="status-pill"
            :class="stageOne.plagiarism?.isAlert ? 'status-pill--danger' : 'status-pill--success'"
          >
            {{ stageOne.plagiarism?.isAlert ? '疑似重复预警' : '相似度正常' }}
          </span>
        </div>

        <div class="metric-row">
          <div>
            <span class="metric-label">最高相似度</span>
            <strong class="metric-val tabular-nums">{{ formatSim(stageOne.plagiarism?.maxSimilarity) }}%</strong>
          </div>
          <div>
            <span class="metric-label">最小海明距离</span>
            <strong class="metric-val tabular-nums">{{ stageOne.plagiarism?.minHammingDistance ?? 64 }} / 64</strong>
          </div>
          <div>
            <span class="metric-label">64 位指纹</span>
            <code class="mono-text">{{ stageOne.plagiarism?.simhashHex || '-' }}</code>
          </div>
        </div>

        <div class="sub-section-title">
          Top-K 相似历史文档（LSH 分桶召回，候选 {{ stageOne.plagiarism?.candidateCount ?? 0 }} 篇）
        </div>
        <div v-if="stageOne.plagiarism?.matchedDocs?.length" class="matched-list">
          <div
            v-for="item in stageOne.plagiarism.matchedDocs"
            :key="item.docId"
            class="matched-item"
          >
            <div class="matched-head">
              <strong>{{ item.title }}</strong>
              <span class="tabular-nums matched-score">相似度 {{ formatSim(item.similarity) }}% · 距离 {{ item.hammingDistance }}</span>
            </div>
            <p class="matched-summary">{{ item.summary }}</p>
          </div>
        </div>
        <el-empty v-else description="当前文档库暂无相似历史文档，本篇已自动建立 LSH 索引" :image-size="60" />
      </article>

      <!-- 右侧：同学 A 细粒度图像分类与台账联动 -->
      <article class="surface-panel">
        <div class="panel-heading">
          <h2>设备型号细粒度识别与台账联动</h2>
          <span v-if="stageOne.vision" class="status-pill" :class="visionStatusClass">
            {{ visionStatusText }}
          </span>
          <span v-else class="status-pill status-pill--neutral">未上传照片</span>
        </div>

        <template v-if="stageOne.vision">
          <div v-if="stageOne.vision.needManualConfirm" class="confirm-banner">
            <p class="confirm-tip">
              {{
                stageOne.vision.status === 'DEGRADED'
                  ? '图像识别服务暂不可用或超时，请手动从设备台账选择设备型号：'
                  : 'Top-1 识别置信度低于 60%，请核对后确认或修正设备型号：'
              }}
            </p>
            <div class="confirm-controls">
              <el-select
                v-model="manualModelCode"
                filterable
                placeholder="选择设备台账型号"
                style="flex: 1"
              >
                <el-option
                  v-for="asset in assetOptions"
                  :key="asset.modelCode"
                  :label="`${asset.modelName} (${asset.modelCode})`"
                  :value="asset.modelCode"
                />
              </el-select>
              <el-button type="primary" :loading="confirmingModel" @click="handleConfirmModel">
                确认型号
              </el-button>
            </div>
          </div>

          <div v-if="stageOne.vision.topK?.length" class="topk-list">
            <div v-for="(cand, idx) in stageOne.vision.topK" :key="cand.model_code || idx" class="topk-item">
              <div class="topk-head">
                <span>{{ cand.model_name || cand.modelName }}</span>
                <span class="tabular-nums">{{ Math.round((cand.confidence || 0) * 1000) / 10 }}%</span>
              </div>
              <el-progress
                :percentage="Math.round((cand.confidence || 0) * 100)"
                :show-text="false"
                :stroke-width="6"
                :color="idx === 0 ? '#2B5B84' : '#94A3B8'"
              />
            </div>
          </div>

          <div v-if="stageOne.vision.matchedAsset" class="asset-brief">
            <div class="sub-section-title">自动关联设备台账</div>
            <dl class="kv-grid">
              <div>
                <dt>设备名称</dt>
                <dd>{{ stageOne.vision.matchedAsset.assetName }}</dd>
              </div>
              <div>
                <dt>型号编码</dt>
                <dd class="mono-text">{{ stageOne.vision.matchedAsset.modelCode }}</dd>
              </div>
              <div>
                <dt>机房位置</dt>
                <dd>{{ stageOne.vision.matchedAsset.location || '-' }}</dd>
              </div>
              <div>
                <dt>当前固件</dt>
                <dd class="mono-text">{{ stageOne.vision.matchedAsset.firmwareVersion || '-' }}</dd>
              </div>
              <div class="kv-full">
                <dt>已知脆弱点</dt>
                <dd>{{ stageOne.vision.matchedAsset.knownRisks || '暂无记录' }}</dd>
              </div>
            </dl>
          </div>
        </template>
        <el-empty v-else description="本次提交未附带设备照片，阶段二将仅基于文档与查重结果研判" :image-size="60" />
      </article>
    </section>

    <!-- 阶段二：同学 B RAG 运维智能体流式研判与多轮追问 -->
    <section v-if="stageOne" class="surface-panel">
      <div class="panel-heading">
        <div class="agent-head-left">
          <h2>阶段二：RAG 运维智能体风险研判</h2>
          <span v-if="retrievalMode" class="retrieval-tag">
            检索策略：{{ retrievalModeLabel(retrievalMode) }}
          </span>
        </div>
        <div class="agent-head-right">
          <span v-if="riskLevel" class="status-pill" :class="`status-pill--${riskLevel.toLowerCase()}`">
            风险等级：{{ riskLevel }}
          </span>
          <el-button v-if="streaming" type="danger" plain @click="stopStreaming">停止生成</el-button>
          <el-button
            type="primary"
            :loading="streaming"
            @click="startStageTwoStream"
          >
            {{ agentOutput ? '重新生成研判' : '启动 RAG 流式研判' }}
          </el-button>
        </div>
      </div>

      <!-- 知识库检索引用依据条（可点击查看原文切片与 RRF 打分） -->
      <div v-if="citedRefs.length" class="refs-bar">
        <span class="refs-label">命中安全知识库依据（点击查看原文）：</span>
        <button
          v-for="(r, idx) in citedRefs"
          :key="r.chunkId || idx"
          type="button"
          class="ref-chip"
          @click="openRefDetail(r)"
        >
          <span>[{{ idx + 1 }}] {{ r.title }}</span>
          <span class="ref-score tabular-nums">RRF {{ r.score }}</span>
        </button>
      </div>

      <!-- 主研判流式输出 -->
      <div v-if="agentOutput || streaming" class="agent-stream-box">
        <div class="md-prose" v-html="renderSafeMarkdown(agentOutput || '正在检索安全知识库并生成研判结论...')" />
      </div>
      <p v-else class="agent-placeholder">
        核对上方查重报告与设备型号无误后，点击右侧「启动 RAG 流式研判」，系统将自动汇聚三源上下文流式输出风险结论与处置步骤。
      </p>

      <!-- 多轮追问区 -->
      <div v-if="sessionId" class="followup-section">
        <div v-if="followUps.length" class="followup-list">
          <div v-for="(msg, i) in followUps" :key="i" class="followup-msg" :class="`is-${msg.role}`">
            <div class="msg-role">{{ msg.role === 'user' ? '我的追问' : 'OpsGuard 智能体' }}</div>
            <div class="md-prose" v-html="renderSafeMarkdown(msg.content || '...')" />
          </div>
        </div>

        <form class="followup-form" @submit.prevent="handleFollowUp">
          <el-input
            v-model="followUpInput"
            placeholder="基于本次研判继续追问，例如：请给出该型号交换机排查广播风暴的只读 CLI 命令"
            :disabled="streaming"
          />
          <el-button type="primary" native-type="submit" :loading="streaming" :disabled="!followUpInput.trim()">
            发送追问
          </el-button>
        </form>
      </div>
    </section>

    <!-- 历史分析任务回溯抽屉 -->
    <el-drawer v-model="historyVisible" title="历史联合分析任务" size="min(92vw, 460px)">
      <div v-if="recentTasks.length" class="history-list">
        <button
          v-for="t in recentTasks"
          :key="t.taskId"
          type="button"
          class="history-item"
          :class="{ 'is-active': stageOne?.taskId === t.taskId }"
          @click="loadHistoryTask(t.taskId)"
        >
          <div class="history-top">
            <strong>{{ t.title }}</strong>
            <span
              v-if="t.overallRisk"
              class="status-pill"
              :class="`status-pill--${t.overallRisk.toLowerCase()}`"
            >
              {{ t.overallRisk }}
            </span>
          </div>
          <div class="history-meta tabular-nums">
            <span>任务 #{{ t.taskId }}</span>
            <span v-if="t.finalModelCode" class="mono-text">{{ t.finalModelCode }}</span>
            <span v-if="t.maxSimilarity != null">相似度 {{ t.maxSimilarity }}%</span>
            <span>{{ t.createdAt }}</span>
          </div>
        </button>
      </div>
      <el-empty v-else description="暂无历史分析记录" :image-size="64" />
    </el-drawer>

    <!-- 知识库引用切片详情抽屉 -->
    <el-drawer v-model="refDrawerVisible" title="安全知识库命中依据详情" size="min(92vw, 480px)">
      <template v-if="activeRef">
        <dl class="ref-detail-meta">
          <div><dt>切片标题</dt><dd>{{ activeRef.title }}</dd></div>
          <div><dt>知识分类</dt><dd>{{ activeRef.knowledgeType || 'SOP' }}</dd></div>
          <div><dt>关联型号</dt><dd class="mono-text">{{ activeRef.deviceModelTag || '通用安全规范' }}</dd></div>
          <div>
            <dt>检索打分</dt>
            <dd class="tabular-nums">
              RRF={{ activeRef.score }}
              <template v-if="activeRef.bm25Rank"> · 全文排名 #{{ activeRef.bm25Rank }}</template>
              <template v-if="activeRef.vectorRank"> · 向量排名 #{{ activeRef.vectorRank }} (cos={{ activeRef.cosineSim }})</template>
            </dd>
          </div>
        </dl>
        <div class="ref-detail-content">{{ activeRef.content }}</div>
      </template>
    </el-drawer>

    <!-- 一键转风险处置单弹窗 -->
    <el-dialog v-model="ticketDialogVisible" title="一键生成运维风险处置单" width="min(92vw, 540px)">
      <el-form :model="ticketForm" label-position="top">
        <el-form-item label="工单标题">
          <el-input v-model="ticketForm.title" />
        </el-form-item>
        <el-form-item label="风险等级">
          <el-select v-model="ticketForm.riskLevel" style="width: 100%">
            <el-option label="低危 (LOW)" value="LOW" />
            <el-option label="中危 (MEDIUM)" value="MEDIUM" />
            <el-option label="高危 (HIGH)" value="HIGH" />
            <el-option label="严重 (CRITICAL)" value="CRITICAL" />
          </el-select>
        </el-form-item>
        <el-form-item label="风险描述与研判依据">
          <el-input v-model="ticketForm.riskDescription" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ticketDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="ticketSaving" @click="submitRiskTicket">确认创建工单</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  submitAnalysisApi,
  confirmDeviceModelApi,
  listAnalysisTasksApi,
  getAnalysisTaskDetailApi,
  getAgentStatusApi
} from '@/api/analysis'
import { listAssetOptionsApi } from '@/api/asset'
import { getCategoryTreeApi, submitDocAuditApi } from '@/api/doc'
import { createTicketApi } from '@/api/kb'
import { consumeSseStream } from '@/utils/sse'
import { renderSafeMarkdown } from '@/utils/markdown'

const modeOptions = [
  { label: '上传文档文件', value: 'UPLOAD' },
  { label: '在线录入正文', value: 'MANUAL' }
]
const inputMode = ref('MANUAL')

function formatSim(v) {
  return Number(v || 0).toFixed(2)
}

const form = reactive({
  title: '',
  categoryId: 1,
  content: ''
})

const categoryTree = ref([])
const assetOptions = ref([])
const recentTasks = ref([])
const engineStatus = ref({ chatConfigured: false, embeddingConfigured: false, chatModel: '' })

const docFile = ref(null)
const imageFile = ref(null)
const imagePreviewUrl = ref('')

const submitting = ref(false)
const stageOne = ref(null)
const manualModelCode = ref('')
const confirmingModel = ref(false)
const auditSubmitting = ref(false)

const streaming = ref(false)
const sessionId = ref(null)
const riskLevel = ref('')
const riskSummary = ref('')
const retrievalMode = ref('')
const citedRefs = ref([])
const agentOutput = ref('')
const followUps = ref([])
const followUpInput = ref('')

const historyVisible = ref(false)
const refDrawerVisible = ref(false)
const activeRef = ref(null)

const ticketDialogVisible = ref(false)
const ticketSaving = ref(false)
const ticketForm = reactive({
  title: '',
  riskLevel: 'HIGH',
  riskDescription: '',
  aiSuggestion: ''
})

let abortController = null

const visionStatusText = computed(() => {
  const s = stageOne.value?.vision?.status
  const map = {
    SUCCESS: '识别成功',
    LOW_CONFIDENCE: '低置信度 · 需确认',
    CONFIRMED: '已人工确认',
    DEGRADED: '已降级 · 请手动选型'
  }
  return map[s] || s || '-'
})

const visionStatusClass = computed(() => {
  const s = stageOne.value?.vision?.status
  if (s === 'SUCCESS' || s === 'CONFIRMED') return 'status-pill--success'
  if (s === 'LOW_CONFIDENCE' || s === 'DEGRADED') return 'status-pill--warning'
  return 'status-pill--neutral'
})

function retrievalModeLabel(mode) {
  return {
    HYBRID: 'ngram 全文 + 内存向量 RRF 混合检索',
    FULLTEXT_ONLY: 'MySQL ngram 全文 + 关键词 RRF 检索',
    FALLBACK: '同型号知识兜底召回',
    NONE: '通用基线模式'
  }[mode] || mode
}

function fillSampleIncident() {
  form.title = '综合楼 3F 华为 S5735 接入交换机 STP 环路广播风暴巡检记录'
  form.content =
    '巡检发现综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 接入交换机 CPU 利用率持续飙升至 94%，业务终端出现明显丢包与管理口卡顿。执行 display mac-address flapping record 发现 Gig0/0/14 端口存在频繁 MAC 漂移，怀疑办公区私接傻瓜交换机导致二层广播风暴，同时核查发现该设备仍残留 Telnet 服务未关闭。'
}

function handleDocFileChange(uploadFile) {
  docFile.value = uploadFile.raw
  if (!form.title && uploadFile.name) {
    form.title = uploadFile.name.replace(/\.[^.]+$/, '')
  }
}

function handleImageChange(uploadFile) {
  if (imagePreviewUrl.value) URL.revokeObjectURL(imagePreviewUrl.value)
  imageFile.value = uploadFile.raw
  imagePreviewUrl.value = URL.createObjectURL(uploadFile.raw)
}

function handleImageRemove() {
  if (imagePreviewUrl.value) URL.revokeObjectURL(imagePreviewUrl.value)
  imageFile.value = null
  imagePreviewUrl.value = ''
}

function openRefDetail(refItem) {
  activeRef.value = refItem
  refDrawerVisible.value = true
}

async function openHistoryDrawer() {
  historyVisible.value = true
  try {
    recentTasks.value = (await listAnalysisTasksApi(20)) || []
  } catch {
    // 忽略
  }
}

async function loadHistoryTask(taskId) {
  abortController?.abort()
  streaming.value = false
  try {
    const detail = await getAnalysisTaskDetailApi(taskId)
    stageOne.value = {
      taskId: detail.taskId,
      docId: detail.docId,
      title: detail.title,
      wordCount: detail.wordCount,
      plagiarism: detail.plagiarism,
      vision: detail.vision
    }
    manualModelCode.value = detail.vision?.finalModelCode || ''
    const sess = detail.session
    sessionId.value = sess?.id || null
    riskLevel.value = sess?.riskLevel || ''
    riskSummary.value = sess?.riskSummary || ''
    citedRefs.value = safeParseJson(sess?.citedChunksJson)
    retrievalMode.value = citedRefs.value[0]?.retrievalMode || ''
    agentOutput.value = sess?.disposalPlan || ''

    const msgs = detail.messages || []
    // 第一条 ASSISTANT 消息即主研判报告，其余为多轮追问记录
    const rest = msgs.length > 0 && msgs[0].role === 'ASSISTANT' ? msgs.slice(1) : msgs
    followUps.value = rest.map((m) => ({
      role: m.role === 'USER' ? 'user' : 'assistant',
      content: m.content
    }))
    historyVisible.value = false
    ElMessage.success(`已恢复历史分析任务 #${taskId}`)
  } catch {
    ElMessage.error('加载历史任务详情失败')
  }
}

async function handleStartAnalysis() {
  if (!form.title.trim()) {
    ElMessage.warning('请填写文档或巡检标题')
    return
  }
  if (inputMode.value === 'UPLOAD' && !docFile.value) {
    ElMessage.warning('请上传运维文档文件')
    return
  }
  if (inputMode.value === 'MANUAL' && !form.content.trim()) {
    ElMessage.warning('请输入巡检/故障正文内容')
    return
  }

  const fd = new FormData()
  fd.append('title', form.title.trim())
  fd.append('categoryId', String(form.categoryId || 1))
  if (inputMode.value === 'UPLOAD' && docFile.value) {
    fd.append('docFile', docFile.value)
  } else {
    fd.append('content', form.content.trim())
  }
  if (imageFile.value) {
    fd.append('deviceImage', imageFile.value)
  }

  submitting.value = true
  try {
    const data = await submitAnalysisApi(fd)
    stageOne.value = data
    manualModelCode.value = data.vision?.finalModelCode || ''
    sessionId.value = null
    riskLevel.value = ''
    riskSummary.value = ''
    retrievalMode.value = ''
    citedRefs.value = []
    agentOutput.value = ''
    followUps.value = []
    ElMessage.success('阶段一完成：已生成查重报告与设备识别结果')
    loadRecentTasks()

    if (!data.vision?.needManualConfirm) {
      startStageTwoStream()
    }
  } finally {
    submitting.value = false
  }
}

async function handleConfirmModel() {
  if (!manualModelCode.value) {
    ElMessage.warning('请先从下拉列表选择确认后的设备型号')
    return
  }
  confirmingModel.value = true
  try {
    const updatedVision = await confirmDeviceModelApi(stageOne.value.vision.recognitionId, {
      finalModelCode: manualModelCode.value,
      remark: '工作台人工确认设备型号'
    })
    stageOne.value = { ...stageOne.value, vision: updatedVision }
    ElMessage.success('设备型号与台账已更新，可启动阶段二研判')
  } finally {
    confirmingModel.value = false
  }
}

function stopStreaming() {
  abortController?.abort()
  streaming.value = false
}

async function startStageTwoStream() {
  if (!stageOne.value?.taskId || streaming.value) return
  abortController?.abort()
  abortController = new AbortController()

  streaming.value = true
  agentOutput.value = ''
  citedRefs.value = []
  riskLevel.value = ''
  retrievalMode.value = ''

  try {
    await consumeSseStream({
      url: `/api/agent/analyze/stream?taskId=${stageOne.value.taskId}`,
      method: 'GET',
      signal: abortController.signal,
      onMeta(meta) {
        sessionId.value = meta.sessionId
        citedRefs.value = meta.references || []
        retrievalMode.value = meta.retrievalMode || ''
      },
      onDelta(piece) {
        agentOutput.value += piece
      },
      onDone(done) {
        sessionId.value = done.sessionId || sessionId.value
        riskLevel.value = done.riskLevel || 'MEDIUM'
        riskSummary.value = done.riskSummary || ''
        loadRecentTasks()
      },
      onError(msg) {
        ElMessage.error(msg)
      }
    })
  } catch (err) {
    if (err.name !== 'AbortError') {
      ElMessage.error('流式研判连接异常，请稍后重试')
    }
  } finally {
    streaming.value = false
  }
}

async function handleFollowUp() {
  const q = followUpInput.value.trim()
  if (!q || !sessionId.value || streaming.value) return
  followUpInput.value = ''
  followUps.value.push({ role: 'user', content: q })
  const assistantEntry = reactive({ role: 'assistant', content: '' })
  followUps.value.push(assistantEntry)

  abortController?.abort()
  abortController = new AbortController()
  streaming.value = true
  try {
    await consumeSseStream({
      url: '/api/agent/chat/stream',
      method: 'POST',
      body: { sessionId: sessionId.value, question: q },
      signal: abortController.signal,
      onDelta(piece) {
        assistantEntry.content += piece
      },
      onError(msg) {
        ElMessage.error(msg)
      }
    })
  } catch (err) {
    if (err.name !== 'AbortError') {
      ElMessage.error('追问连接中断，请重试')
    }
  } finally {
    streaming.value = false
  }
}

async function handleSubmitAudit() {
  if (!stageOne.value?.docId) return
  auditSubmitting.value = true
  try {
    await submitDocAuditApi(stageOne.value.docId)
    ElMessage.success('文档已提交至运维主管审核中心')
  } finally {
    auditSubmitting.value = false
  }
}

function openTicketDialog() {
  ticketForm.title = `风险处置 · ${stageOne.value?.title || ''}`
  ticketForm.riskLevel = riskLevel.value || 'HIGH'
  ticketForm.riskDescription = riskSummary.value || '智能体联合研判发现运维安全风险，需跟进处置。'
  ticketForm.aiSuggestion = agentOutput.value
  ticketDialogVisible.value = true
}

async function submitRiskTicket() {
  ticketSaving.value = true
  try {
    await createTicketApi({
      title: ticketForm.title,
      sessionId: sessionId.value,
      docId: stageOne.value?.docId,
      assetId: stageOne.value?.vision?.matchedAsset?.id || null,
      riskLevel: ticketForm.riskLevel,
      riskDescription: ticketForm.riskDescription,
      aiSuggestion: ticketForm.aiSuggestion
    })
    ticketDialogVisible.value = false
    ElMessage.success('风险处置单已创建，可前往工单中心查看流转进度')
  } finally {
    ticketSaving.value = false
  }
}

async function loadRecentTasks() {
  try {
    recentTasks.value = (await listAnalysisTasksApi(20)) || []
  } catch {
    recentTasks.value = []
  }
}

function safeParseJson(str) {
  if (!str) return []
  try {
    return JSON.parse(str)
  } catch {
    return []
  }
}

onMounted(async () => {
  try {
    const [cats, assets, status, tasks] = await Promise.all([
      getCategoryTreeApi(),
      listAssetOptionsApi(),
      getAgentStatusApi(),
      listAnalysisTasksApi(20)
    ])
    categoryTree.value = cats || []
    assetOptions.value = assets || []
    if (status) engineStatus.value = status
    recentTasks.value = tasks || []
  } catch {
    // 忽略初始加载错误
  }
})

onBeforeUnmount(() => {
  abortController?.abort()
  if (imagePreviewUrl.value) URL.revokeObjectURL(imagePreviewUrl.value)
})
</script>

<style scoped>
.header-actions,
.agent-head-right,
.agent-head-left,
.footer-btns {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.engine-badge {
  font-size: var(--text-meta);
  padding: 4px 10px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border-subtle);
  background-color: var(--bg-subtle);
  color: var(--text-secondary);
}

.engine-badge.is-live {
  background-color: var(--color-success-soft);
  border-color: #bfe3d4;
  color: var(--color-success);
}

.retrieval-tag {
  font-size: var(--text-meta);
  color: var(--text-muted);
  background-color: var(--bg-subtle);
  padding: 2px 8px;
  border-radius: var(--radius-control);
}

.submit-grid {
  display: grid;
  grid-template-columns: 1.25fr 0.75fr;
  gap: 24px;
}

.submit-col {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.form-row-two {
  display: grid;
  grid-template-columns: 1.3fr 0.7fr;
  gap: 12px;
}

.field-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field-label {
  font-size: var(--text-meta);
  font-weight: 500;
  color: var(--text-secondary);
}

.upload-inner {
  padding: 18px 12px;
  color: var(--text-secondary);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.upload-inner p {
  margin: 0;
  font-size: var(--text-body);
  color: var(--text-primary);
}

.upload-inner span {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.image-preview-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.image-preview {
  max-height: 170px;
  max-width: 100%;
  border-radius: var(--radius-control);
  object-fit: contain;
}

.preview-hint {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.submit-footer {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.submit-hint {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.stage-one-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
}

.metric-row {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
  padding: 12px 16px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
  margin-bottom: 16px;
}

.metric-label {
  display: block;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.metric-val {
  font-size: 18px;
  font-weight: 600;
  color: var(--text-primary);
}

.sub-section-title {
  font-size: var(--text-meta);
  font-weight: 600;
  color: var(--text-secondary);
  margin-bottom: 10px;
}

.matched-list {
  display: flex;
  flex-direction: column;
}

.matched-item {
  padding: 10px 0;
  border-bottom: 1px solid var(--border-subtle);
}

.matched-item:last-child {
  border-bottom: none;
}

.matched-head {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  font-size: var(--text-body);
}

.matched-score {
  font-size: var(--text-meta);
  color: var(--color-primary);
  white-space: nowrap;
}

.matched-summary {
  margin: 4px 0 0;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.confirm-banner {
  padding: 12px 14px;
  background-color: var(--color-warning-soft);
  border: 1px solid #f0d7b0;
  border-radius: var(--radius-control);
  margin-bottom: 16px;
}

.confirm-tip {
  margin: 0 0 10px;
  font-size: var(--text-meta);
  color: var(--color-warning);
  font-weight: 500;
}

.confirm-controls {
  display: flex;
  gap: 10px;
}

.topk-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 18px;
}

.topk-head {
  display: flex;
  justify-content: space-between;
  font-size: var(--text-meta);
  color: var(--text-secondary);
  margin-bottom: 4px;
}

.asset-brief {
  padding-top: 12px;
  border-top: 1px solid var(--border-subtle);
}

.kv-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 16px;
  margin: 0;
}

.kv-grid dt {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.kv-grid dd {
  margin: 2px 0 0;
  font-size: var(--text-body);
  color: var(--text-primary);
}

.kv-full {
  grid-column: 1 / -1;
}

.refs-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
  margin-bottom: 14px;
}

.refs-label {
  font-size: var(--text-meta);
  font-weight: 500;
  color: var(--text-secondary);
}

.ref-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border-strong);
  background-color: var(--bg-surface);
  color: var(--color-primary);
  font-size: var(--text-meta);
  cursor: pointer;
  transition: background-color var(--transition-fast), border-color var(--transition-fast);
}

.ref-chip:hover {
  background-color: var(--color-primary-soft);
  border-color: var(--color-primary);
}

.ref-score {
  color: var(--text-muted);
  font-size: 12px;
}

.agent-stream-box {
  padding: 16px 20px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border-subtle);
  background-color: var(--bg-canvas);
}

.agent-placeholder {
  margin: 0;
  padding: 20px;
  text-align: center;
  color: var(--text-muted);
  background-color: var(--bg-canvas);
  border-radius: var(--radius-control);
}

.followup-section {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--border-subtle);
}

.followup-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 14px;
}

.followup-msg {
  padding: 12px 14px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border-subtle);
}

.followup-msg.is-user {
  background-color: var(--color-primary-soft);
  border-color: #d0dde8;
}

.followup-msg.is-assistant {
  background-color: var(--bg-canvas);
}

.msg-role {
  font-size: var(--text-meta);
  font-weight: 600;
  color: var(--text-muted);
  margin-bottom: 4px;
}

.followup-form {
  display: flex;
  gap: 10px;
}

.history-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.history-item {
  width: 100%;
  text-align: left;
  padding: 12px 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-surface);
  cursor: pointer;
  transition: border-color var(--transition-fast), background-color var(--transition-fast);
}

.history-item:hover {
  border-color: var(--color-primary);
  background-color: var(--bg-subtle);
}

.history-item.is-active {
  border-color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.history-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: var(--text-body);
  color: var(--text-primary);
  margin-bottom: 6px;
}

.history-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.ref-detail-meta {
  display: grid;
  grid-template-columns: 1fr;
  gap: 10px;
  margin: 0 0 16px;
  padding: 12px 14px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
}

.ref-detail-meta dt {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.ref-detail-meta dd {
  margin: 2px 0 0;
  font-size: var(--text-body);
  color: var(--text-primary);
}

.ref-detail-content {
  white-space: pre-wrap;
  line-height: 1.75;
  font-size: var(--text-body);
  color: var(--text-primary);
  padding: 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-canvas);
}

@media (max-width: 1024px) {
  .submit-grid,
  .stage-one-grid,
  .form-row-two {
    grid-template-columns: 1fr;
  }
  .metric-row {
    grid-template-columns: 1fr;
  }
  .followup-form {
    flex-direction: column;
  }
}
</style>
