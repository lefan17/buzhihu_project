<template>
  <div class="main-content" style="width: 60%">
    <div v-if="userId" class="card" style="padding: 20px; display: flex; align-items: center; grid-gap: 20px; margin-bottom: 10px">
      <img :src="info.user?.avatar || defaultAvatar" alt="" style="width: 80px; height: 80px; border-radius: 50%">
      <div style="flex: 1">
        <div style="font-size: 20px; font-weight: bold; display: flex; align-items: center; grid-gap: 12px">
          {{ info.user?.name || info.user?.username }}
          <el-button v-if="canFollow" :type="following ? 'info' : 'primary'" size="small" plain @click="toggleFollow">{{ following ? '已关注' : '+ 关注' }}</el-button>
        </div>
        <div style="color: #888; margin-top: 5px">{{ info.user?.info || '这个人很懒，什么都没写' }}</div>
      </div>
      <div style="display: flex; grid-gap: 30px; text-align: center">
        <div><div style="font-size: 18px; font-weight: bold">{{ info.blogCount || 0 }}</div><div style="color: #888">博客</div></div>
        <div><div style="font-size: 18px; font-weight: bold">{{ info.followers || 0 }}</div><div style="color: #888">粉丝</div></div>
        <div><div style="font-size: 18px; font-weight: bold">{{ info.following || 0 }}</div><div style="color: #888">关注</div></div>
      </div>
    </div>
    <!-- 缺少或非法的 userId 不渲染列表，避免发出 /user/publicInfo/NaN 等无效请求 -->
    <div v-else class="card" style="padding: 40px; text-align: center; font-size: 16px; color: #666">用户不存在或参数有误</div>
    <blog-list v-if="userId" :user-id="userId"/>
    <Footer/>
  </div>
</template>

<script>
import Footer from "@/components/Footer";
import BlogList from "@/components/BlogList";
import defaultAvatar from '@/assets/imgs/default-avatar.svg'

// 从路由参数解析用户 ID：仅接受正整数，缺失或非法时返回 null，避免把 NaN 拼进请求地址
function parseUserId(raw) {
  const value = Array.isArray(raw) ? raw[0] : raw
  if (value === undefined || value === null) return null
  const text = String(value).trim()
  if (!/^[1-9]\d*$/.test(text)) return null
  const id = Number(text)
  return Number.isSafeInteger(id) ? id : null
}

export default {
  name: "User",
  components: {Footer, BlogList},
  data() {
    const userId = parseUserId(this.$route.query.userId)
    return {
      userId,
      info: {},
      following: false,
      myUser: JSON.parse(localStorage.getItem('xm-user') || '{}'),
      defaultAvatar
    }
  },
  computed: {
    canFollow() {
      return !!this.userId && this.myUser.id && this.myUser.id !== this.userId
    }
  },
  watch: {
    // 同一路由内切换 userId 时重新加载
    '$route.query.userId'(newVal) {
      const newId = parseUserId(newVal)
      if (newId === this.userId) return
      this.userId = newId
      this.info = {}
      this.following = false
      if (newId) this.load()
    }
  },
  created() {
    if (this.userId) {
      this.load()
    }
  },
  methods: {
    load() {
      if (!this.userId) return
      this.$request.get('/user/publicInfo/' + this.userId).then(res => {
        if (res.code === '200') {
          this.info = res.data || {}
          this.following = !!this.info.isFollowing
        } else if (res.code === '5004') {
          this.$message.error('该用户不存在')
        }
      })
    },
    toggleFollow() {
      this.$request.post('/follow/set', {followId: this.userId}).then(res => {
        if (res.code === '200') {
          this.following = !this.following
          this.info.followers = (this.info.followers || 0) + (this.following ? 1 : -1)
          this.$message.success(this.following ? '关注成功' : '已取消关注')
        }
      })
    }
  }
}
</script>

<style scoped>
</style>
