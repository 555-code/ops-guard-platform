<template>
  <div class="page-shell">
    <div class="page-header">
      <div>
        <h1 class="page-title">运维设备台账</h1>
        <p class="page-subtitle">维护纳管网络与安全设备信息，型号编码与 Python 细粒度图像分类标签严格对应</p>
      </div>
      <el-button v-if="canEdit" type="primary" @click="openDialog()">新增设备</el-button>
    </div>

    <section class="surface-panel">
      <div class="toolbar-row">
        <div class="toolbar-filters">
          <el-input
            v-model="query.keyword"
            placeholder="搜索设备名称 / 型号编码 / 管理IP"
            clearable
            style="width: 260px"
            @keyup.enter="loadData"
          />
          <el-select v-model="query.deviceType" placeholder="设备大类" clearable style="width: 140px">
            <el-option label="交换机" value="SWITCH" />
            <el-option label="路由器" value="ROUTER" />
            <el-option label="防火墙" value="FIREWALL" />
            <el-option label="服务器" value="SERVER" />
          </el-select>
          <el-button @click="loadData">查询</el-button>
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" border>
        <el-table-column prop="assetCode" label="资产编号" width="128" class-name="mono-text" />
        <el-table-column prop="assetName" label="设备名称" min-width="170" />
        <el-table-column prop="modelCode" label="型号编码 (分类标签)" width="175" class-name="mono-text" />
        <el-table-column prop="vendor" label="厂商" width="90" />
        <el-table-column prop="ipAddress" label="管理 IP" width="130" class-name="mono-text" />
        <el-table-column prop="location" label="机房位置" min-width="170" />
        <el-table-column prop="firmwareVersion" label="固件版本" width="130" class-name="mono-text" />
        <el-table-column v-if="canEdit" label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDialog(row)">编辑</el-button>
            <el-button link type="danger" @click="handleDelete(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager-row">
        <el-pagination
          v-model:current-page="query.current"
          v-model:page-size="query.size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadData"
        />
      </div>
    </section>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑设备台账' : '新增设备台账'" width="600px">
      <el-form :model="form" label-position="top">
        <div class="dialog-grid">
          <el-form-item label="资产编号"><el-input v-model="form.assetCode" /></el-form-item>
          <el-form-item label="设备名称"><el-input v-model="form.assetName" /></el-form-item>
          <el-form-item label="设备大类">
            <el-select v-model="form.deviceType" style="width: 100%">
              <el-option label="交换机 (SWITCH)" value="SWITCH" />
              <el-option label="路由器 (ROUTER)" value="ROUTER" />
              <el-option label="防火墙 (FIREWALL)" value="FIREWALL" />
              <el-option label="服务器 (SERVER)" value="SERVER" />
            </el-select>
          </el-form-item>
          <el-form-item label="设备厂商"><el-input v-model="form.vendor" /></el-form-item>
          <el-form-item label="细粒度型号编码 (model_code)"><el-input v-model="form.modelCode" /></el-form-item>
          <el-form-item label="设备型号全称"><el-input v-model="form.modelName" /></el-form-item>
          <el-form-item label="管理 IP"><el-input v-model="form.ipAddress" /></el-form-item>
          <el-form-item label="固件版本"><el-input v-model="form.firmwareVersion" /></el-form-item>
        </div>
        <el-form-item label="机房位置"><el-input v-model="form.location" /></el-form-item>
        <el-form-item label="已知高危风险摘要"><el-input v-model="form.knownRisks" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="常规巡检 SOP 要点"><el-input v-model="form.sopSummary" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { pageAssetsApi, createAssetApi, updateAssetApi, deleteAssetApi } from '@/api/asset'

const authStore = useAuthStore()
const canEdit = computed(() => authStore.hasRole('ADMIN', 'OPS_LEAD'))

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const query = reactive({ current: 1, size: 10, keyword: '', deviceType: '' })

const dialogVisible = ref(false)
const saving = ref(false)
const editingId = ref(null)
const form = reactive({
  assetCode: '',
  assetName: '',
  deviceType: 'SWITCH',
  vendor: '',
  modelCode: '',
  modelName: '',
  ipAddress: '',
  location: '',
  firmwareVersion: '',
  knownRisks: '',
  sopSummary: ''
})

async function loadData() {
  loading.value = true
  try {
    const page = await pageAssetsApi(query)
    rows.value = page?.records || []
    total.value = page?.total || 0
  } finally {
    loading.value = false
  }
}

function openDialog(row = null) {
  editingId.value = row?.id || null
  Object.assign(form, {
    assetCode: row?.assetCode || '',
    assetName: row?.assetName || '',
    deviceType: row?.deviceType || 'SWITCH',
    vendor: row?.vendor || '',
    modelCode: row?.modelCode || '',
    modelName: row?.modelName || '',
    ipAddress: row?.ipAddress || '',
    location: row?.location || '',
    firmwareVersion: row?.firmwareVersion || '',
    knownRisks: row?.knownRisks || '',
    sopSummary: row?.sopSummary || ''
  })
  dialogVisible.value = true
}

async function handleSave() {
  saving.value = true
  try {
    if (editingId.value) {
      await updateAssetApi(editingId.value, form)
      ElMessage.success('设备台账已更新')
    } else {
      await createAssetApi(form)
      ElMessage.success('设备台账已新增')
    }
    dialogVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

async function handleDelete(id) {
  await ElMessageBox.confirm('确认删除该运维设备台账吗？', '删除确认', { type: 'warning' })
  await deleteAssetApi(id)
  ElMessage.success('已删除')
  loadData()
}

onMounted(loadData)
</script>

<style scoped>
.dialog-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 0 16px;
}

.pager-row {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
