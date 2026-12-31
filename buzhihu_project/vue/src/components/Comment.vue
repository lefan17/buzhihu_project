<template>
  <!--  评论开始  -->
  <div class="card">
    <h2 style="margin-bottom: 20px">评论 {{ commentCount }}</h2>

    <div style="margin-bottom: 20px">
      <el-input type="textarea" placeholder="请输入评论内容" v-model="commentContent"></el-input>
      <div style="text-align: right; margin-top: 5px">
        <el-button type="primary" @click="addComment">评 论</el-button>
      </div>
    </div>

    <div>
      <div style="display: flex; grid-gap: 20px; margin-bottom: 20px" v-for="item in commentList" :key="item.id">
        <img :src="item.avatar || defaultAvatar" alt="" style="width: 50px; height: 50px; border-radius: 50%">
        <div style="flex: 1">
          <!--                这是第一级评论-->
          <div style="margin-bottom: 10px">
            <div style="color: #666; margin-bottom: 10px">{{ item.userName }}</div>
            <div style="color: #444; margin-bottom: 10px">{{ item.content }}</div>
            <div style="color: #888; font-size: 13px; margin-bottom: 10px"><span style="margin-right: 20px">{{
                item.time
              }}</span>
              <span style="cursor: pointer;" :class="{ 'comment-active' : item.showReplyInput }"
                    @click="handleShowReplyInput(item)"><el-icon><ChatDotRound /></el-icon>评论</span>
              <span style="margin-left: 20px; cursor: pointer" @click="del(item.id)" v-if="item.userId === user.id"><el-icon><Delete /></el-icon>删除</span>
              <span style="margin-left: 20px; cursor: pointer" @click="openReport(item)">举报</span>
            </div>
            <div v-if="item.showReplyInput">
              <el-input type="textarea" placeholder="请输入回复内容" v-model="item.replyContent"></el-input>
              <div style="text-align: right; margin-top: 5px">
                <el-button type="primary" @click="addReplay(item)">回 复</el-button>
              </div>
            </div>
          </div>
          <!--                这是回复-->
          <div style="display: flex;  grid-gap: 20px; margin-bottom: 20px" v-for="sub in item.children" :key="sub.id">
            <img :src="sub.avatar || defaultAvatar" alt="" style="width: 50px; height: 50px; border-radius: 50%">
            <div style="flex: 1">
              <div style="color: #666; margin-bottom: 10px">{{ sub.userName }} <span style="color: #333"
                                                                                     v-if="sub.replyUser !== item.userName">回复  {{
                  sub.replyUser
                }}</span></div>
              <div style="color: #444; margin-bottom: 10px">{{ sub.content }}</div>
              <div style="color: #888; font-size: 13px; margin-bottom: 10px"><span
                  style="margin-right: 20px">{{ sub.time }}</span>
                <span style="cursor: pointer;" :class="{ 'comment-active' : sub.showReplyInput }"
                      @click="handleShowReplyInput(sub)"><el-icon><ChatDotRound /></el-icon>评论</span>
                <span style="margin-left: 20px; cursor: pointer" @click="del(sub.id)" v-if="sub.userId === user.id"><el-icon><Delete /></el-icon>删除</span>
                <span style="margin-left: 20px; cursor: pointer" @click="openReport(sub)">举报</span>
              </div>
              <div v-if="sub.showReplyInput">
                <el-input type="textarea" placeholder="请输入回复内容" v-model="sub.replyContent"></el-input>
                <div style="text-align: right; margin-top: 5px">
                  <el-button type="primary" @click="addReplay(sub)">回 复</el-button>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
      <el-empty v-if="!commentList.length" description="暂无评论，快来抢沙发吧~" :image-size="80" />
    </div>

    <el-dialog title="举报评论" v-model="reportVisible" width="420px" :close-on-click-modal="false">
      <el-radio-group v-model="reportReason" style="margin-bottom: 12px; display: flex; flex-wrap: wrap">
        <el-radio value="垃圾广告" style="margin: 0 12px 6px 0">垃圾广告</el-radio>
        <el-radio value="违法违规" style="margin: 0 12px 6px 0">违法违规</el-radio>
        <el-radio value="色情低俗" style="margin: 0 12px 6px 0">色情低俗</el-radio>
        <el-radio value="侵权抄袭" style="margin: 0 12px 6px 0">侵权抄袭</el-radio>
        <el-radio value="其他" style="margin: 0 12px 6px 0">其他</el-radio>
      </el-radio-group>
      <el-input type="textarea" :rows="3" v-model="reportDetail" placeholder="补充说明（选填）"></el-input>
      <template #footer>
        <div>
          <el-button @click="reportVisible = false">取 消</el-button>
          <el-button type="primary" @click="submitReport">提交举报</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
  <!--  评论结束   -->

</template>

<script>
import defaultAvatar from '@/assets/imgs/default-avatar.svg'
import { getStoredUser } from '@/utils/auth'

export default {
  name: "CommentComponent",
  props: {
    fid: null,
    module: null
  },
  data() {
    return {
      commentCount: 0,
      commentContent: '',
      commentList: [],
      user: getStoredUser(),
      loadSeq: 0,
      reportVisible: false,
      reportReason: '',
      reportDetail: '',
      reportTarget: null,
      defaultAvatar
    }
  },
  watch: {
    // 同一组件内切换博客/活动时，重新加载对应的评论与数量
    fid() {
      this.onTargetChange()
    },
    module() {
      this.onTargetChange()
    }
  },
  created() {
    this.loadComment()
  },
  methods: {
    // 以本地登录态为准校验登录，未登录时提示并阻止提交
    requireLogin() {
      const user = getStoredUser()
      if (!user || !user.id) {
        this.$message.warning('请先登录')
        return false
      }
      this.user = user
      return true
    },
    onTargetChange() {
      this.commentContent = ''
      this.commentList = []
      this.commentCount = 0
      this.loadComment()
    },
    openReport(item) {
      if (!this.user.id) {
        this.$message.warning('请先登录')
        this.$router.push('/login')
        return
      }
      this.reportTarget = item
      this.reportVisible = true
    },
    submitReport() {
      if (!this.reportReason) {
        this.$message.warning('请选择举报原因')
        return
      }
      const reason = this.reportReason + (this.reportDetail ? '：' + this.reportDetail : '')
      this.$request.post('/report/add', {fid: this.reportTarget.id, module: '评论', reason: reason}).then(res => {
        if (res.code === '200') {
          this.$message.success('举报成功，感谢反馈')
          this.reportVisible = false
          this.reportReason = ''
          this.reportDetail = ''
        } else {
          this.$message.error(res.msg)
        }
      }).catch(() => {})
    },
    del(id) {   // 单个删除
      this.$confirm('您确定删除吗？', '确认删除', {type: "warning"}).then(response => {
        this.$request.delete('/comment/delete/' + id).then(res => {
          if (res.code === '200') {   // 表示操作成功
            this.$message.success('操作成功')
            this.loadComment()
          } else {
            this.$message.error(res.msg)  // 弹出错误的信息
          }
        })
      }).catch(() => {
      })
    },
    handleShowReplyInput(item) {
      item.showReplyInput = !item.showReplyInput
    },
    addReplay(item) {
      if (!this.requireLogin()) return
      const content = (item.replyContent || '').trim()
      if (!content) {
        this.$message.warning('请输入回复内容')
        return
      }
      this.$request.post('/comment/add', {
        pid: item.id,
        rootId: item.rootId,
        content: content,
        fid: this.fid,
        module: this.module
      }).then(res => {
        if (res.code === '200') {
          this.$message.success('操作成功')
          item.replyContent = ''
          item.showReplyInput = false
          this.loadComment()  // 重新加载数据
        }
      }).catch(() => {})
    },
    loadComment() {
      const seq = ++this.loadSeq
      const params = {fid: this.fid, module: this.module}
      this.$request.get('/comment/selectForUser', {
        params: params
      }).then(res => {
        if (seq !== this.loadSeq) return
        if (!res || String(res.code) !== '200') return
        this.commentList = res.data || []
      }).catch(() => {
        if (seq === this.loadSeq) this.commentList = []
      })

      this.$request.get('/comment/selectCount', {
        params: params
      }).then(res => {
        if (seq !== this.loadSeq) return
        if (!res || String(res.code) !== '200') return
        this.commentCount = res.data || 0
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })
    },
    addComment() {
      if (!this.requireLogin()) return
      const content = (this.commentContent || '').trim()
      if (!content) {
        this.$message.warning('请输入评论内容')
        return
      }
      this.$request.post('/comment/add', {
        content: content,
        fid: this.fid,
        module: this.module
      }).then(res => {
        if (res.code === '200') {
          this.$message.success('操作成功')
          this.commentContent = ''
          this.loadComment()  // 重新加载数据
        }
      }).catch(() => {})
    },
  }
}
</script>

<style scoped>

</style>
