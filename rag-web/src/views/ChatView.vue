<template>
  <div class="chat-view">
    <!-- ============ 公告横幅：前台可见（已发布 + 有效期内） ============ -->
    <div v-if="notices.length && !closed" class="notice-bar">
      <el-icon class="notice-icon"><Bell /></el-icon>
      <el-tag size="small" :type="typeTag(notices[0].noticeType)" effect="plain">
        {{ typeLabel(notices[0].noticeType) }}
      </el-tag>
      <span class="notice-title" @click="openDetail(notices[0])">{{ notices[0].noticeTitle }}</span>
      <el-tag v-if="notices.length > 1" size="small" type="info" effect="plain">
        共 {{ notices.length }} 条
      </el-tag>
      <span class="spacer" />
      <span class="notice-time">{{ notices[0].publishTime || '' }}</span>
      <el-button link type="primary" @click="openDetail(notices[0])">查看</el-button>
      <el-icon class="close-btn" @click="closed = true"><Close /></el-icon>
    </div>

    <!-- ============ 对话区：左会话栏 + 右消息区 ============ -->
    <div class="chat-body">
      <!-- 左：会话列表。不放消息条数——列表页的信息密度要留给标题和时间 -->
      <aside class="session-pane">
        <el-button type="primary" class="new-btn" :icon="Plus" @click="handleNewSession">
          新建对话
        </el-button>
        <div v-loading="sessionLoading" class="session-list">
          <div v-for="item in sessions" :key="item.sessionId" class="session-item"
               :class="{ active: item.sessionId === currentSessionId }"
               @click="selectSession(item)">
            <div class="session-main">
              <div class="session-title">{{ item.title || '新会话' }}</div>
              <div class="session-time">{{ formatSessionTime(item.lastMessageTime || item.createTime) }}</div>
            </div>
            <!-- 删除按钮 hover 才出现：常驻会让侧栏看起来像一排叉号 -->
            <el-icon class="session-del" @click.stop="handleDelete(item)"><Delete /></el-icon>
          </div>
          <el-empty v-if="!sessionLoading && sessions.length === 0"
                    description="还没有对话" :image-size="70" />
        </div>
      </aside>

      <!-- 右：当前会话 -->
      <section class="chat-pane">
        <header class="chat-head">
          <span class="chat-title">{{ currentTitle }}</span>
          <el-select v-model="kbId" placeholder="全部知识库" clearable
                     size="default" class="kb-select">
            <el-option label="全部知识库" :value="null" />
            <el-option v-for="kb in kbOptions" :key="kb.id"
                       :label="kb.kbName" :value="kb.id" />
          </el-select>
          <!-- 模型下拉来自「场景配置 → 对话生成」的绑定列表，不是写死的常量。
               留空表示按配置的默认顺序走，失败会自动降级到下一个模型 -->
          <el-select v-model="modelId" placeholder="默认模型" clearable
                     size="default" class="kb-select">
            <el-option label="默认模型（自动降级）" :value="null" />
            <el-option v-for="model in modelOptions" :key="model.modelId"
                       :label="model.modelName" :value="model.modelId">
              <span>{{ model.modelName }}</span>
              <span class="model-code">{{ model.modelCode }}</span>
            </el-option>
          </el-select>
        </header>

        <div ref="messageRef" class="message-area" @scroll="handleScroll">
          <!-- 没有会话 / 没有消息时的空状态：示例问题只填输入框，不自动发送 -->
          <div v-if="messages.length === 0 && !sending" class="chat-empty">
            <el-empty description="基于知识库提问，回答会标注引用出处">
              <template #image>
                <el-icon :size="60" color="#409eff"><ChatDotRound /></el-icon>
              </template>
            </el-empty>
            <div class="samples">
              <div v-for="(q, index) in SAMPLE_QUESTIONS" :key="index"
                   class="sample-item" @click="fillQuestion(q)">
                {{ q }}
              </div>
            </div>
          </div>

          <div v-for="(msg, index) in messages" :key="msg.id || `tmp-${index}`"
               class="msg-row" :class="msg.role === 'user' ? 'is-user' : 'is-ai'">
            <div class="bubble" :class="{ 'is-failed': msg.msgStatus === 1 }">
              <!-- 等待模型返回的占位气泡：转圈 + 文案，别让用户以为没点上 -->
              <div v-if="msg.pending" class="pending">
                <el-icon class="is-loading"><Loading /></el-icon>
                <span>正在检索知识库并组织回答…</span>
              </div>

              <template v-else-if="msg.role === 'user'">
                <div class="plain-text">{{ msg.content }}</div>
              </template>

              <template v-else>
                <!-- 失败态：只给一句人话，不再挂 token 条与引用 -->
                <div v-if="msg.msgStatus === 1" class="failed-text">
                  <el-icon><WarningFilled /></el-icon>
                  <span>{{ msg.content || '回答生成失败' }}</span>
                </div>
                <template v-else>
                  <!-- 意图标签：只有非 kb_qa 才显示，正常问答不打扰 -->
                  <div v-if="msg.intent && msg.intent !== 'kb_qa'" class="intent-row">
                    <el-tag size="small" :type="intentTagType(msg.intent)" effect="plain">
                      {{ intentLabel(msg.intent) }}
                    </el-tag>
                  </div>

                  <!-- 澄清候选：点了直接发（候选是完整的问题，不需要用户再补字） -->
                  <div v-if="msg.clarifyOptions && msg.clarifyOptions.length" class="clarify-options">
                    <el-button v-for="opt in msg.clarifyOptions" :key="opt"
                               size="small" plain class="clarify-btn"
                               :disabled="sending" @click="handleClarify(opt)">
                      {{ opt }}
                    </el-button>
                  </div>

                  <!-- 改写提示：只在改写生效时出现（后端保证了未改写时该字段为 null） -->
                  <div v-if="msg.rewrittenQuery" class="rewritten-row">
                    <el-icon><EditPen /></el-icon>
                    <span>我理解的问题是：{{ msg.rewrittenQuery }}</span>
                  </div>

                  <!-- 回答是 Markdown：marked 解析后必须 DOMPurify 消毒再 v-html -->
                  <div class="markdown" v-html="renderMarkdown(msg.content)"></div>

                  <!-- 审核提示：通过(1)静默不显示——质检信息不制造"一切正常"的噪音 -->
                  <div v-if="msg.auditStatus === 2" class="audit-partial">
                    ⚠ 部分内容超出资料范围
                  </div>
                  <div v-else-if="msg.auditStatus === 3" class="audit-failed">
                    <el-icon><WarningFilled /></el-icon>
                    <span>审核未通过：{{ msg.auditReason || '回答可能包含资料以外的内容' }}</span>
                  </div>

                  <!-- 引用卡片：references 为空就整块不渲染；并排 + 相似度 -->
                  <div v-if="msg.references && msg.references.length" class="refs">
                    <span v-for="(ref, i) in msg.references" :key="ref.chunkId ?? i"
                          class="ref-chip" @click="openReference(ref)">
                      [{{ i + 1 }}] 文档 {{ ref.docId }} · 第 {{ ref.chunkIndex }} 块
                      <b v-if="ref.score !== null && ref.score !== undefined"
                         class="ref-score">{{ Number(ref.score).toFixed(3) }}</b>
                    </span>
                  </div>

                  <!-- token 条：三项全 0 说明后端根本没调模型（没召回到资料） -->
                  <div class="meta">
                    <template v-if="totalTokensOf(msg) > 0">
                      <span>{{ msg.modelCode || '模型' }}</span>
                      <span>输入 {{ msg.promptTokens || 0 }}</span>
                      <span>输出 {{ msg.completionTokens || 0 }}</span>
                      <span>合计 {{ msg.totalTokens || 0 }} tokens</span>
                      <span v-if="msg.costTime">{{ (msg.costTime / 1000).toFixed(1) }}s</span>
                    </template>
                    <span v-else>本次未调用模型</span>
                  </div>

                  <!-- 反馈：让用户成为最后一道审核。澄清/失败/没有真实消息 ID 的不出 -->
                  <div v-if="canFeedback(msg)" class="feedback-row">
                    <el-tag v-if="msg.myFeedback === 1" size="small" type="success" effect="plain">
                      已赞
                    </el-tag>
                    <el-tag v-else-if="msg.myFeedback === 2" size="small" type="warning" effect="plain">
                      已踩
                    </el-tag>
                    <template v-else>
                      <el-button link size="small" class="fb-btn" @click="handleLike(msg)">有用</el-button>
                      <el-button link size="small" class="fb-btn" @click="openDislike(msg, $event)">
                        没用
                      </el-button>
                    </template>
                  </div>
                </template>
              </template>
            </div>
          </div>
        </div>

        <footer class="composer">
          <el-input ref="inputRef" v-model="question" type="textarea" :rows="3" resize="none"
                    :disabled="sending" maxlength="1000" show-word-limit
                    placeholder="输入问题，Enter 发送，Alt + Enter 换行"
                    @keydown.enter="handleEnter" />
          <div class="composer-actions">
            <span class="composer-tip">回答基于所选知识库，编号可点开看原文</span>
            <!-- 生成中变"停止"：点击只 abort 本地连接，后端断连后自己落半截答案 -->
            <el-button v-if="sending" type="warning" :icon="Close" @click="stopGenerate">
              停止
            </el-button>
            <el-button v-else type="primary" :icon="Promotion"
                       :disabled="!canSend" @click="handleSend">发送</el-button>
          </div>
        </footer>
      </section>
    </div>

    <!-- 引用原文抽屉：不新增路由，和文档详情一个思路 -->
    <el-drawer v-model="refVisible" title="引用原文" size="620px">
      <div v-if="currentRef" class="ref-detail">
        <div class="ref-detail-head">
          <el-tag size="small" effect="plain">文档 {{ currentRef.docId }}</el-tag>
          <span class="ref-detail-idx">第 {{ currentRef.chunkIndex }} 块</span>
          <el-tag v-if="currentRef.score !== null && currentRef.score !== undefined"
                  size="small" type="success" effect="plain">
            相似度 {{ Number(currentRef.score).toFixed(3) }}
          </el-tag>
        </div>
        <div class="ref-detail-body">{{ currentRef.content }}</div>
      </div>
    </el-drawer>

    <!-- 点踩原因 popover：虚拟锚点挂在被点的"没用"按钮上，全页只有一个实例 -->
    <el-popover :visible="fbVisible" :virtual-ref="fbAnchor" virtual-triggering
                placement="top-start" :width="280" popper-class="fb-popover">
      <div class="fb-pop">
        <div class="fb-pop-title">哪里没用？（单选）</div>
        <el-radio-group v-model="fbReason" class="fb-reasons">
          <el-radio v-for="r in FB_REASONS" :key="r" :value="r" size="small">{{ r }}</el-radio>
        </el-radio-group>
        <el-input v-model="fbExtra" type="textarea" :rows="2" maxlength="150"
                  placeholder="补充说明（可选）" />
        <div class="fb-pop-actions">
          <el-button size="small" @click="closeDislike">取消</el-button>
          <el-button size="small" type="primary" :disabled="!fbReason" @click="handleDislike">
            提交
          </el-button>
        </div>
      </div>
    </el-popover>

    <!-- 公告详情 -->
    <el-dialog v-model="detailVisible" :title="current?.noticeTitle" width="600px">
      <div class="detail-meta">
        <el-tag size="small" :type="typeTag(current?.noticeType)" effect="plain">
          {{ typeLabel(current?.noticeType) }}
        </el-tag>
        <span class="detail-time">{{ current?.publishTime }}</span>
        <span v-if="current?.publisherName" class="detail-time">发布人：{{ current.publisherName }}</span>
      </div>
      <div class="detail-content">{{ current?.noticeContent }}</div>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Bell,
  ChatDotRound,
  Close,
  Delete,
  EditPen,
  Loading,
  Plus,
  Promotion,
  WarningFilled
} from '@element-plus/icons-vue'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import { getDictItems } from '../api/dict'
import { getPublishedNotices } from '../api/notice'
import { getKbOptions } from '../api/kb'
import { getSceneModelList } from '../api/model'
import {
  chatStream,
  createSession,
  deleteSession,
  getSessionMessages,
  getSessions,
  submitFeedback
} from '../api/chat'

/* ---------------- 公告（原有功能，保持不动） ---------------- */
const notices = ref([])
const closed = ref(false)
const detailVisible = ref(false)
const current = ref(null)
const noticeTypes = ref([])

// 公告类型走字典：后台改字典，前台标签文字和配色一起变
async function loadTypes() {
  try {
    const res = await getDictItems('sys_notice_type')
    noticeTypes.value = res.data || []
  } catch {
    noticeTypes.value = []
  }
}

const typeLabel = (v) => noticeTypes.value.find((t) => Number(t.itemValue) === v)?.itemLabel || '公告'
const typeTag = (v) => noticeTypes.value.find((t) => Number(t.itemValue) === v)?.tagType || undefined

function openDetail(n) {
  current.value = n
  detailVisible.value = true
}

/* ---------------- 会话 ---------------- */
const sessions = ref([])
const sessionLoading = ref(false)
const currentSessionId = ref('')
const messages = ref([])
const sending = ref(false)
const question = ref('')
const inputRef = ref(null)
const messageRef = ref(null)

const kbOptions = ref([])
const kbId = ref(null)

/** 对话场景已绑定的模型；空列表时下拉只剩"默认模型"一项 */
const modelOptions = ref([])
const modelId = ref(null)

/** 示例问题：点一下只填入输入框，用户还能改——自动发送会让人来不及改字 */
const SAMPLE_QUESTIONS = [
  '这些文档主要讲了什么内容？',
  '帮我总结一下核心结论',
  '文档里有没有提到具体的实施步骤？'
]

const currentTitle = computed(() => {
  const hit = sessions.value.find((s) => s.sessionId === currentSessionId.value)
  return hit?.title || '新对话'
})

const canSend = computed(() => !sending.value && question.value.trim().length > 0)

/** 用户是否还停在底部：上翻看历史时不能被新消息强行拽回去 */
let stickToBottom = true

/* ---------------- 加载 ---------------- */
async function loadSessions() {
  sessionLoading.value = true
  try {
    const res = await getSessions(50)
    sessions.value = res.data || []
  } catch {
    // 拦截器已提示过，这里只保证页面能用
    sessions.value = []
  } finally {
    sessionLoading.value = false
  }
}

async function loadMessages(sessionId) {
  if (!sessionId) {
    messages.value = []
    return
  }
  try {
    const res = await getSessionMessages(sessionId, 200)
    messages.value = res.data || []
    stickToBottom = true
    scrollToBottom()
  } catch {
    messages.value = []
  }
}

async function selectSession(item) {
  if (sending.value) {
    ElMessage.warning('回答生成中，请稍候再切换会话')
    return
  }
  if (item.sessionId === currentSessionId.value) {
    return
  }
  currentSessionId.value = item.sessionId
  messages.value = []
  await loadMessages(item.sessionId)
}

async function handleNewSession() {
  if (sending.value) {
    ElMessage.warning('回答生成中，请稍候')
    return
  }
  const res = await createSession()
  const session = res.data
  // 插到列表头部并选中：新建的会话一定是最新的，等下一次列表刷新才出现会让人以为没建成
  sessions.value = [session, ...sessions.value]
  currentSessionId.value = session.sessionId
  messages.value = []
  question.value = ''
  await nextTick()
  focusInput()
}

async function handleDelete(item) {
  try {
    await ElMessageBox.confirm(`确定删除会话「${item.title || '新会话'}」吗？`, '删除会话', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch {
    // 点了取消：ElMessageBox 以 reject 表示取消，不是错误
    return
  }
  await deleteSession(item.sessionId)
  sessions.value = sessions.value.filter((s) => s.sessionId !== item.sessionId)
  if (currentSessionId.value === item.sessionId) {
    currentSessionId.value = ''
    messages.value = []
  }
  ElMessage.success('已删除会话')
}

/* ---------------- 发送（流式） ---------------- */

/** 当前流式请求的取消控制器：发送按钮变"停止"时 abort 它 */
const abortRef = ref(null)

async function handleSend() {
  const text = question.value.trim()
  if (!text || sending.value) {
    return
  }
  // 没有会话时先建一个：后端要求所有消息挂在某个会话下
  if (!currentSessionId.value) {
    await handleNewSession()
  }
  const sessionId = currentSessionId.value
  sending.value = true
  question.value = ''
  stickToBottom = true

  // 本地先上屏：等流回来再显示问题，用户会怀疑没点中
  messages.value.push({
    id: `u-${Date.now()}`,
    role: 'user',
    content: text,
    msgStatus: 0,
    createTime: ''
  })
  const pending = {
    id: `p-${Date.now()}`,
    role: 'assistant',
    content: '',
    pending: true,
    msgStatus: 0
  }
  messages.value.push(pending)
  // 记住占位气泡的下标：delta 必须按 messages.value[idx] 改，
  // 改 push 时的原对象引用，响应式系统不认，界面不会更新
  const idx = messages.value.length - 1
  scrollToBottom()

  const controller = new AbortController()
  abortRef.value = controller

  try {
    await chatStream(
      { sessionId, question: text, kbId: kbId.value, modelId: modelId.value },
      {
        onDelta: (p) => {
          if (messages.value[idx]) {
            messages.value[idx].content += p.t || ''
            scrollToBottom()
          }
        },
        onDone: (p) => {
          const el = messages.value[idx]
          if (!el) {
            return
          }
          // done.answer 是最终答案（审核重写过就是新答案），整体覆盖防丢块
          Object.assign(el, {
            pending: false,
            id: p.messageId ?? el.id,
            content: p.answer || el.content,
            references: p.references || [],
            msgStatus: 0,
            costTime: p.costMillis || null,
            promptTokens: p.usage?.promptTokens || 0,
            completionTokens: p.usage?.completionTokens || 0,
            totalTokens: p.usage?.totalTokens || 0,
            modelCode: p.modelCode || '',
            intent: p.intent || '',
            rewrittenQuery: p.rewrittenQuery ?? null,
            clarify: p.intent === 'clarify' ? p.answer : '',
            clarifyOptions: p.clarifyOptions || [],
            auditStatus: p.auditStatus ?? 1,
            auditReason: p.auditReason || null,
            myFeedback: null
          })
          scrollToBottom()
        },
        onError: (p) => {
          // 保留已收到内容，末尾加中断提示——半截答案也是答案
          const el = messages.value[idx]
          if (!el) {
            return
          }
          el.pending = false
          el.content += `\n\n⚠ 生成中断：${p?.message || '未知错误'}`
          el.msgStatus = 1
          scrollToBottom()
        }
      },
      controller.signal
    )
  } catch (e) {
    const el = messages.value[idx]
    if (e?.name === 'AbortError') {
      // 用户点了停止：不改 msgStatus（不算失败），保留已生成内容
      if (el) {
        el.pending = false
        el.content += '（已停止生成）'
        scrollToBottom()
      }
    } else {
      // 真失败：失败气泡 + 问题回填输入框，用户不用重打一遍
      if (el) {
        el.pending = false
        el.msgStatus = 1
        el.content = e?.message || '回答生成失败，请稍后重试'
      }
      question.value = text
    }
  } finally {
    sending.value = false
    abortRef.value = null
    refreshSessionList()
    scrollToBottom()
    focusInput()
  }
}

/** 停止生成：前端只 abort，不调任何接口——后端断连会自己落半截答案 */
function stopGenerate() {
  abortRef.value?.abort()
}

/** 只刷新会话列表（标题/时间变了），不重拉消息 */
async function refreshSessionList() {
  try {
    const res = await getSessions(50)
    sessions.value = res.data || []
  } catch {
    // 静默：列表没刷新不影响当前对话
  }
}

function fillQuestion(text) {
  question.value = text
  focusInput()
}

/* ---------------- 意图分流展示 ---------------- */

/** 意图文案映射：kb_qa 不显示标签，所以这里不需要它 */
const INTENT_LABELS = {
  chitchat: '闲聊',
  oos: '超出范围',
  clarify: '需要澄清'
}

function intentLabel(intent) {
  return INTENT_LABELS[intent] || intent
}

function intentTagType(intent) {
  if (intent === 'clarify') {
    return 'warning'
  }
  if (intent === 'oos') {
    return 'info'
  }
  return 'success'
}

/**
 * 点澄清候选：候选是完整的问题，填进输入框直接发，不用用户再补字
 *
 * @param {string} opt 候选问题
 */
function handleClarify(opt) {
  if (sending.value || !opt) {
    return
  }
  question.value = opt
  handleSend()
}

/** 点示例问题时输入框可能还没挂载好，nextTick 之后再 focus */
function focusInput() {
  nextTick(() => {
    const el = inputRef.value?.textarea || inputRef.value?.$el?.querySelector('textarea')
    el?.focus()
  })
}

/* ---------------- 消息反馈（点赞 / 点踩） ---------------- */

/** 点踩预设原因：四个单选 + 可补充文字，其他情况让用户自己写 */
const FB_REASONS = ['答非所问', '引用错误', '内容不全', '其他']

const fbVisible = ref(false)
const fbAnchor = ref(null)
const fbMsg = ref(null)
const fbReason = ref('')
const fbExtra = ref('')

/**
 * 能否反馈：助手消息、成功态、有真实数据库 ID（临时占位 id 是字符串，反馈不了）
 *
 * @param {object} msg 消息对象
 * @returns {boolean}
 */
function canFeedback(msg) {
  return msg.role === 'assistant'
    && msg.msgStatus === 0
    && !msg.pending
    && typeof msg.id === 'number'
    && msg.intent !== 'clarify'
}

/** 点赞：直接提交，无需原因；赞时后端会强制清空历史 reason */
async function handleLike(msg) {
  try {
    await submitFeedback({ sessionId: currentSessionId.value, messageId: msg.id, rating: 1 })
    // 本地直接置状态：按钮变"已赞"，不用重拉历史
    msg.myFeedback = 1
    msg.myFeedbackReason = null
  } catch {
    // 拦截器已提示
  }
}

/**
 * 打开点踩 popover：锚点挂在被点的按钮上，让气泡出现在正确位置
 *
 * @param {object} msg 消息对象
 * @param {Event} event 点击事件，取 currentTarget 当虚拟锚点
 */
function openDislike(msg, event) {
  fbMsg.value = msg
  fbReason.value = ''
  fbExtra.value = ''
  fbAnchor.value = event.currentTarget
  fbVisible.value = true
}

function closeDislike() {
  fbVisible.value = false
  fbMsg.value = null
}

/** 提交点踩：预设原因 + 补充文字合并成一个 reason（后端 500 字上限，前端已限 150） */
async function handleDislike() {
  const msg = fbMsg.value
  if (!msg || !fbReason.value) {
    return
  }
  const reason = [fbReason.value, fbExtra.value.trim()].filter(Boolean).join('：')
  try {
    await submitFeedback({
      sessionId: currentSessionId.value,
      messageId: msg.id,
      rating: 2,
      reason
    })
    msg.myFeedback = 2
    msg.myFeedbackReason = reason
    closeDislike()
  } catch {
    // 提交失败保留气泡内容，用户可以直接再点提交
  }
}

/** Enter 发送、Alt+Enter（或 Shift+Enter）换行；中文输入法组词中的 Enter 不能当发送 */
function handleEnter(event) {
  if (event.isComposing) {
    return
  }
  if (event.altKey || event.shiftKey) {
    // 放行默认行为：textarea 自己把换行插进去
    return
  }
  event.preventDefault()
  handleSend()
}

/* ---------------- 滚动 ---------------- */
function scrollToBottom() {
  nextTick(() => {
    const el = messageRef.value
    if (el && stickToBottom) {
      el.scrollTop = el.scrollHeight
    }
  })
}

/** 距底小于 80px 视为"还在看最新"，否则用户是在上翻，别拽他 */
function handleScroll() {
  const el = messageRef.value
  if (!el) {
    return
  }
  stickToBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 80
}

/* ---------------- 渲染 ---------------- */
marked.setOptions({ gfm: true, breaks: true })

/** 历史消息的 totalTokens 可能是 null，直接比较会得到 false，这里统一兜底 */
function totalTokensOf(msg) {
  return msg.totalTokens || 0
}

/** Markdown → 安全 HTML。顺序不能反：先解析再消毒，消毒后才是可插入的字符串 */
function renderMarkdown(text) {
  if (!text) {
    return ''
  }
  return DOMPurify.sanitize(marked.parse(text))
}

/** 会话时间只显示到分钟：侧栏空间小，"2026-11-10 09:30:12" 会被截成半个 */
function formatSessionTime(value) {
  if (!value) {
    return ''
  }
  return value.length >= 16 ? value.slice(5, 16) : value
}

/* ---------------- 引用抽屉 ---------------- */
const refVisible = ref(false)
const currentRef = ref(null)

function openReference(ref) {
  currentRef.value = ref
  refVisible.value = true
}

/* ---------------- 生命周期 ---------------- */
onMounted(async () => {
  await loadTypes()
  try {
    const res = await getPublishedNotices(5)
    notices.value = res.data || []
  } catch {
    // 公告拉不到不能影响对话主流程，静默降级
    notices.value = []
  }

  // 知识库与会话并行拉；知识库失败不影响主流程（下拉只有"全部知识库"也能聊）
  const kbTask = getKbOptions()
    .then((res) => {
      kbOptions.value = res.data || []
    })
    .catch(() => {
      kbOptions.value = []
    })
  // 模型下拉同理：拉不到就只有"默认模型"，对话仍然可用
  const modelTask = getSceneModelList('chat')
    .then((list) => {
      modelOptions.value = list || []
    })
    .catch(() => {
      modelOptions.value = []
    })
  const sessionTask = loadSessions()
  await Promise.all([kbTask, modelTask, sessionTask])

  if (sessions.value.length > 0) {
    await selectSession(sessions.value[0])
  }
})
</script>

<style scoped>
.chat-view {
  height: 100%;
  display: flex;
  flex-direction: column;
}

/* ---------- 公告条 ---------- */
.notice-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: #f0f9eb;
  border: 1px solid #e1f3d8;
  border-radius: 6px;
  margin-bottom: 12px;
}

.notice-icon { color: #67c23a; }

.notice-title {
  font-size: 13px;
  color: #303133;
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.notice-title:hover { color: #409eff; text-decoration: underline; }

.spacer { flex: 1; }

.notice-time { font-size: 12px; color: #909399; }

.close-btn { cursor: pointer; color: #909399; }

.close-btn:hover { color: #606266; }

/* ---------- 左右分栏 ---------- */
.chat-body {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 12px;
}

.session-pane {
  width: 240px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 0;
}

.new-btn { width: 100%; }

.session-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 8px;
  padding: 6px;
}

.session-item {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 8px 10px;
  border-radius: 6px;
  cursor: pointer;
}

.session-item:hover { background: #f5f7fa; }

.session-item.active { background: #ecf5ff; }

.session-main { flex: 1; min-width: 0; }

.session-title {
  font-size: 13px;
  color: #303133;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.session-time { font-size: 12px; color: #909399; margin-top: 2px; }

/* hover 才显示：常驻会让侧栏像一排删除按钮 */
.session-del {
  flex-shrink: 0;
  color: #909399;
  opacity: 0;
  transition: opacity 0.15s;
}

.session-item:hover .session-del { opacity: 1; }

.session-del:hover { color: #f56c6c; }

.chat-pane {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 8px;
}

.chat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border-bottom: 1px solid #ebeef5;
}

.chat-title {
  font-size: 14px;
  font-weight: 600;
  color: #303133;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kb-select { width: 180px; flex-shrink: 0; }
.model-code { float: right; margin-left: 12px; font-size: 12px; color: #909399; }

/* ---------- 消息区 ---------- */
.message-area {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px;
  background: #fafafa;
}

.chat-empty {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.samples {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
  max-width: 420px;
}

.sample-item {
  padding: 8px 12px;
  font-size: 13px;
  color: #606266;
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  cursor: pointer;
}

.sample-item:hover { border-color: #409eff; color: #409eff; }

.msg-row { display: flex; margin-bottom: 14px; }

.msg-row.is-user { justify-content: flex-end; }

.msg-row.is-ai { justify-content: flex-start; }

.bubble {
  max-width: 78%;
  padding: 10px 12px;
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.is-user .bubble {
  background: #ecf5ff;
  border: 1px solid #d9ecff;
  color: #303133;
}

.is-ai .bubble {
  background: #fff;
  border: 1px solid #e4e7ed;
  color: #303133;
}

.is-ai .bubble.is-failed { border-color: #fbc4c4; background: #fef0f0; }

.plain-text { white-space: pre-wrap; }

.pending {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #909399;
}

.failed-text {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  color: #f56c6c;
}

/* Markdown 由 v-html 注入，scoped 选择器要穿透 */
/* 气泡整体是 pre-wrap（纯文本保留换行），但 marked 产出的 HTML 块之间带换行，
   在 pre-wrap 下会变成多余空行，所以 Markdown 区域改回 normal */
.markdown { white-space: normal; }

.markdown :deep(p) { margin: 0 0 8px; }

.markdown :deep(p:last-child) { margin-bottom: 0; }

.markdown :deep(pre) {
  background: #f5f7fa;
  padding: 8px 10px;
  border-radius: 6px;
  overflow-x: auto;
}

.markdown :deep(code) { font-family: Consolas, Monaco, monospace; font-size: 12px; }

.markdown :deep(ul), .markdown :deep(ol) { padding-left: 20px; margin: 0 0 8px; }

.markdown :deep(table) { border-collapse: collapse; margin-bottom: 8px; }

.markdown :deep(th), .markdown :deep(td) {
  border: 1px solid #e4e7ed;
  padding: 4px 8px;
  font-size: 12px;
}

.refs { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; }

/* 引用芯片里的相似度：弱化显示，只是给个量级参考 */
.ref-score {
  margin-left: 4px;
  font-weight: normal;
  font-size: 11px;
  color: #67c23a;
}

/* ---------- 审核提示 ---------- */
.audit-partial {
  margin-top: 8px;
  font-size: 12px;
  color: #b8860b;
}

.audit-failed {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 8px;
  padding: 8px 10px;
  font-size: 12px;
  color: #b45309;
  background: #fdf6ec;
  border: 1px solid #f5dab1;
  border-radius: 4px;
}

.audit-failed .el-icon { margin-top: 2px; flex-shrink: 0; }

/* ---------- 反馈行 ---------- */
.feedback-row {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 4px;
}

.fb-btn { padding: 2px 4px; font-size: 12px; color: #909399; }

.fb-btn:hover { color: #409eff; }

/* ---------- 点踩 popover ---------- */
.fb-pop { display: flex; flex-direction: column; gap: 8px; }

.fb-pop-title { font-size: 13px; color: #303133; font-weight: 600; }

.fb-reasons { display: flex; flex-wrap: wrap; row-gap: 4px; }

.fb-pop-actions { display: flex; justify-content: flex-end; gap: 8px; }

/* ---------- 意图分流 ---------- */
.intent-row { margin-bottom: 6px; }

.clarify-options {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}

.clarify-btn { margin: 0; }

.rewritten-row {
  display: flex;
  align-items: flex-start;
  gap: 4px;
  margin-bottom: 6px;
  font-size: 12px;
  color: #909399;
  background: #f5f7fa;
  border-left: 2px solid #c0c4cc;
  padding: 4px 8px;
  border-radius: 0 4px 4px 0;
}

.rewritten-row .el-icon { margin-top: 2px; flex-shrink: 0; }

.ref-chip {
  font-size: 12px;
  color: #606266;
  background: #f5f7fa;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 2px 8px;
  cursor: pointer;
}

.ref-chip:hover { border-color: #409eff; color: #409eff; }

.meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed #ebeef5;
  font-size: 12px;
  color: #909399;
}

/* ---------- 输入区 ---------- */
.composer {
  border-top: 1px solid #ebeef5;
  padding: 10px 14px 12px;
}

.composer-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.composer-tip { font-size: 12px; color: #c0c4cc; }

/* ---------- 引用抽屉 ---------- */
.ref-detail-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.ref-detail-idx { font-size: 12px; color: #909399; }

.ref-detail-body {
  font-size: 13px;
  line-height: 1.8;
  color: #303133;
  white-space: pre-wrap;
  background: #fafafa;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 12px;
}

/* ---------- 公告详情 ---------- */
.detail-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.detail-time { font-size: 12px; color: #909399; }

.detail-content {
  font-size: 14px;
  line-height: 1.8;
  color: #303133;
  white-space: pre-wrap;
}
</style>
