<template>
  <div class="main-content">
    <div class="card" style="margin-bottom: 10px">
      <div style="display: flex; grid-gap: 20px">
        <img :src="activity.cover" alt="" style="width: 30%; height: 250px; border-radius: 5px">

        <div style="flex: 1;">
          <div style="font-weight: bold; font-size: 24px; margin-bottom: 10px">{{ activity.name }}</div>
          <div style="color: #666; font-size: 13px; line-height: 22px; text-align: justify; margin-bottom: 10px">
            {{ activity.descr }}
          </div>
          <div style="color: #666; margin-bottom: 10px"><el-icon><Calendar /></el-icon> 时间 <span
              style="margin-left: 5px">{{ activity.start }} ~ {{ activity.end }}</span></div>
          <div style="color: #666; margin-bottom: 10px"><el-icon><Location /></el-icon> 地址
            <a style="color: #2a60c9; margin-left: 5px" :href="activity.address"
               v-if="activity.form === '线上'">{{ activity.address }}</a>
            <span style="margin-left: 5px" v-else>{{ activity.address }}</span>
            <el-tag style="margin-left: 5px" type="primary" size="small">{{ activity.form }}</el-tag>
          </div>
          <div style="display: flex; align-items: center; margin-bottom: 10px">
            <div style="flex: 1">
              <el-tag type="info" size="small">已报名 {{ activity.signCount || 0 }}{{ activity.maxCount ? ' / ' + activity.maxCount : '' }}</el-tag>
            </div>
          </div>
          <div style="display: flex; align-items: center">
            <div style="flex: 1">
              <el-button type="primary" disabled v-if="activity.isEnd" key="已结束">已结束</el-button>
              <el-button type="success" v-else-if="activity.isSign" key="signText" @click="cancel"
                         @mouseenter="signText='取消报名'" @mouseleave="signText='已报名'">{{ signText }}
              </el-button>
              <el-button type="primary" disabled v-else-if="activityFull" key="已满员">已满员</el-button>
              <el-button type="primary" v-else @click="sign">报 名</el-button>
            </div>

            <div style="text-align: right; flex: 1">
              <el-button type="danger" @click="like" v-if="activity.isLike">已点赞 {{ activity.likesCount }}</el-button>
              <el-button type="danger" @click="like" v-else>点赞 {{ activity.likesCount }}</el-button>

              <el-button type="warning" @click="collect" v-if="activity.isCollect">已收藏 {{
                  activity.collectCount
                }}
              </el-button>
              <el-button type="warning" @click="collect" v-else>收藏 {{ activity.collectCount }}</el-button>
              <el-button type="info">阅读量 {{ activity.readCount }}</el-button>
            </div>
          </div>
          <div style="text-align: right; margin-top: 10px">
            <span style="font-size: 14px; cursor: pointer; color: #999" @click="openReport">举报该活动</span>
          </div>
        </div>
      </div>
    </div>

    <el-dialog title="举报内容" v-model="reportVisible" width="420px" :close-on-click-modal="false">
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

    <div class="card" style="margin-bottom: 10px">
      <div
          style="font-weight: bold; font-size: 24px; margin-bottom: 20px; padding-left: 10px; border-left: 5px solid #2a60c9">
        活动详情
      </div>
      <div class="w-e-text">
        <div v-html="activity.content"></div>
      </div>
    </div>

    <div>
      <Comment :fid="activityId" module="活动"/>
    </div>

  </div>
</template>

<script>
import Comment from "@/components/Comment";

export default {
  name: "ActivityDetail",
  components: {Comment},
  data() {
    return {
      activity: {},
      activityId: this.$route.query.activityId,
      signText: '已报名',
      user: JSON.parse(localStorage.getItem('xm-user') || '{}'),
      reportVisible: false,
      reportReason: '',
      reportDetail: '',
      loadSeq: 0   // 请求序号：路由切换后丢弃旧请求的响应，避免旧活动覆盖新活动
    }
  },
  computed: {
    activityFull() {
      return this.activity.maxCount > 0 && this.activity.signCount >= this.activity.maxCount
    }
  },
  watch: {
    // 同一组件内跳转到另一个活动（仅 query 变化）时重新加载
    '$route.query.activityId'(newId) {
      if (newId === this.activityId) return
      this.activityId = newId
      this.init()
    },
    '$route.params.activityId'(newId) {
      if (!newId || newId === this.activityId) return
      this.activityId = newId
      this.init()
    }
  },
  created() {
    this.init()
  },
  methods: {
    init() {
      // 切换活动时清理旧数据并推进请求序号
      const seq = ++this.loadSeq
      this.activity = {}
      this.signText = '已报名'
      this.reportVisible = false
      this.reportReason = ''
      this.reportDetail = ''
      if (!this.activityId) return
      this.load(seq)
      this.$request.put('/activity/updateReadCount/' + this.activityId).catch(() => {
        // 阅读数更新失败不影响活动详情展示
      })
    },
    openReport() {
      if (!this.user.id) {
        this.$message.warning('请先登录')
        this.$router.push('/login')
        return
      }
      this.reportVisible = true
    },
    submitReport() {
      if (!this.reportReason) {
        this.$message.warning('请选择举报原因')
        return
      }
      const reason = this.reportReason + (this.reportDetail ? '：' + this.reportDetail : '')
      this.$request.post('/report/add', {fid: Number(this.activityId), module: '活动', reason: reason}).then(res => {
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
    cancel() {   // 单个删除
      this.$confirm('您确定取消报名吗？', '确认取消', {type: "warning"}).then(response => {
        this.$request.delete('/activitySign/deleteByActivity?activityId=' + this.activityId).then(res => {
          if (res.code === '200') {   // 表示操作成功
            this.$message.success('操作成功')
            this.load()
          } else {
            this.$message.error(res.msg)  // 弹出错误的信息
          }
        })
      }).catch(() => {
      })
    },
    collect() {
      this.$request.post('/collect/set', {fid: this.activityId, module: '活动'}).then(res => {
        if (res.code === '200') {
          this.$message.success('操作成功')
          this.load()
        } else {
          this.$message.error(res.msg)
        }
      }).catch(() => {})
    },
    like() {
      this.$request.post('/likes/set', {fid: this.activityId, module: '活动'}).then(res => {
        if (res.code === '200') {
          this.$message.success('操作成功')
          this.load()
        } else {
          this.$message.error(res.msg)
        }
      }).catch(() => {})
    },
    sign() {
      this.$request.post('/activitySign/add', {activityId: this.activityId}).then(res => {
        if (res.code === '200') {
          this.$message.success('报名成功')
          this.load()
        } else {
          this.$message.error(res.msg)
        }
      }).catch(() => {})
    },
    load(seq) {
      if (seq === undefined) seq = this.loadSeq
      if (!this.activityId) return
      this.$request.get('/activity/selectById/' + this.activityId).then(res => {
        if (seq !== this.loadSeq) return
        if (!res || String(res.code) !== '200') return
        this.activity = res.data || {}
        this.signText = '已报名'
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })
    }
  }
}
</script>

<style scoped>

</style>
