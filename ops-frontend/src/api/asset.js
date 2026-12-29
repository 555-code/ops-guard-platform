import request from '@/utils/request'

/** 同学A：运维设备台账与大屏统计 */
export const pageAssetsApi = (params) => request.get('/assets', { params })
export const listAssetOptionsApi = () => request.get('/assets/options')
export const createAssetApi = (data) => request.post('/assets', data)
export const updateAssetApi = (id, data) => request.put(`/assets/${id}`, data)
export const deleteAssetApi = (id) => request.delete(`/assets/${id}`)
export const getDashboardOverviewApi = () => request.get('/dashboard/overview')
