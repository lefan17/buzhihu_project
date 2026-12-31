<template>
  <div class="main-content">
    <div style="display: flex; grid-gap: 10px">

      <div style="flex: 1;width: 0">
        <div class="card" style="padding: 30px; margin-bottom: 10px">
          <div style="font-weight: bold; font-size: 24px; margin-bottom: 20px">{{ blog.title }}</div>
          <div style="color: #666; margin-bottom: 20px">
            <span style="margin-right: 20px"><el-icon><User /></el-icon> <a :href="'/front/user?userId=' + blog.userId" style="color: #333">{{ blog.userName }}</a></span>
            <span style="margin-right: 20px"><el-icon><Calendar /></el-icon> {{ blog.date }}</span>
            <span style="margin-right: 20px"><el-icon><View /></el-icon> {{ blog.readCount }}</span>
            <span>
              <el-tag v-for="item in tagsArr" :key="item" type="primary" style="margin-right:5px">{{ item }}</el-tag>
            </span>
          </div>

          <div class="w-e-text" style="width: 100%">
            <div v-html="blog.content"></div>
          </div>

        </div>

        <!--     点赞和收藏数据   -->
        <div class="card" style="text-align: center; font-size: 20px; color: #666; margin-bottom: 10px">
          <span style="margin-right: 20px; cursor: pointer;" @click="setLikes" :class="{ 'active' : blog.userLike }"><el-icon><Star /></el-icon> {{ blog.likesCount }}</span>
          <span style=" cursor: pointer" @click="setCollect" :class="{ 'active' : blog.userCollect }"><el-icon><CollectionTag /></el-icon> {{ blog.collectCount }}</span>
          <span style="margin-left: 40px; font-size: 14px; cursor: pointer; color: #999" @click="openReport">举报</span>
        </div>
        <!--  评论  -->
        <Comment :fid="blogId" module="博客"/>
      </div>

      <div style="width: 260px">
        <div class="card" style="margin-bottom: 10px">
          <div style="display: flex; align-items: center; grid-gap: 10px; margin-bottom: 10px">
            <a :href="'/front/user?userId=' + blog.userId" style="display:block; border-radius: 50%">
              <img :src="blog.user?.avatar || defaultAvatar" alt="" style="width: 50px; height: 50px; border-radius: 50%">
            </a>
            <div style="flex: 1;">
              <a :href="'/front/user?userId=' + blog.userId" style="color: #333">
                <div style="font-weight: bold; margin-bottom: 5px">{{ blog.user?.name }}</div>
              </a>
              <div style="color: #666; font-size: 13px" class="line2">{{ blog.user?.info }}</div>
            </div>
          </div>

          <div style="display: flex">
            <div style="flex: 1; text-align: center">
              <div style="margin-bottom: 5px">文章</div>
              <div style="color: #888">{{blog.user?.blogCount }}</div>
            </div>
            <div style="flex: 1; text-align: center">
              <div style="margin-bottom: 5px">点赞</div>
              <div style="color: #888">{{blog.user?.likesCount }}</div>
            </div>
            <div style="flex: 1; text-align: center">
              <div style="margin-bottom: 5px">收藏</div>
              <div style="color: #888">{{blog.user?.collectCount }}</div>
            </div>
          </div>
          <div style="text-align: center; margin-top: 10px">
            <el-button v-if="blog.user && blog.user.id !== user.id" :type="following ? 'info' : 'primary'" size="small"
                       plain @click="toggleFollow">{{ following ? '已关注' : '+ 关注' }}
            </el-button>
          </div>
        </div>

        <div class="card" style="margin-bottom: 10px">
          <div
              style="font-weight: bold; font-size: 20px; padding-bottom: 10px; border-bottom: 1px solid #ddd; margin-bottom: 10px">
            相关推荐
          </div>

          <div>
            <div style="margin-bottom: 15px" v-for="item in recommendList" :key="item.id">
              <a :href="'/front/blogDetail?blogId=' + item.id" target="_blank">
                <div class="recommend-title line2">{{ item.title }}</div>
              </a>
              <div style="color: #888">
                <span>阅读</span> <span>{{ item.readCount }}</span>
                <span style="margin-left: 10px">点赞</span> <span>{{ item.likesCount }}</span>
              </div>
            </div>
          </div>
        </div>

        <div class="card">
          <div style="display: flex; grid-gap: 10px; ">
            <div style="flex: 1; line-height: 25px">
              广告位招租
            </div>
            <img src="@/assets/imgs/guanggao.png" alt="" style="width: 200px; height: 130px; border-radius: 5px">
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

    <Footer/>
  </div>
</template>

<script>

import Footer from "@/components/Footer";
import Comment from "@/components/Comment";
import defaultAvatar from '@/assets/imgs/default-avatar.svg'
import { parseTags } from '@/utils/format'
import hljs from 'highlight.js/lib/core'
// 按需注册常用语言，避免全量引入 highlight.js 导致详情页包体过大；
// 覆盖 wangEditor 代码块下拉提供的全部语言，并补充 JSON/YAML/properties 等常用语言
import javascript from 'highlight.js/lib/languages/javascript'
import typescript from 'highlight.js/lib/languages/typescript'
import java from 'highlight.js/lib/languages/java'
import xml from 'highlight.js/lib/languages/xml'
import css from 'highlight.js/lib/languages/css'
import json from 'highlight.js/lib/languages/json'
import yaml from 'highlight.js/lib/languages/yaml'
import properties from 'highlight.js/lib/languages/properties'
import bash from 'highlight.js/lib/languages/bash'
import shell from 'highlight.js/lib/languages/shell'
import sql from 'highlight.js/lib/languages/sql'
import python from 'highlight.js/lib/languages/python'
import markdown from 'highlight.js/lib/languages/markdown'
import go from 'highlight.js/lib/languages/go'
import php from 'highlight.js/lib/languages/php'
import c from 'highlight.js/lib/languages/c'
import cpp from 'highlight.js/lib/languages/cpp'
import csharp from 'highlight.js/lib/languages/csharp'
import vbnet from 'highlight.js/lib/languages/vbnet'
import ruby from 'highlight.js/lib/languages/ruby'
import swift from 'highlight.js/lib/languages/swift'
import lua from 'highlight.js/lib/languages/lua'
import groovy from 'highlight.js/lib/languages/groovy'
import plaintext from 'highlight.js/lib/languages/plaintext'

const languages = {
  javascript, typescript, java, xml, css, json, yaml, properties,
  bash, shell, sql, python, markdown, go, php, c, cpp, csharp,
  vbnet, ruby, swift, lua, groovy, plaintext
}
for (const [name, language] of Object.entries(languages)) {
  hljs.registerLanguage(name, language)
}
// wangEditor 的 Visual Basic 语言标记为 language-visual-basic，而 highlight.js 的 vbnet 只自带 vb 别名
hljs.registerAliases(['visual-basic', 'vb.net'], {languageName: 'vbnet'})


export default {
  name: "BlogDetail",
  components: {
    Comment,
    Footer
  },
  data() {
    return {
      blogId: this.$route.query.blogId,
      blog: {},
      tagsArr: [],
      recommendList: [],
      user: JSON.parse(localStorage.getItem('xm-user') || '{}'),
      following: false,
      reportVisible: false,
      reportReason: '',
      reportDetail: '',
      defaultAvatar,
      loadSeq: 0   // 请求序号：路由切换后丢弃旧请求的响应，避免旧文章覆盖新文章
    }
  },
  watch: {
    // 同一组件内跳转到另一篇博客（仅 query 变化）时重新加载
    '$route.query.blogId'(newId) {
      if (newId === this.blogId) return
      this.blogId = newId
      this.init()
    },
    '$route.params.blogId'(newId) {
      if (!newId || newId === this.blogId) return
      this.blogId = newId
      this.init()
    }
  },
  created() {
    this.init()
  },
  methods: {
    init() {
      // 切换文章时清理旧数据并推进请求序号
      const seq = ++this.loadSeq
      this.blog = {}
      this.tagsArr = []
      this.recommendList = []
      this.following = false
      this.reportVisible = false
      this.reportReason = ''
      this.reportDetail = ''
      if (!this.blogId) return
      // 浏览量+1 后再加载数据，保证页面显示最新阅读数；阅读数更新失败时仍加载正文
      this.$request.put('/blog/updateReadCount/' + this.blogId).then(() => {
        if (seq === this.loadSeq) this.load(seq)
      }).catch(() => {
        if (seq === this.loadSeq) this.load(seq)
      })
    },

    toggleFollow() {
      if (!this.user.id) {
        this.$message.warning('请先登录')
        this.$router.push('/login')
        return
      }
      if (!this.blog.user || !this.blog.user.id) {
        return
      }
      this.$request.post('/follow/set', {followId: this.blog.user.id}).then(res => {
        if (res.code === '200') {
          this.following = !this.following
          this.$message.success(this.following ? '关注成功' : '已取消关注')
        }
      }).catch(() => {})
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
      this.$request.post('/report/add', {fid: Number(this.blogId), module: '博客', reason: reason}).then(res => {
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

    setLikes() {
      this.$request.post('/likes/set', {fid: this.blogId, module: '博客'}).then(res => {
        if (res.code === '200') {
          this.$message.success('操作成功')

          this.load()  // 重新加载数据
        }
      }).catch(() => {})
    },
    setCollect() {
      this.$request.post('/collect/set', {fid: this.blogId, module: '博客'}).then(res => {
        if (res.code === '200') {
          this.$message.success('操作成功')

          this.load()  // 重新加载数据
        }
      }).catch(() => {})
    },
    load(seq) {
      if (seq === undefined) seq = this.loadSeq
      const blogId = this.blogId
      if (!blogId) return
      this.$request.get('/blog/selectById/' + blogId).then(res => {
        if (seq !== this.loadSeq) return
        if (!res || String(res.code) !== '200') return
        this.blog = res.data || {}

        this.tagsArr = parseTags(this.blog.tags)
        this.$nextTick(() => {
          this.highlightCode()
        })

        if (this.user.id && this.blog.user && this.blog.user.id && this.blog.user.id !== this.user.id) {
          this.$request.get('/follow/isFollowing', {params: {followId: this.blog.user.id}}).then(r => {
            if (seq !== this.loadSeq) return
            this.following = !!r.data
          }).catch(() => {})
        }
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })

      this.$request.get('/blog/selectRecommend/' + blogId).then(res => {
        if (seq !== this.loadSeq) return
        if (!res || String(res.code) !== '200') return
        this.recommendList = res.data || []
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })
    },
    highlightCode() {
      const blocks = this.$el.querySelectorAll('.w-e-text pre code')
      blocks.forEach(block => {
        if (block.dataset.highlighted) return
        try {
          hljs.highlightElement(block)
        } catch (e) {
          // 代码高亮失败不影响正文展示
        }
      })
    }
  }
}
</script>

<style>
/* blockquote 样式 */
blockquote {
  display: block;
  border-left: 8px solid #d0e5f2;
  padding: 20px 10px;
  margin: 10px 0;
  line-height: 1.4;
  font-size: 100%;
  background-color: #f1f1f1;
}

/* code 样式 */
code {
  display: inline-block;
  background-color: #f1f1f1;
  border-radius: 3px;
  padding: 3px 5px;
  margin: 0 3px;
}

pre code {
  display: block;
}

p {
  line-height: 30px
}

.active {
  color: orange !important;
}

.recommend-title {
  margin-bottom: 5px;
}

.recommend-title:hover {
  color: #2a60c9;
}
pre {
  white-space: pre-wrap; /*css-3*/
  white-space: -moz-pre-wrap; /*Mozilla,since1999*/
  white-space: pre-wrap; /*Opera4-6*/
  white-space: -o-pre-wrap; /*Opera7*/
  word-wrap: break-word; /*InternetExplorer5.5+*/
}
</style>
