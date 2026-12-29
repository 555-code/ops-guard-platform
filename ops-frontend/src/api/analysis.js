import request from '@/utils/request'

/** 阶段一：联合提交文档 + 设备照片，后端并行返回查重与设备识别结果 */
export const submitAnalysisApi = (formData) =>
  request.post('/analysis/submit', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 30000
  })

/** 同学B：查询近期联合分析任务历史与回溯完整快照 */
export const listAnalysisTasksApi = (limit = 20) =>
  request.get('/analysis/tasks', { params: { limit } })

export const getAnalysisTaskDetailApi = (taskId) =>
  request.get(`/analysis/tasks/${taskId}`)

/** 同学A：低置信度或降级时人工修正设备型号 */
export const confirmDeviceModelApi = (recognitionId, data) =>
  request.put(`/vision/recognition/${recognitionId}/confirm`, data)

/** 同学B：智能体运行态、历史会话查询与删除 */
export const getAgentStatusApi = () => request.get('/agent/status')

export const listAgentSessionsApi = (sessionType) =>
  request.get('/agent/sessions', { params: { sessionType } })

export const getSessionMessagesApi = (sessionId) =>
  request.get(`/agent/sessions/${sessionId}/messages`)

export const deleteAgentSessionApi = (sessionId) =>
  request.delete(`/agent/sessions/${sessionId}`)
