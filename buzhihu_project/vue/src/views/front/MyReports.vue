<template>
  <div style="padding: 20px">
    <el-card>
      <template #header><span>我的举报</span></template>
      <el-table :data="tableData" strip>
        <el-table-column prop="id" label="ID" width="70" align="center"></el-table-column>
        <el-table-column prop="module" label="模块" width="80" align="center"></el-table-column>
        <el-table-column prop="fid" label="内容ID" width="80" align="center"></el-table-column>
        <el-table-column prop="reason" label="举报原因" show-overflow-tooltip></el-table-column>
        <el-table-column prop="time" label="举报时间" width="170"></el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="scope">
            <el-tag :type="scope.row.status === 1 ? 'success' : 'danger'">
              {{ scope.row.status === 1 ? '已处理' : '待处理' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="handleResult" label="处理结果" width="110" align="center"></el-table-column>
        <el-table-column prop="handleTime" label="处理时间" width="170"></el-table-column>
      </el-table>
      <div style="margin-top: 15px; text-align: right">
        <el-pagination background @current-change="load" v-model:current-page="pageNum" :page-size="pageSize"
                       layout="total, prev, pager, next" :total="total"></el-pagination>
      </div>
      <div v-if="!tableData.length" style="text-align: center; color: #999; padding: 20px">暂无举报记录</div>
    </el-card>
  </div>
</template>

<script>
export default {
  name: "MyReports",
  data() {
    return {
      tableData: [],
      pageNum: 1,
      pageSize: 10,
      total: 0
    }
  },
  created() {
    this.load(1)
  },
  methods: {
    load(pageNum) {
      if (pageNum) this.pageNum = pageNum
      this.$request.get('/report/myReports', {
        params: {pageNum: this.pageNum, pageSize: this.pageSize}
      }).then(res => {
        // 业务失败已由 request 拦截器统一提示，这里不再当作成功数据渲染
        if (!res || String(res.code) !== '200') return
        this.tableData = Array.isArray(res.data?.list) ? res.data.list : []
        this.total = Number(res.data?.total) || 0
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })
    }
  }
}
</script>

<style scoped>
</style>
