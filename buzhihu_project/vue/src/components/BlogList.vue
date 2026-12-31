<template>
  <div>
    <div class="card" style="min-height: 80vh">
      <template v-if="total > 0">
      <div class="blog-box" v-for="item in tableData" :key="item.id">
        <div style="flex: 1; width: 0">
          <a :href="'/front/blogDetail?blogId=' + item.id" target="_blank"><div class="blog-title">{{ item.title }}</div></a>
          <div class="line1" style="color: #666; margin-bottom: 10px; font-size: 13px">{{ item.descr }}</div>
          <div style="display: flex; align-items: center">
            <div style="flex: 1; font-size: 13px">
              <span style="color: #666; margin-right: 20px"><el-icon><User /></el-icon> <a :href="'/front/user?userId=' + item.userId" style="color: #2a60c9">{{ item.userName }}</a></span>
              <span style="color: #666; margin-right: 20px"><el-icon><View /></el-icon> {{ item.readCount }}</span>
              <span style="color: #666"><el-icon><Star /></el-icon> {{ item.likesCount }}</span>

              <span v-if="showOpt" style="margin-left: 40px; color: red; cursor: pointer" @click="del(item.id)"><el-icon><Delete /></el-icon>删除</span>
              <span v-if="showOpt" style="margin-left: 10px; color: #2a60c9; cursor: pointer" @click="editBlog(item.id)"><el-icon><Edit /></el-icon>编辑</span>
            </div>
            <div style="width: fit-content">
              <el-tag v-for="(tag, index) in parseTags(item.tags)" :key="index" type="primary" style="margin-right:5px">{{ tag }}</el-tag>
            </div>
          </div>
        </div>
        <div style="width: 150px">
          <img style="width: 100%; height: 80px; border-radius: 5px" :src="item.cover" alt="">
        </div>
      </div>
      </template>
      <div v-if="total === 0" style="padding: 20px ;text-align: center; font-size: 16px; color: #666">暂无数据</div>
      <div style="margin-top: 10px" v-if="total">
        <el-pagination
            background
            @current-change="handleCurrentChange"
            v-model:current-page="pageNum"
            :page-sizes="[5, 10, 20]"
            :page-size="pageSize"
            layout="total, sizes, prev, pager, next"
            @size-change="handleSizeChange"
            :total="total">
        </el-pagination>
      </div>
    </div>
  </div>
</template>

<script>
import { parseTags } from '@/utils/format'

export default {
  name: "BlogList",
  props: {
    categoryName: null,
    type: null,
    showOpt: false,
    userId: null
  },
  data() {
    return {
      tableData: [],  // 所有的数据
      pageNum: 1,   // 当前的页码
      pageSize: 10,  // 每页显示的个数
      total: 0,
    }
  },
  watch: {  // 监听数据变化  加载最新数据
    categoryName() {
      this.loadBlogs(1)
    },
    userId() {
      this.loadBlogs(1)
    },
    '$route.query.title'(newTitle, oldTitle) {
      if (newTitle !== oldTitle) {
        this.loadBlogs(1)
      }
    }
  },
  created() {
    this.loadBlogs(1)
  },
  methods: {
    parseTags,
    editBlog(blogId) {
      window.open('/front/newBlog?blogId=' + blogId)
    },
    del(id) {   // 单个删除
      this.$confirm('您确定删除吗？', '确认删除', {type: "warning"}).then(response => {
        this.$request.delete('/blog/delete/' + id).then(res => {
          if (res.code === '200') {   // 表示操作成功
            this.$message.success('操作成功')
            this.loadBlogs(1)
          } else {
            this.$message.error(res.msg)  // 弹出错误的信息
          }
        })
      }).catch(() => {
      })
    },
    loadBlogs(pageNum) {
      if (pageNum) this.pageNum = pageNum
      let url
      switch (this.type) {
        case 'user': url = '/blog/selectUser'; break;
        case 'follow': url = '/blog/selectFollow'; break;
        case 'like': url = '/blog/selectLike'; break;
        case 'collect': url = '/blog/selectCollect'; break;
        case 'comment': url = '/blog/selectComment'; break;
        default: url = '/blog/selectPage'
      }
      const params = {
        pageNum: this.pageNum,
        pageSize: this.pageSize,
        categoryName: this.categoryName === '全部博客' ? null : this.categoryName,
        title: this.$route.query.title
      }
      // 指定查看某个作者的博客
      if (this.userId && this.type !== 'user') {
        params.userId = this.userId
      }
      this.$request.get(url, {params: params}).then(res => {
        // 业务失败已由 request 拦截器统一提示，这里不再当作成功数据渲染
        if (!res || String(res.code) !== '200') return
        this.tableData = Array.isArray(res.data?.list) ? res.data.list : []
        this.total = Number(res.data?.total) || 0
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })
    },
    handleCurrentChange(pageNum) {
      this.loadBlogs(pageNum)
    },
    handleSizeChange(size) {
      // 切换每页条数后回到第一页重新查询；pageSize 与 pageNum 在同一轮更新，不会触发重复的 current-change 请求
      this.pageSize = size
      this.loadBlogs(1)
    },
  }
}
</script>

<style scoped>
.blog-box {
  display: flex;
  grid-gap: 15px;
  padding: 10px 0;
  border-bottom: 1px solid #ddd;
}
.blog-box:first-child {
  padding-top: 0;
}
.blog-title {
  font-size: 16px;
  font-weight: bold;
  margin-bottom: 10px;
  cursor: pointer;
}
.blog-title:hover {
  color: #2a60c9;
}
</style>
