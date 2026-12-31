import request from '@/utils/request'

/** 同学C：树形文档目录、文档增删改查、解析预览、审核与查重报告 */
export const getCategoryTreeApi = () => request.get('/doc/categories/tree')
export const createCategoryApi = (data) => request.post('/doc/categories', data)
export const updateCategoryApi = (id, data) => request.put(`/doc/categories/${id}`, data)
export const deleteCategoryApi = (id) => request.delete(`/doc/categories/${id}`)

export const pageDocsApi = (params) => request.get('/docs', { params })
export const getDocDetailApi = (id) => request.get(`/docs/${id}`)
export const createDocApi = (formData) =>
  request.post('/docs', formData, { headers: { 'Content-Type': 'multipart/form-data' } })
export const updateDocApi = (id, formData) =>
  request.put(`/docs/${id}`, formData, { headers: { 'Content-Type': 'multipart/form-data' } })
export const deleteDocApi = (id) => request.delete(`/docs/${id}`)
export const exportDocsExcelApi = (params = {}) =>
  request.get('/docs/export', { params, responseType: 'blob' })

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
export const recheckPlagiarismApi = (docId) => request.post(`/plagiarism/check/${docId}`)
export const exportPlagiarismExcelApi = (params = {}) =>
  request.get('/plagiarism/export', { params, responseType: 'blob' })
