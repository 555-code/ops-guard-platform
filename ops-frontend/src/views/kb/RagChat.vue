<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">智能体知识问答</h1>
        <p class="page-subtitle">基于 MySQL 全文与语义向量混合检索安全规范库，提供带出处的流式运维问答</p>
      </div>
      <el-button @click="startNewSession">新建问答会话</el-button>
    </div>

    <div class="qa-layout">
      <!-- 左侧历史会话列表 -->
      <aside class="surface-panel session-pane" aria-label="历史会话">
        <div class="pane-title">历史问答</div>
        <div v-if="sessions.length" class="session-list">
          <button
            v-for="s in sessions"
            :key="s.id"
            type="button"
            class="session-item"
            :class="{ 'is-active': activeSessionId === s.id }"
            @click="selectSession(s.id)"
          >
            <span class="session-name">{{ s.sessionTitle }}</span>
          </button>
        </div>
        <p v-else class="empty-hint">暂无历史问答，直接在右侧输入问题即可开始。</p>
      </aside>

      <!-- 右侧对话流 -->
      <section class="surface-panel chat-pane">
        <div class="chat-messages">
          <div v-if="!messages.length" class="welcome-box">
            <h2>OpsGuard 运维安全知识助手</h2>
            <p>你可以直接询问设备加固基线、历史故障应急 SOP、防火墙策略排查方法等问题。</p>
          </div>

          <div
            v-for="(m, idx) in messages"
            :key="idx"
            class="chat-bubble"
            :class="m.role === 'USER' ? 'is-user' : 'is-assistant'"
          >
            <div class="bubble-meta">{{ m.role === 'USER' ? '我' : 'OpsGuard 智能体' }}</div>
            <div class="md-prose" v-html="renderSafeMarkdown(m.content || '...')" />
            <div v-if="m.refs?.length" class="bubble-refs">
              参考依据：{{ m.refs.map((r) => r.title).join('；') }}
            </div>
          </div>
        </div>

        <form class="chat-input-bar" @submit.prevent="sendQuestion">
          <el-input
            v-model="question"
            placeholder="输入运维或网络安全问题，按回车发送..."
            :disabled="streaming"
          />
          <el-button type="primary" native-type="submit" :loading="streaming" :disabled="!question.trim()">
            发送
          </el-button>
        </form>
      </section>
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listAgentSessionsApi, getSessionMessagesApi } from '@/api/analysis'
import { consumeSseStream } from '@/utils/sse'
import { renderSafeMarkdown } from '@/utils/markdown'

const sessions = ref([])
const activeSessionId = ref(null)
const messages = ref([])
const question = ref('')
const streaming = ref(false)

async function loadSessions() {
  try {
    sessions.value = (await listAgentSessionsApi('KB_QA')) || []
  } catch {
    sessions.value = []
  }
}

async function selectSession(id) {
  activeSessionId.value = id
  const list = await getSessionMessagesApi(id)
  messages.value = (list || []).map((item) => ({
    role: item.role,
    content: item.content,
    refs: safeParseRefs(item.citedChunksJson)
  }))
}

function startNewSession() {
  activeSessionId.value = null
  messages.value = []
}

async function sendQuestion() {
  const text = question.value.trim()
  if (!text || streaming.value) return
  question.value = ''

  messages.value.push({ role: 'USER', content: text })
  const reply = reactive({ role: 'ASSISTANT', content: '', refs: [] })
  messages.value.push(reply)

  streaming.value = true
  try {
    await consumeSseStream({
      url: '/api/agent/chat/stream',
      method: 'POST',
      body: { sessionId: activeSessionId.value, question: text },
      onMeta(meta) {
        if (!activeSessionId.value && meta.sessionId) {
          activeSessionId.value = meta.sessionId
          loadSessions()
        }
        reply.refs = meta.references || []
      },
      onDelta(piece) {
        reply.content += piece
      },
      onError(err) {
        ElMessage.error(err)
      }
    })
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

onMounted(loadSessions)
</script>

<style scoped>
.qa-layout {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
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

.session-item {
  width: 100%;
  text-align: left;
  border: none;
  background: transparent;
  padding: 8px 10px;
  border-radius: var(--radius-control);
  color: var(--text-secondary);
  font-size: var(--text-body);
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  transition: background-color var(--transition-fast), color var(--transition-fast);
}

.session-item:hover {
  background-color: var(--bg-subtle);
  color: var(--text-primary);
}

.session-item.is-active {
  background-color: var(--color-primary-soft);
  color: var(--color-primary);
  font-weight: 500;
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
  padding: 36px 24px;
  text-align: center;
  color: var(--text-muted);
}

.welcome-box h2 {
  margin: 0 0 8px;
  font-size: 18px;
  color: var(--text-primary);
}

.welcome-box p {
  margin: 0;
  font-size: var(--text-body);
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
  font-size: var(--text-meta);
  color: var(--color-primary);
}

.chat-input-bar {
  display: flex;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px solid var(--border-subtle);
}

@media (max-width: 900px) {
  .qa-layout {
    grid-template-columns: 1fr;
  }
}
</style>
