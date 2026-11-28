<template>
    <!-- AI配置 -->
    <div class="section">
      <div class="section-header">
        <h3>AI模型配置</h3>
        <el-button type="primary" size="small" @click="openAiConfigDialog()">添加配置</el-button>
      </div>
      <el-table :data="aiConfigs" stripe v-loading="loading">
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column prop="provider" label="提供商" width="120">
          <template #default="{ row }">
            <el-tag size="small">{{ row.provider }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="model" label="模型" min-width="180" show-overflow-tooltip />
        <el-table-column prop="temperature" label="温度" width="80" />
        <el-table-column prop="maxTokens" label="最大Token" width="100" />
        <el-table-column label="操作" class-name="table-actions" width="320" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openAiConfigDialog(row, true)">详情</el-button>
            <el-button size="small" type="primary" :disabled="aiTesting" @click="testAiConfig(row)">测试</el-button>
            <el-button size="small" @click="openAiConfigDialog(row)">编辑</el-button>
            <el-button size="small" type="warning" @click="copyAiConfig(row)">复制</el-button>
            <el-button size="small" type="danger" @click="deleteAiConfig(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-dialog v-model="showAiDialog" :title="aiReadonly ? 'AI配置详情' : 'AI配置'" width="480px">
        <el-form :model="aiForm" label-width="90px" :disabled="aiReadonly">
          <el-form-item label="配置名称">
            <el-input v-model="aiForm.name" placeholder="如：通用客服模型" />
          </el-form-item>
          <el-form-item label="提供商">
            <el-select v-model="aiForm.provider" style="width:100%">
              <el-option label="MiniMax" value="MINIMAX" />
              <el-option label="GLM" value="GLM" />
              <el-option label="DeepSeek" value="DEEPSEEK" />
              <el-option label="自定义 (OpenAI兼容)" value="CUSTOM" />
            </el-select>
          </el-form-item>
          <el-form-item label="模型">
            <el-input v-model="aiForm.model" placeholder="如：glm-4-flash, deepseek-chat" />
          </el-form-item>
          <el-form-item label="API Key">
            <el-input v-model="aiForm.apiKey" type="password" show-password :placeholder="aiForm.id ? '留空保留原密钥' : '请输入密钥（复制配置需重新填写）'" />
          </el-form-item>
          <el-form-item label="自定义URL">
            <el-input v-model="aiForm.apiUrl" placeholder="留空使用默认地址" />
          </el-form-item>
          <el-form-item label="系统提示词">
            <el-input v-model="aiForm.systemPrompt" type="textarea" :rows="3" />
          </el-form-item>
          <el-form-item label="温度">
            <el-input-number v-model="aiForm.temperature" :min="0" :max="2" :step="0.1" />
          </el-form-item>
          <el-form-item label="最大Token">
            <el-input-number v-model="aiForm.maxTokens" :min="1" :max="32000" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="showAiDialog = false">取消</el-button>
          <el-button :loading="aiTesting" @click="testAiConfig(aiForm)">测试</el-button>
          <el-button v-if="!aiReadonly" type="primary" @click="saveAiConfig">保存</el-button>
        </template>
      </el-dialog>
    </div>

    <el-dialog v-model="showAiTestResult" title="AI 测试结果" width="560px" append-to-body>
      <p class="ai-test-result" aria-live="polite">{{ aiTestResult }}</p>
    </el-dialog>


</template>
<script setup lang="ts">
import { ref, computed, toRef } from 'vue'
import { ElMessage } from 'element-plus'
import { adminApi } from '@/api/admin'
const props = defineProps<{ configs: any[]; loading: boolean }>()
const emit = defineEmits<{ refresh: [] }>()
const aiConfigs = computed(() => props.configs)
const loading = toRef(props, 'loading')
const aiReadonly = ref(false)
const aiTesting = ref(false)
const showAiTestResult = ref(false)
const aiTestResult = ref('')
const showAiDialog = ref(false)
const aiForm = ref<any>({})
async function testAiConfig(config: any) {
  if (aiTesting.value) return
  if (!config.provider || !config.model?.trim() || (!config.id && !config.apiKey?.trim())) {
    ElMessage.warning('请填写提供商、模型和 API Key')
    return
  }
  aiTesting.value = true
  const startedAt = Date.now()
  aiTestResult.value = '正在请求模型，请稍候…'
  showAiTestResult.value = true
  try {
    const res = await adminApi.testAiConfig({ ...config })
    aiTestResult.value = `耗时 ${((Date.now() - startedAt) / 1000).toFixed(1)} 秒\n${res.data || '模型返回内容为空，请检查配置'}`
  } catch {
    aiTestResult.value = '测试请求失败，请检查配置或网络后重试'
  } finally {
    aiTesting.value = false
  }
}

function openAiConfigDialog(row?: any, readonly = false) {
  aiReadonly.value = readonly
  if (row) {
    aiForm.value = { ...row }
  } else {
    aiForm.value = { provider: 'MINIMAX', temperature: 0.7, maxTokens: 2048 }
  }
  showAiDialog.value = true
}

async function saveAiConfig() {
  await adminApi.saveAiConfig(aiForm.value)
  showAiDialog.value = false
  emit('refresh')
  ElMessage.success('保存成功')
}

async function deleteAiConfig(id: number) {
  await adminApi.deleteAiConfig(id)
  emit('refresh')
  ElMessage.success('已删除')
}

function copyAiConfig(row: any) {
  aiReadonly.value = false
  // eslint-disable-next-line @typescript-eslint/no-unused-vars
  const { id, createTime, updateTime, ...rest } = row
  aiForm.value = {
    ...rest,
    name: (rest.name || '') + ' (副本)'
  }
  showAiDialog.value = true
}
</script>
<style scoped>
.section { background: white; border: 1px solid #e5e7eb; border-radius: 12px; padding: 20px; }
.section-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 16px; }
</style>
