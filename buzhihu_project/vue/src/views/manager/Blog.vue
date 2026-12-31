<template>
  <div>
    <div class="search">
      <el-input placeholder="请输入标题查询" style="width: 200px; margin-right: 10px" v-model="title"></el-input>
      <el-input placeholder="请输入分类查询" style="width: 200px; margin-right: 10px" v-model="categoryName"></el-input>
      <el-input placeholder="请输入用户名称查询" style="width: 200px" v-model="userName"></el-input>
      <el-button type="info" plain style="margin-left: 10px" @click="load(1)">查询</el-button>
      <el-button type="warning" plain style="margin-left: 10px" @click="reset">重置</el-button>
    </div>

    <div class="operation">
      <el-button type="primary" plain @click="handleAdd">新增</el-button>
      <el-button type="danger" plain @click="delBatch">批量删除</el-button>
    </div>

    <div class="table">
      <el-table :data="tableData" strip @selection-change="handleSelectionChange">
        <el-table-column type="selection" width="55" align="center"></el-table-column>
        <el-table-column prop="id" label="序号" width="70" align="center" sortable></el-table-column>
        <el-table-column prop="title" label="标题" show-overflow-tooltip></el-table-column>
        <el-table-column prop="descr" label="简介" show-overflow-tooltip></el-table-column>
        <el-table-column prop="cover" label="封面">
          <template #default="scope">
            <div style="display: flex; align-items: center">
              <el-image style="width: 50px; height: 50px; border-radius: 5px" v-if="scope.row.cover"
                        :src="scope.row.cover" :preview-src-list="[scope.row.cover]"></el-image>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="categoryName" label="分类"></el-table-column>
        <el-table-column prop="tags" label="标签">
          <template #default="scope">
            <el-tag v-for="tag in parseTags(scope.row.tags)" :key="tag" style="margin-right: 5px">{{ tag }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="userName" label="发布人"></el-table-column>
        <el-table-column prop="date" label="发布日期"></el-table-column>
        <el-table-column prop="readCount" label="浏览量"></el-table-column>
        <el-table-column label="操作" align="center" width="180">
          <template #default="scope">
            <el-button size="small" type="primary" plain @click="handleEdit(scope.row)">编辑</el-button>
            <el-button size="small" type="danger" plain @click="del(scope.row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination">
        <el-pagination
            background
            @current-change="handleCurrentChange"
            v-model:current-page="pageNum"
            :page-sizes="[5, 10, 20]"
            :page-size="pageSize"
            layout="total, prev, pager, next"
            :total="total">
        </el-pagination>
      </div>
    </div>


    <el-dialog title="信息" v-model="fromVisible" width="60%" :close-on-click-modal="false" destroy-on-close @closed="handleDialogClosed">
      <el-form :model="form" label-width="100px" style="padding-right: 50px" :rules="rules" ref="formRef">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" placeholder="标题"></el-input>
        </el-form-item>
        <el-form-item label="简介" prop="descr">
          <el-input type="textarea" v-model="form.descr" placeholder="简介"></el-input>
        </el-form-item>
        <el-form-item label="封面" prop="cover">
          <el-upload
              :action="$baseUrl + '/files/upload'"
              :headers="{ token: user.token }"
              list-type="picture"
              :on-success="handleCoverSuccess"
              :on-error="handleUploadError"
              :before-upload="beforeUpload"
          >
            <el-button type="primary">上传封面</el-button>
          </el-upload>
        </el-form-item>
        <el-form-item label="分类" prop="categoryId">
          <el-select v-model="form.categoryId" style="width: 100%">
            <el-option v-for="item in categoryList" :key="item.id" :value="item.id" :label="item.name"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="发布人" prop="userId">
          <el-select v-model="form.userId" filterable placeholder="请选择作者（普通用户）" style="width: 100%">
            <el-option v-for="item in authorList" :key="item.id" :value="item.id" :label="authorLabel(item)"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="标签" prop="tags">
          <el-select v-model="tagsArr" multiple filterable allow-create default-first-option style="width: 100%">
            <el-option value="后端"></el-option>
            <el-option value="Java"></el-option>
            <el-option value="面试"></el-option>
            <el-option value="Vue"></el-option>
            <el-option value="前端"></el-option>
            <el-option value="大数据"></el-option>
            <el-option value="算法"></el-option>
            <el-option value="程序员"></el-option>
            <el-option value="小白"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="内容" prop="content">
          <div style="width: 100%; border: 1px solid #dcdfe6; z-index: 0">
            <Toolbar
                style="border-bottom: 1px solid #dcdfe6"
                :editor="editorRef"
                :default-config="toolbarConfig"
                mode="default"
            />
            <Editor
                style="height: 380px; overflow-y: hidden;"
                v-model="valueHtml"
                :default-config="editorConfig"
                mode="default"
                @onCreated="handleCreated"
            />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="fromVisible = false">取 消</el-button>
          <el-button type="primary" @click="save">确 定</el-button>
        </div>
      </template>
    </el-dialog>


  </div>
</template>

<script>
import { shallowRef, onBeforeUnmount } from 'vue'
import { Editor, Toolbar } from '@wangeditor/editor-for-vue'
import '@wangeditor/editor/dist/css/style.css'
import axios from 'axios'
import { parseTags } from '@/utils/format'

export default {
  name: "Blog",
  components: { Editor, Toolbar },
  setup() {
    const editorRef = shallowRef(null)
    onBeforeUnmount(() => {
      if (editorRef.value) {
        editorRef.value.destroy()
      }
      editorRef.value = null
    })
    return { editorRef }
  },
  data() {
    return {
      tableData: [],  // 所有的数据
      pageNum: 1,   // 当前的页码
      pageSize: 10,  // 每页显示的个数
      total: 0,
      title: null,
      categoryName: null,
      userName: null,
      fromVisible: false,
      form: {},
      user: JSON.parse(localStorage.getItem('xm-user') || '{}'),
      rules: {
        title: [
          { required: true, message: '请输入标题', trigger: 'blur' },
        ],
        userId: [
          { required: true, message: '请选择作者', trigger: 'change' },
        ],
        categoryId: [
          { required: true, message: '请选择分类', trigger: 'change' },
        ],
        content: [
          {
            validator: (rule, value, callback) => {
              if (this.hasContent(this.valueHtml)) {
                callback()
              } else {
                callback(new Error('请输入内容'))
              }
            },
            trigger: 'change',
          },
        ],
      },
      ids: [],
      categoryList: [],
      authorList: [],
      tagsArr: [],
      valueHtml: '',
      toolbarConfig: {},
      editorConfig: {
        placeholder: '请输入内容...',
        MENU_CONF: {
          uploadImage: {
            customUpload: (file, insertFn) => {
              const formData = new FormData()
              formData.append('file', file)
              axios.post(this.$baseUrl + '/files/editor/upload', formData, {
                headers: { token: this.user.token || '' }
              }).then(res => {
                const body = res.data || {}
                if (String(body.errno) !== '0') {
                  this.$message.error(body.message || '图片上传失败')
                  return
                }
                const list = Array.isArray(body.data) ? body.data : [body.data]
                const item = list[0] || {}
                const url = item.url || item.href || ''
                if (url) {
                  insertFn(url, item.alt || '', item.href || url)
                } else {
                  this.$message.error('图片上传失败：返回数据缺少 url')
                }
              }).catch(() => {
                this.$message.error('图片上传失败')
              })
            }
          }
        }
      }
    }
  },
  created() {
    this.load(1)
    this.loadUsers()
  },
  methods: {
    loadUsers() {
      this.$request.get('/user/selectAll').then(res => {
        if (!res || String(res.code) !== '200') return
        // 作者必须是普通用户且未被封禁（status="1" 为封禁）
        this.authorList = (res.data || []).filter(u => String(u.role) !== 'ADMIN' && String(u.status) !== '1')
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })
    },
    authorLabel(item) {
      const name = item.name || item.username || ('用户#' + item.id)
      return item.username ? `${name}（${item.username}）` : name
    },
    parseTags,
    hasContent(html) {
      const raw = html || ''
      const text = raw.replace(/<[^>]+>/g, '').replace(/&nbsp;/g, '').trim()
      // 纯文本非空，或包含图片，视为有内容（空编辑器会返回 <p><br></p>）
      return text.length > 0 || /<img\b/i.test(raw)
    },
    handleCreated(editor) {
      this.editorRef = editor
    },
    handleDialogClosed() {
      // 弹窗 destroy-on-close 会卸载编辑器组件，这里主动销毁 wangEditor 实例避免内存泄漏
      if (this.editorRef) {
        this.editorRef.destroy()
        this.editorRef = null
      }
    },
    handleAdd() {   // 新增数据
      this.form = {}  // 新增数据的时候清空数据
      this.tagsArr = []
      this.valueHtml = ''
      this.fromVisible = true   // 打开弹窗
    },
    handleEdit(row) {   // 编辑数据
      this.form = JSON.parse(JSON.stringify(row))  // 给form对象赋值  注意要深拷贝数据
      this.tagsArr = parseTags(this.form.tags)
      this.valueHtml = this.form.content || ''
      this.fromVisible = true   // 打开弹窗
    },
    save() {   // 保存按钮触发的逻辑  它会触发新增或者更新
      this.$refs.formRef.validate((valid) => {
        if (valid) {
          this.form.tags = JSON.stringify(this.tagsArr)  // 把json数组转换成json字符串存到数据库
          this.form.content = this.valueHtml
          this.$request({
            url: this.form.id ? '/blog/update' : '/blog/add',
            method: this.form.id ? 'PUT' : 'POST',
            data: this.form
          }).then(res => {
            if (res.code === '200') {  // 表示成功保存
              this.$message.success('保存成功')
              this.load(1)
              this.fromVisible = false
            } else {
              this.$message.error(res.msg)  // 弹出错误的信息
            }
          }).catch(() => {
            // 错误提示已由 request 拦截器统一处理
          })
        }
      })
    },
    del(id) {   // 单个删除
      this.$confirm('您确定删除吗？', '确认删除', {type: "warning"}).then(response => {
        this.$request.delete('/blog/delete/' + id).then(res => {
          if (res.code === '200') {   // 表示操作成功
            this.$message.success('操作成功')
            this.load(1)
          } else {
            this.$message.error(res.msg)  // 弹出错误的信息
          }
        })
      }).catch(() => {
      })
    },
    handleSelectionChange(rows) {   // 当前选中的所有的行数据
      this.ids = rows.map(v => v.id)   //  [1,2]
    },
    delBatch() {   // 批量删除
      if (!this.ids.length) {
        this.$message.warning('请选择数据')
        return
      }
      this.$confirm('您确定批量删除这些数据吗？', '确认删除', {type: "warning"}).then(response => {
        this.$request.delete('/blog/delete/batch', {data: this.ids}).then(res => {
          if (res.code === '200') {   // 表示操作成功
            this.$message.success('操作成功')
            this.load(1)
          } else {
            this.$message.error(res.msg)  // 弹出错误的信息
          }
        })
      }).catch(() => {
      })
    },
    load(pageNum) {  // 分页查询
      if (pageNum) this.pageNum = pageNum
      this.$request.get('/blog/selectPage', {
        params: {
          pageNum: this.pageNum,
          pageSize: this.pageSize,
          title: this.title,
          categoryName: this.categoryName,
          userName: this.userName,
        }
      }).then(res => {
        if (!res || String(res.code) !== '200') return
        this.tableData = res.data?.list
        this.total = res.data?.total
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })

      this.$request.get('/category/selectAll').then(res => {
        this.categoryList = res.data || []
      }).catch(() => {
        // 错误提示已由 request 拦截器统一处理
      })
    },
    reset() {
      this.title = null
      this.categoryName = null
      this.userName = null
      this.load(1)
    },
    handleCurrentChange(pageNum) {
      this.load(pageNum)
    },
    handleCoverSuccess(res, file, fileList) {
      if (String(res.code) !== '200' || !res.data) {
        this.$message.error(res.msg || '上传失败')
        const idx = (fileList || []).indexOf(file)
        if (idx > -1) fileList.splice(idx, 1)
        return
      }
      this.form.cover = res.data
    },
    beforeUpload(file) {
      if (file.size > 20 * 1024 * 1024) {
        this.$message.error('文件大小不能超过 20MB')
        return false
      }
      const ext = (file.name.split('.').pop() || '').toLowerCase()
      if (!['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp'].includes(ext)) {
        this.$message.error('仅支持 jpg/jpeg/png/gif/webp/bmp 图片')
        return false
      }
      return true
    },
    handleUploadError() {
      this.$message.error('文件上传失败，请检查网络或文件类型/大小')
    },
  }
}
</script>

<style scoped>

</style>
