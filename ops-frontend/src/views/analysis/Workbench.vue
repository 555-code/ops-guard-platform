<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">智能分析工作台</h1>
        <p class="page-subtitle">上传运维文档与设备照片，分阶段执行 SimHash 查重、细粒度设备识别与 RAG 风险研判</p>
      </div>
      <div class="header-actions" v-if="stageOne">
        <el-button @click="handleSubmitAudit" :loading="auditSubmitting">提交主管审核</el-button>
        <el-button type="primary" :disabled="!sessionId" @click="openTicketDialog">一键转风险处置单</el-button>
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
        <el-button type="primary" :loading="submitting" @click="handleStartAnalysis">
          开始阶段一查重与识图
        </el-button>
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
            <strong class="metric-val tabular-nums">{{ stageOne.plagiarism?.maxSimilarity ?? 0 }}%</strong>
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

        <div class="sub-section-title">Top-K 相似历史文档（LSH 分桶召回）</div>
        <div v-if="stageOne.plagiarism?.matchedDocs?.length" class="matched-list">
          <div
            v-for="item in stageOne.plagiarism.matchedDocs"
            :key="item.docId"
            class="matched-item"
          >
            <div class="matched-head">
              <strong>{{ item.title }}</strong>
              <span class="tabular-nums matched-score">相似度 {{ item.similarity }}% · 距离 {{ item.hammingDistance }}</span>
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
          <!-- 低置信度 / 离线降级人工修正条 -->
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

          <!-- Top-3 置信度条 -->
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

          <!-- 关联台账信息 -->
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
        <div>
          <h2>阶段二：RAG 运维智能体风险研判</h2>
        </div>
        <div class="agent-head-right">
          <span v-if="riskLevel" class="status-pill" :class="`status-pill--${riskLevel.toLowerCase()}`">
            风险等级：{{ riskLevel }}
          </span>
          <el-button
            type="primary"
            :loading="streaming"
            @click="startStageTwoStream"
          >
            {{ agentOutput ? '重新生成研判' : '启动 RAG 流式研判' }}
          </el-button>
        </div>
      </div>

      <!-- 知识库检索引用依据条 -->
      <div v-if="citedRefs.length" class="refs-bar">
        <span class="refs-label">命中安全知识库依据：</span>
        <span v-for="r in citedRefs" :key="r.chunkId" class="ref-item">
          {{ r.title }} ({{ r.score }})
        </span>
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
            <div class="md-prose" v-html="renderSafeMarkdown(msg.content)" />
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

    <!-- 一键转风险处置单弹窗 -->
    <el-dialog v-model="ticketDialogVisible" title="一键生成运维风险处置单" width="540px">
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
import { submitAnalysisApi, confirmDeviceModelApi } from '@/api/analysis'
import { listAssetOptionsApi } from '@/api/asset'
import { getCategoryTreeApi, submitDocAuditApi } from '@/api/doc'
import { createTicketApi } from '@/api/kb'
import { consumeSseStream } from '@/utils/sse'
import { renderSafeMarkdown } from '@/utils/markdown'

const modeOptions = [
  { label: '上传文档文件', value: 'UPLOAD' },
  { label: '在线录入正文', value: 'MANUAL' }
]
const inputMode = ref('UPLOAD')

const form = reactive({
  title: '',
  categoryId: 1,
  content: ''
})

const categoryTree = ref([])
const assetOptions = ref([])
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
const citedRefs = ref([])
const agentOutput = ref('')
const followUps = ref([])
const followUpInput = ref('')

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
    citedRefs.value = []
    agentOutput.value = ''
    followUps.value = []
    ElMessage.success('阶段一完成：已生成查重报告与设备识别结果')

    // 若置信度正常或无需人工修正，自动紧接着启动阶段二流式研判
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

async function startStageTwoStream() {
  if (!stageOne.value?.taskId) return
  abortController?.abort()
  abortController = new AbortController()

  streaming.value = true
  agentOutput.value = ''
  citedRefs.value = []
  riskLevel.value = ''

  try {
    await consumeSseStream({
      url: `/api/agent/analyze/stream?taskId=${stageOne.value.taskId}`,
      method: 'GET',
      signal: abortController.signal,
      onMeta(meta) {
        sessionId.value = meta.sessionId
        citedRefs.value = meta.references || []
      },
      onDelta(piece) {
        agentOutput.value += piece
      },
      onDone(done) {
        sessionId.value = done.sessionId || sessionId.value
        riskLevel.value = done.riskLevel || 'MEDIUM'
        riskSummary.value = done.riskSummary || ''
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

  streaming.value = true
  try {
    await consumeSseStream({
      url: '/api/agent/chat/stream',
      method: 'POST',
      body: { sessionId: sessionId.value, question: q },
      onDelta(piece) {
        assistantEntry.content += piece
      },
      onError(msg) {
        ElMessage.error(msg)
      }
    })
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

onMounted(async () => {
  try {
    const [cats, assets] = await Promise.all([getCategoryTreeApi(), listAssetOptionsApi()])
    categoryTree.value = cats || []
    assetOptions.value = assets || []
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
.agent-head-right {
  display: flex;
  align-items: center;
  gap: 10px;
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
  padding-top: 14px;
  border-top: 1px solid var(--border-subtle);
}

.kv-grid {
  margin: 0;
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 10px 16px;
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
  padding: 10px 14px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
  margin-bottom: 16px;
  font-size: var(--text-meta);
}

.refs-label {
  color: var(--text-muted);
  font-weight: 500;
}

.ref-item {
  color: var(--color-primary);
  background-color: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  padding: 2px 8px;
  border-radius: 4px;
}

.agent-stream-box {
  padding: 16px 20px;
  background-color: var(--bg-canvas);
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
}

.agent-placeholder {
  margin: 0;
  font-size: var(--text-body);
  color: var(--text-muted);
}

.followup-section {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.followup-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.followup-msg {
  padding: 12px 16px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border-subtle);
}

.followup-msg.is-user {
  background-color: var(--color-primary-soft);
  border-color: #d0dde8;
}

.followup-msg.is-assistant {
  background-color: var(--bg-surface);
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

@media (max-width: 1080px) {
  .submit-grid,
  .stage-one-grid,
  .form-row-two {
    grid-template-columns: 1fr;
  }
}
</style>
