<template>
  <main class="login-page">
    <section class="login-container">
      <div class="login-intro">
        <div class="intro-brand">
          <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
            <path
              d="M12 2.5L4.5 5.8v5.7c0 4.8 3.2 9.1 7.5 10.5 4.3-1.4 7.5-5.7 7.5-10.5V5.8L12 2.5z"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linejoin="round"
            />
            <path
              d="M8.8 12.1l2.2 2.2 4.3-4.6"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
          </svg>
          <span>OpsGuard</span>
        </div>

        <h1 class="intro-title">运维智能体查重与风险检索平台</h1>
        <p class="intro-desc">
          面向企业网络与安全运维团队，统一串联运维文档查重、设备细粒度型号识别与安全知识库风险研判。
        </p>

        <ul class="capability-list">
          <li>
            <strong>SimHash + LSH 文本查重</strong>
            <span>秒级召回历史相似故障报告并计算海明距离</span>
          </li>
          <li>
            <strong>细粒度设备图像识别</strong>
            <span>识别交换机、路由器与防火墙型号并联动设备台账</span>
          </li>
          <li>
            <strong>RAG 运维智能体研判</strong>
            <span>混合检索内部安全规范，流式输出处置步骤并转工单闭环</span>
          </li>
        </ul>
      </div>

      <div class="login-card">
        <h2 class="card-title">账号登录</h2>
        <p class="card-subtitle">请选择对应角色账号进入运维工作台</p>

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          label-position="top"
          @submit.prevent="handleSubmit"
        >
          <el-form-item label="登录账号" prop="username">
            <el-input
              v-model="form.username"
              placeholder="输入账号，如 eng01 / lead01 / admin"
              autocomplete="username"
              size="large"
            />
          </el-form-item>

          <el-form-item label="登录密码" prop="password">
            <el-input
              v-model="form.password"
              type="password"
              show-password
              placeholder="输入登录密码"
              autocomplete="current-password"
              size="large"
              @keyup.enter="handleSubmit"
            />
          </el-form-item>

          <el-button
            type="primary"
            size="large"
            class="submit-btn"
            :loading="loading"
            native-type="submit"
          >
            登录系统
          </el-button>
        </el-form>

        <div class="quick-accounts">
          <span class="quick-label">快捷填入演示账号：</span>
          <div class="quick-links">
            <button type="button" class="account-btn" @click="fillAccount('eng01')">运维工程师 (eng01)</button>
            <button type="button" class="account-btn" @click="fillAccount('lead01')">运维主管 (lead01)</button>
            <button type="button" class="account-btn" @click="fillAccount('admin')">系统管理员 (admin)</button>
          </div>
          <p class="pwd-hint">本地默认演示口令可在后端 application.yml 中配置。</p>
        </div>
      </div>
    </section>
  </main>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const authStore = useAuthStore()
const formRef = ref(null)
const loading = ref(false)

const form = reactive({
  username: 'eng01',
  password: ''
})

const rules = {
  username: [{ required: true, message: '请输入登录账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }]
}

function fillAccount(username) {
  form.username = username
}

async function handleSubmit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    await authStore.login({ username: form.username.trim(), password: form.password })
    ElMessage.success('登录成功')
    router.push('/dashboard')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  background-color: var(--bg-canvas);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.login-container {
  width: 100%;
  max-width: 920px;
  display: grid;
  grid-template-columns: 1.1fr 0.9fr;
  gap: 48px;
  align-items: center;
}

.intro-brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--color-primary);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: -0.02em;
  margin-bottom: 18px;
}

.intro-title {
  margin: 0;
  font-size: 28px;
  font-weight: 600;
  letter-spacing: -0.03em;
  line-height: 1.25;
  color: var(--text-primary);
}

.intro-desc {
  margin: 14px 0 28px;
  font-size: var(--text-body);
  color: var(--text-secondary);
  max-width: 46ch;
}

.capability-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
  border-top: 1px solid var(--border-subtle);
  padding-top: 22px;
}

.capability-list li {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.capability-list strong {
  font-size: var(--text-body);
  font-weight: 600;
  color: var(--text-primary);
}

.capability-list span {
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.login-card {
  background-color: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-panel);
  box-shadow: var(--shadow-subtle);
  padding: 32px;
}

.card-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--text-primary);
}

.card-subtitle {
  margin: 4px 0 24px;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

.submit-btn {
  width: 100%;
  margin-top: 6px;
}

.quick-accounts {
  margin-top: 22px;
  padding-top: 16px;
  border-top: 1px solid var(--border-subtle);
}

.quick-label {
  display: block;
  font-size: var(--text-meta);
  color: var(--text-muted);
  margin-bottom: 8px;
}

.quick-links {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.account-btn {
  border: 1px solid var(--border-subtle);
  background-color: var(--bg-subtle);
  color: var(--text-secondary);
  border-radius: var(--radius-control);
  padding: 4px 10px;
  font-size: var(--text-meta);
  cursor: pointer;
  transition: border-color var(--transition-fast), color var(--transition-fast), background-color var(--transition-fast);
}

.account-btn:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
  background-color: var(--color-primary-soft);
}

.pwd-hint {
  margin: 10px 0 0;
  font-size: var(--text-meta);
  color: var(--text-muted);
}

@media (max-width: 820px) {
  .login-container {
    grid-template-columns: 1fr;
    gap: 28px;
    max-width: 440px;
  }
}
</style>
