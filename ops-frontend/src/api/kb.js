import request from '@/utils/request'

/** 同学B：安全知识库切片管理与混合检索测试 */
export const pageKbChunksApi = (params) => request.get('/kb/chunks', { params })
export const getKbStatsApi = () => request.get('/kb/stats')
export const searchKbTestApi = (params) => request.get('/kb/search-test', { params })
export const importKbTextApi = (data) => request.post('/kb/import', data)
export const importKbFileApi = (formData) =>
  request.post('/kb/import-file', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 30000
  })
export const updateKbChunkApi = (id, data) => request.put(`/kb/chunks/${id}`, data)
export const reindexKbApi = (forceAll = false) => request.post('/kb/reindex', null, { params: { forceAll } })
export const deleteKbChunkApi = (id) => request.delete(`/kb/chunks/${id}`)

/** 同学B：风险处置工单闭环 */
export const getTicketStatsApi = () => request.get('/tickets/stats')
export const pageTicketsApi = (params) => request.get('/tickets', { params })
export const getTicketDetailApi = (id) => request.get(`/tickets/${id}`)
export const createTicketApi = (data) => request.post('/tickets', data)
export const assignTicketApi = (id, data) => request.put(`/tickets/${id}/assign`, data)
export const handleTicketApi = (id, data) => request.put(`/tickets/${id}/handle`, data)
export const verifyTicketApi = (id, data) => request.put(`/tickets/${id}/verify`, data)

/** 同学B：RBAC 系统管理（用户 / 角色菜单 / 数据字典 / AOP 审计日志） */
export const listSystemUsersApi = (params) => request.get('/system/users', { params })
export const createSystemUserApi = (data) => request.post('/system/users', data)
export const updateSystemUserApi = (id, data) => request.put(`/system/users/${id}`, data)
export const resetSystemUserPasswordApi = (id, data) => request.put(`/system/users/${id}/reset-password`, data)

export const listSystemRolesApi = () => request.get('/system/roles')
export const updateRoleMenusApi = (id, data) => request.put(`/system/roles/${id}/menus`, data)
export const listSystemMenusApi = (tree = true) => request.get('/system/menus', { params: { tree } })

export const listSystemDictsApi = (params) => request.get('/system/dicts', { params })
export const createSystemDictApi = (data) => request.post('/system/dicts', data)
export const updateSystemDictApi = (id, data) => request.put(`/system/dicts/${id}`, data)
export const deleteSystemDictApi = (id) => request.delete(`/system/dicts/${id}`)

export const pageOperLogsApi = (params) => request.get('/system/logs', { params })
