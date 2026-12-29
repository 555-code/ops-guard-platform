<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">智能体知识问答</h1>
        <p class="page-subtitle">基于 MySQL ngram 全文与内存向量 RRF 混合检索安全规范库，提供可追溯出处的流式运维问答</p>
      </div>
      <div class="header-actions">
        <el-select
          v-model="selectedModelTag"
          clearable
          filterable
          placeholder="限定设备型号检索（可选）"
          style="width: 240px"
        >
          <el-option
            v-for="asset in assetOptions"
            :key="asset.modelCode"
            :label="`${asset.modelName} (${asset.modelCode})`"
            :value="asset.modelCode"
          />
        </el-select>
        <el-button @click="startNewSession">新建问答会话</el-button>
      </div>
    </div>

    <div class="qa-layout">
      <!-- 左侧历史会话列表 -->
      <aside class="surface-panel session-pane" aria-label="历史会话">
        <div class="pane-title">历史问答 ({{ sessions.length }})</div>
        <div v-if="sessions.length" class="session-list">
          <div
            v-for="s in sessions"
            :key="s.id"
            class="session-row"
            :class="{ 'is-active': activeSessionId === s.id }"
          >
            <button
              type="button"
              class="session-item"
              @click="selectSession(s.id)"
            >
              <span class="session-name">{{ s.sessionTitle }}</span>
            </button>
            <button
              type="button"
              class="session-del-btn"
              :aria-label="`删除会话 ${s.sessionTitle}`"
              @click.stop="handleDeleteSession(s)"
            >
              ×
            </button>
          </div>
        </div>
        <p v-else class="empty-hint">暂无历史问答，直接在右侧输入问题即可开始。</p>
      </aside>

      <!-- 右侧对话流 -->
      <section class="surface-panel chat-pane">
        <div ref="messagesContainer" class="chat-messages">
          <div v-if="!messages.length" class="welcome-box">
            <h2>OpsGuard 网络安全与运维知识助手</h2>
            <p>可定向检索设备型号漏洞加固、故障应急 SOP、等保 2.0 合规基线与历史复盘案例。</p>
            <div class="preset-grid">
              <button
                v-for="item in presetQuestions"
                :key="item.text"
                type="button"
                class="preset-btn"
                @click="askPreset(item)"
              >
                <span class="preset-tag">{{ item.tag }}</span>
                <span>{{ item.text }}</span>
              </button>
            </div>
          </div>

          <div
            v-for="(m, idx) in messages"
            :key="idx"
            class="chat-bubble"
            :class="m.role === 'USER' ? 'is-user' : 'is-assistant'"
          >
            <div class="bubble-meta">{{ m.role === 'USER' ? '我' : 'OpsGuard 智能体' }}</div>
            <div class="md-prose" v-html="renderSafeMarkdown(m.content || '正在检索知识库并组织回答...')" />
            <div v-if="m.refs?.length" class="bubble-refs">
              <span class="refs-prefix">命中依据：</span>
              <button
                v-for="(r, rIdx) in m.refs"
                :key="r.chunkId || rIdx"
                type="button"
                class="ref-link-btn"
                @click="openRefDrawer(r)"
              >
                [{{ rIdx + 1 }}] {{ r.title }}
              </button>
            </div>
          </div>
        </div>

        <form class="chat-input-bar" @submit.prevent="sendQuestion">
          <el-input
            v-model="question"
            placeholder="输入运维或网络安全问题，按回车发送..."
            :disabled="streaming"
          />
          <el-button v-if="streaming" type="danger" plain @click="stopStream">停止</el-button>
          <el-button type="primary" native-type="submit" :loading="streaming" :disabled="!question.trim()">
            发送
          </el-button>
        </form>
      </section>
    </div>

    <el-drawer v-model="refDrawerVisible" title="引用知识切片详情" size="min(92vw, 460px)">
      <template v-if="activeRef">
        <dl class="ref-meta">
          <div><dt>切片标题</dt><dd>{{ activeRef.title }}</dd></div>
          <div><dt>知识类型</dt><dd>{{ activeRef.knowledgeType || 'SOP' }}</dd></div>
          <div><dt>设备型号标签</dt><dd class="mono-text">{{ activeRef.deviceModelTag || '通用规范' }}</dd></div>
          <div><dt>RRF 融合得分</dt><dd class="tabular-nums">{{ activeRef.score }}</dd></div>
        </dl>
        <div class="ref-body">{{ activeRef.content }}</div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listAgentSessionsApi, getSessionMessagesApi, deleteAgentSessionApi } from '@/api/analysis'
import { listAssetOptionsApi } from '@/api/asset'
import { consumeSseStream } from '@/utils/sse'
import { renderSafeMarkdown } from '@/utils/markdown'

const presetQuestions = [
  { tag: 'HW-S5735-L24T4S', text: '华为 S5735 交换机发生 STP 环路广播风暴如何紧急排查与止损？' },
  { tag: 'CISCO-ISR4331', text: '思科 ISR 4331 IOS-XE Web UI 漏洞 CVE-2023-20198 如何应急加固？' },
  { tag: 'HW-USG6555E', text: '华为 USG6555E 防火墙会话表打满或遭受 SYN Flood 时怎么处置？' },
  { tag: '等保 2.0', text: '等保 2.0 三级对网络设备 SSH、口令复杂度与审计日志有哪些基线要求？' }
]

const assetOptions = ref([])
const selectedModelTag = ref('')
const sessions = ref([])
const activeSessionId = ref(null)
const messages = ref([])
const question = ref('')
const streaming = ref(false)
const messagesContainer = ref(null)

const refDrawerVisible = ref(false)
const activeRef = ref(null)
let abortController = null

function openRefDrawer(refItem) {
  activeRef.value = refItem
  refDrawerVisible.value = true
}

function scrollToBottom() {
  nextTick(() => {
    const el = messagesContainer.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

async function loadSessions() {
  try {
    sessions.value = (await listAgentSessionsApi('KB_QA')) || []
  } catch {
    sessions.value = []
  }
}

async function selectSession(id) {
  abortController?.abort()
  streaming.value = false
  activeSessionId.value = id
  const list = await getSessionMessagesApi(id)
  messages.value = (list || []).map((item) => ({
    role: item.role,
    content: item.content,
    refs: safeParseRefs(item.citedChunksJson)
  }))
  scrollToBottom()
}

function startNewSession() {
  abortController?.abort()
  streaming.value = false
  activeSessionId.value = null
  messages.value = []
}

async function handleDeleteSession(sess) {
  await ElMessageBox.confirm(`确认删除会话「${sess.sessionTitle}」及其全部记录吗？`, '删除确认', { type: 'warning' })
  await deleteAgentSessionApi(sess.id)
  if (activeSessionId.value === sess.id) {
    startNewSession()
  }
  ElMessage.success('会话已删除')
  loadSessions()
}

function askPreset(item) {
  if (item.tag && item.tag.includes('-')) {
    selectedModelTag.value = item.tag
  } else {
    selectedModelTag.value = ''
  }
  question.value = item.text
  sendQuestion()
}

function stopStream() {
  abortController?.abort()
  streaming.value = false
}

async function sendQuestion() {
  const text = question.value.trim()
  if (!text || streaming.value) return
  question.value = ''

  messages.value.push({ role: 'USER', content: text })
  const reply = reactive({ role: 'ASSISTANT', content: '', refs: [] })
  messages.value.push(reply)
  scrollToBottom()

  abortController?.abort()
  abortController = new AbortController()
  streaming.value = true
  try {
    await consumeSseStream({
      url: '/api/agent/chat/stream',
      method: 'POST',
      body: {
        sessionId: activeSessionId.value,
        deviceModelTag: selectedModelTag.value || null,
        question: text
      },
      signal: abortController.signal,
      onMeta(meta) {
        if (!activeSessionId.value && meta.sessionId) {
          activeSessionId.value = meta.sessionId
          loadSessions()
        }
        reply.refs = meta.references || []
      },
      onDelta(piece) {
        reply.content += piece
        scrollToBottom()
      },
      onError(err) {
        ElMessage.error(err)
      }
    })
  } catch (err) {
    if (err.name !== 'AbortError') {
      ElMessage.error('问答流连接中断，请重试')
    }
  } finally {
    streaming.value = false
  }
}

function safeParseRefs(json) {
  if (!json) return []
  try {
    return JSON.parse(json)
  } catch {
    return []
  }
}

onMounted(async () => {
  await loadSessions()
  try {
    assetOptions.value = (await listAssetOptionsApi()) || []
  } catch {
    assetOptions.value = []
  }
})

onBeforeUnmount(() => {
  abortController?.abort()
})
</script>

<style scoped>
.header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.qa-layout {
  display: grid;
  grid-template-columns: 268px minmax(0, 1fr);
  gap: 20px;
  min-height: calc(100vh - 200px);
}

.session-pane {
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.pane-title {
  font-size: var(--text-meta);
  font-weight: 600;
  color: var(--text-muted);
  padding-bottom: 8px;
  border-bottom: 1px solid var(--border-subtle);
}

.session-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.session-row {
  display: flex;
  align-items: center;
  border-radius: var(--radius-control);
  transition: background-color var(--transition-fast);
}

.session-row:hover {
  background-color: var(--bg-subtle);
}

.session-row.is-active {
  background-color: var(--color-primary-soft);
}

.session-item {
  flex: 1;
  min-width: 0;
  text-align: left;
  border: none;
  background: transparent;
  padding: 8px 10px;
  color: var(--text-secondary);
  font-size: var(--text-body);
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.session-row.is-active .session-item {
  color: var(--color-primary);
  font-weight: 500;
}

.session-del-btn {
  flex-shrink: 0;
  border: none;
  background: transparent;
  color: var(--text-muted);
  width: 28px;
  height: 28px;
  border-radius: var(--radius-control);
  cursor: pointer;
  opacity: 0.6;
  transition: opacity var(--transition-fast), color var(--transition-fast);
}

.session-del-btn:hover {
  opacity: 1;
  color: var(--color-danger);
}

.empty-hint {
  margin: 0;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.chat-pane {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 16px;
}

.chat-messages {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 14px;
  overflow-y: auto;
  max-height: 62vh;
  padding-right: 4px;
}

.welcome-box {
  padding: 28px 20px;
  text-align: center;
  color: var(--text-muted);
}

.welcome-box h2 {
  margin: 0 0 8px;
  font-size: 18px;
  color: var(--text-primary);
}

.welcome-box p {
  margin: 0 0 20px;
  font-size: var(--text-body);
}

.preset-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  text-align: left;
  max-width: 720px;
  margin: 0 auto;
}

.preset-btn {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-canvas);
  color: var(--text-primary);
  font-size: var(--text-meta);
  line-height: 1.5;
  cursor: pointer;
  transition: border-color var(--transition-fast), background-color var(--transition-fast);
}

.preset-btn:hover {
  border-color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.preset-tag {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--color-primary);
  font-weight: 600;
}

.chat-bubble {
  padding: 14px 16px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border-subtle);
}

.chat-bubble.is-user {
  background-color: var(--color-primary-soft);
  border-color: #d0dde8;
}

.chat-bubble.is-assistant {
  background-color: var(--bg-canvas);
}

.bubble-meta {
  font-size: var(--text-meta);
  font-weight: 600;
  color: var(--text-muted);
  margin-bottom: 4px;
}

.bubble-refs {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid var(--border-subtle);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.refs-prefix {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.ref-link-btn {
  border: 1px solid var(--border-subtle);
  background-color: var(--bg-surface);
  color: var(--color-primary);
  font-size: 12px;
  padding: 2px 8px;
  border-radius: var(--radius-control);
  cursor: pointer;
  transition: border-color var(--transition-fast), background-color var(--transition-fast);
}

.ref-link-btn:hover {
  border-color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.chat-input-bar {
  display: flex;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px solid var(--border-subtle);
}

.ref-meta {
  display: grid;
  gap: 10px;
  margin: 0 0 14px;
  padding: 12px 14px;
  background-color: var(--bg-subtle);
  border-radius: var(--radius-control);
}

.ref-meta dt {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.ref-meta dd {
  margin: 2px 0 0;
  color: var(--text-primary);
}

.ref-body {
  white-space: pre-wrap;
  line-height: 1.75;
  padding: 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-control);
  background-color: var(--bg-canvas);
}

@media (max-width: 900px) {
  .qa-layout,
  .preset-grid {
    grid-template-columns: 1fr;
  }
}
</style>
