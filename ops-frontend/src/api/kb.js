import request from '@/utils/request'

/** 同学B：安全知识库切片、风险处置工单、系统基础管理 */
export const pageKbChunksApi = (params) => request.get('/kb/chunks', { params })
export const importKbTextApi = (data) => request.post('/kb/import', data)
export const deleteKbChunkApi = (id) => request.delete(`/kb/chunks/${id}`)

export const pageTicketsApi = (params) => request.get('/tickets', { params })
export const createTicketApi = (data) => request.post('/tickets', data)
export const assignTicketApi = (id, data) => request.put(`/tickets/${id}/assign`, data)
export const handleTicketApi = (id, data) => request.put(`/tickets/${id}/handle`, data)
export const verifyTicketApi = (id, data) => request.put(`/tickets/${id}/verify`, data)

export const listSystemUsersApi = () => request.get('/system/users')
export const listSystemRolesApi = () => request.get('/system/roles')
export const listSystemDictsApi = (dictType) => request.get('/system/dicts', { params: { dictType } })
export const pageOperLogsApi = (params) => request.get('/system/logs', { params })
