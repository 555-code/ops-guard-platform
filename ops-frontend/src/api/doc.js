import request from '@/utils/request'

/** 同学C：树形文档目录、文档解析、审核与查重报告 */
export const getCategoryTreeApi = () => request.get('/doc/categories/tree')
export const createCategoryApi = (data) => request.post('/doc/categories', data)
export const pageDocsApi = (params) => request.get('/docs', { params })
export const getDocDetailApi = (id) => request.get(`/docs/${id}`)
export const previewParseDocApi = (file) => {
  const fd = new FormData()
  fd.append('file', file)
  return request.post('/docs/parse', fd, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}
export const submitDocAuditApi = (id) => request.put(`/docs/${id}/submit-audit`)
export const auditDocApi = (id, data) => request.put(`/docs/${id}/audit`, data)

export const pagePlagiarismRecordsApi = (params) => request.get('/plagiarism/records', { params })
export const getPlagiarismDetailApi = (id) => request.get(`/plagiarism/records/${id}`)
export const exportPlagiarismExcelApi = () =>
  request.get('/plagiarism/export', { responseType: 'blob' })
