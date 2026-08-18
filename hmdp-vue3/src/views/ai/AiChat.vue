<template>
  <div class="ai-chat-page">
    <!-- 顶部栏 -->
    <div class="chat-header">
      <div class="back-btn" @click="goBack">
        <el-icon><ArrowLeft /></el-icon>
      </div>
      <div class="header-title">
        <span class="ai-dot"></span> AI 客服
      </div>
      <div class="header-right" @click="clearChat">
        <el-icon><Delete /></el-icon>
      </div>
    </div>

    <!-- 消息列表 -->
    <div class="chat-body" ref="bodyRef">
      <div v-if="messages.length === 0" class="welcome">
        <div class="welcome-icon">🤖</div>
        <p class="welcome-title">你好，我是 AI 客服助手</p>
        <p class="welcome-desc">可以问我店铺推荐、优惠券、秒杀活动等问题～</p>
        <div class="quick-questions">
          <div class="quick-item" v-for="q in quickQuestions" :key="q" @click="send(q)">{{ q }}</div>
        </div>
      </div>

      <div
        v-for="(m, i) in messages"
        :key="i"
        class="msg-row"
        :class="m.role === 'user' ? 'msg-user' : 'msg-ai'"
      >
        <div class="msg-avatar">{{ m.role === 'user' ? '我' : '🤖' }}</div>
        <div class="msg-bubble">{{ m.content }}</div>
      </div>

      <div v-if="loading" class="msg-row msg-ai">
        <div class="msg-avatar">🤖</div>
        <div class="msg-bubble typing">
          <span></span><span></span><span></span>
        </div>
      </div>
    </div>

    <!-- 输入区 -->
    <div class="chat-input-bar">
      <el-input
        v-model="input"
        placeholder="请输入你的问题..."
        size="large"
        @keyup.enter="send(input)"
      />
      <el-button type="primary" size="large" class="send-btn" :disabled="loading || !input.trim()" @click="send(input)">
        发送
      </el-button>
    </div>
  </div>
</template>

<script setup>
import { ref, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, Delete } from '@element-plus/icons-vue'
import { aiChatStream } from '@/api/ai'

const router = useRouter()
const input = ref('')
const loading = ref(false)
const messages = ref([])
const bodyRef = ref(null)

const quickQuestions = ['推荐一家美食店', '优惠券怎么用？', '秒杀活动什么时候开始？']

const goBack = () => {
  router.back()
}

const clearChat = () => {
  messages.value = []
}

const scrollToBottom = async () => {
  await nextTick()
  if (bodyRef.value) {
    bodyRef.value.scrollTop = bodyRef.value.scrollHeight
  }
}

const send = async (text) => {
  const msg = (text || input.value || '').trim()
  if (!msg || loading.value) return

  messages.value.push({ role: 'user', content: msg })
  input.value = ''
  loading.value = true
  scrollToBottom()

  // 先插入空的 AI 气泡，流式分片往里追加（打字机效果）
  const aiMsg = { role: 'assistant', content: '' }
  messages.value.push(aiMsg)
  scrollToBottom()

  try {
    // 组装历史（最近 10 条，不含当前消息——后端会自动拼上当前 user 消息）
    const history = messages.value
      .filter((m) => m.content)
      .slice(0, -1)
      .slice(-10)
      .map((m) => ({ role: m.role, content: m.content }))
    await aiChatStream({ message: msg, history }, (chunk) => {
      aiMsg.content += chunk
      scrollToBottom()
    })
  } catch (error) {
    console.error('AI 流式对话失败', error)
    aiMsg.content = '抱歉，AI 服务开小差了，请稍后再试。'
    scrollToBottom()
  } finally {
    loading.value = false
    scrollToBottom()
  }
}
</script>

<style scoped>
.ai-chat-page {
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: #f5f6f7;
  max-width: 480px;
  margin: 0 auto;
}

.chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  background: #fff;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
  flex-shrink: 0;
}

.back-btn,
.header-right {
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  color: #333;
  font-size: 18px;
}

.header-title {
  display: flex;
  align-items: center;
  font-size: 17px;
  font-weight: 600;
  color: #333;
}

.ai-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #67c23a;
  margin-right: 6px;
  animation: pulse 1.5s infinite;
}

@keyframes pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.4; }
}

.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  scroll-behavior: smooth;
}

.welcome {
  text-align: center;
  padding: 40px 16px 20px;
}

.welcome-icon {
  font-size: 48px;
  margin-bottom: 12px;
}

.welcome-title {
  font-size: 16px;
  font-weight: 600;
  color: #333;
  margin-bottom: 6px;
}

.welcome-desc {
  font-size: 13px;
  color: #999;
  margin-bottom: 24px;
}

.quick-questions {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: center;
}

.quick-item {
  background: #fff;
  border: 1px solid #e8e8e8;
  border-radius: 20px;
  padding: 8px 18px;
  font-size: 13px;
  color: #ff6633;
  cursor: pointer;
  transition: all 0.2s;
}

.quick-item:hover {
  background: #fff3f0;
  border-color: #ff6633;
}

.msg-row {
  display: flex;
  margin-bottom: 14px;
  align-items: flex-start;
}

.msg-user {
  flex-direction: row-reverse;
}

.msg-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  background: #ffe9e2;
  color: #ff6633;
  flex-shrink: 0;
  margin: 0 8px;
}

.msg-bubble {
  max-width: 70%;
  padding: 10px 14px;
  border-radius: 12px;
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
  white-space: pre-wrap;
}

.msg-user .msg-bubble {
  background: #ff6633;
  color: #fff;
  border-top-right-radius: 2px;
}

.msg-ai .msg-bubble {
  background: #fff;
  color: #333;
  border-top-left-radius: 2px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.05);
}

.typing {
  display: flex;
  gap: 4px;
  padding: 14px 16px;
}

.typing span {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #ccc;
  animation: bounce 1.2s infinite;
}

.typing span:nth-child(2) { animation-delay: 0.2s; }
.typing span:nth-child(3) { animation-delay: 0.4s; }

@keyframes bounce {
  0%, 60%, 100% { transform: translateY(0); }
  30% { transform: translateY(-4px); }
}

.chat-input-bar {
  display: flex;
  gap: 8px;
  padding: 10px 12px;
  background: #fff;
  border-top: 1px solid #eee;
  flex-shrink: 0;
}

.send-btn {
  background: #ff6633;
  border-color: #ff6633;
  flex-shrink: 0;
}

.send-btn:hover {
  background: #ff7a4d;
  border-color: #ff7a4d;
}
</style>
