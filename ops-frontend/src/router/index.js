import { createRouter, createWebHistory } from 'vue-router'
import { TOKEN_KEY } from '@/utils/request'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/LoginView.vue'),
    meta: { title: '登录', public: true }
  },
  {
    path: '/',
    component: () => import('@/layout/MainLayout.vue'),
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/dashboard/Index.vue'),
        meta: { title: '运维态势大屏' }
      },
      {
        path: 'analysis',
        name: 'AnalysisWorkbench',
        component: () => import('@/views/analysis/Workbench.vue'),
        meta: { title: '智能分析工作台' }
      },
      {
        path: 'doc/list',
        name: 'DocList',
        component: () => import('@/views/doc/DocList.vue'),
        meta: { title: '文档与目录管理', group: '运维文档中心' }
      },
      {
        path: 'doc/plagiarism',
        name: 'PlagiarismList',
        component: () => import('@/views/doc/PlagiarismList.vue'),
        meta: { title: '查重报告记录', group: '运维文档中心' }
      },
      {
        path: 'doc/audit',
        name: 'AuditCenter',
        component: () => import('@/views/doc/AuditCenter.vue'),
        meta: { title: '文档审核中心', group: '运维文档中心' }
      },
      {
        path: 'asset',
        name: 'AssetList',
        component: () => import('@/views/asset/AssetList.vue'),
        meta: { title: '运维设备台账' }
      },
      {
        path: 'kb/qa',
        name: 'RagChat',
        component: () => import('@/views/kb/RagChat.vue'),
        meta: { title: '智能体知识问答', group: '安全知识库' }
      },
      {
        path: 'kb/chunks',
        name: 'ChunkManage',
        component: () => import('@/views/kb/ChunkManage.vue'),
        meta: { title: '知识切片管理', group: '安全知识库' }
      },
      {
        path: 'ticket',
        name: 'TicketList',
        component: () => import('@/views/ticket/TicketList.vue'),
        meta: { title: '风险处置工单' }
      },
      {
        path: 'system/user',
        name: 'SystemUser',
        component: () => import('@/views/system/SystemHub.vue'),
        meta: { title: '用户管理', group: '系统管理', tab: 'users' }
      },
      {
        path: 'system/role',
        name: 'SystemRole',
        component: () => import('@/views/system/SystemHub.vue'),
        meta: { title: '角色与菜单', group: '系统管理', tab: 'roles' }
      },
      {
        path: 'system/dict',
        name: 'SystemDict',
        component: () => import('@/views/system/SystemHub.vue'),
        meta: { title: '数据字典', group: '系统管理', tab: 'dicts' }
      },
      {
        path: 'system/log',
        name: 'SystemLog',
        component: () => import('@/views/system/SystemHub.vue'),
        meta: { title: '操作审计日志', group: '系统管理', tab: 'logs' }
      }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  const hasToken = Boolean(localStorage.getItem(TOKEN_KEY))
  if (!to.meta.public && !hasToken) {
    return { path: '/login' }
  }
  if (to.path === '/login' && hasToken) {
    return { path: '/dashboard' }
  }
  document.title = to.meta.title ? `${to.meta.title} · OpsGuard` : 'OpsGuard'
  return true
})

export default router
