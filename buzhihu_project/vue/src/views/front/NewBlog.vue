<template>
  <div style="width: 50%; margin:5px auto">
    <div class="card">
      <div style="font-weight: bold; font-size:24px;margin-bottom: 50px">发表博客/编辑博客</div>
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
          <el-select v-model="form.categoryId" style="width: 100%" placeholder="请选择分类">
            <el-option v-for="item in categoryList" :key="item.id" :value="item.id" :label="item.name"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="标签" prop="tags">
          <el-select v-model="tagsArr" multiple filterable allow-create default-first-option style="width: 100%">
            <el-option value="美食分享"></el-option>
            <el-option value="诗词鉴赏"></el-option>
            <el-option value="电脑论坛"></el-option>
            <el-option value="大学生活"></el-option>
            <el-option value="技术交流"></el-option>
            <el-option value="影音鉴赏"></el-option>
            <el-option value="妙文趣事"></el-option>
            <el-option value="职场经验"></el-option>
            <el-option value="小说鉴赏"></el-option>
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
                style="height: 420px; overflow-y: hidden;"
                v-model="valueHtml"
                :default-config="editorConfig"
                mode="default"
                @onCreated="handleCreated"
            />
          </div>
        </el-form-item>
      </el-form>
      <div style="text-align: center">
        <el-button type="primary" size="large" style="width: 200px" :loading="saving" :disabled="saving" @click="save">保 存</el-button>
      </div>

    </div>
  </div>

</template>

<script>
import { shallowRef, onBeforeUnmount } from 'vue'
import { Editor, Toolbar } from '@wangeditor/editor-for-vue'
import '@wangeditor/editor/dist/css/style.css'
import axios from 'axios'
import { parseTags } from '@/utils/format'

export default {
  name: "NewBlog",
  components: { Editor, Toolbar },
  setup() {
    // wangEditor 5 的 editor 实例必须用 shallowRef 存放，避免被 Vue 3 深度代理
    const editorRef = shallowRef(null)
    onBeforeUnmount(() => {
      const editor = editorRef.value
      if (editor) {
        editor.destroy()
      }
      editorRef.value = null
    })
    return { editorRef }
  },
  data() {
    return {
      form: {},
      user: JSON.parse(localStorage.getItem('xm-user') || '{}'),
      categoryList: [],
      tagsArr: [],
      valueHtml: '',
      saving: false,
      toolbarConfig: {},
      editorConfig: {
        placeholder: '请输入内容...',
        MENU_CONF: {
          uploadImage: {
            // 上传逻辑与后端现有接口保持一致：POST /files/editor/upload，字段名 file，token 放请求头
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
      },
      rules: {
        title: [
          { required: true, message: '请输入标题', trigger: 'blur' },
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
    }
  },
  computed: {
    blogId() {
      return this.$route.query.blogId
    }
  },
  mounted() {
    this.$request.get('/category/selectAll').then(res => {
      this.categoryList = res.data || []
    })
    // 编辑模式才加载博客数据；新建模式没有 blogId 不请求
    if (this.blogId) {
      this.$request.get('/blog/selectById/' + this.blogId).then(res => {
        this.form = res.data || {}
        if (this.form.id) {
          this.tagsArr = parseTags(this.form.tags)
          this.valueHtml = this.form.content || ''
        }
      })
    }
  },
  methods: {
    handleCreated(editor) {
      this.editorRef = editor
    },
    hasContent(html) {
      const raw = html || ''
      const text = raw.replace(/<[^>]+>/g, '').replace(/&nbsp;/g, '').trim()
      // 纯文本非空，或包含图片，视为有内容（空编辑器会返回 <p><br></p>）
      return text.length > 0 || /<img\b/i.test(raw)
    },
    save() {   // 保存按钮触发的逻辑  它会触发新增或者更新
      if (this.saving) return
      this.$refs.formRef.validate((valid) => {
        if (!valid) return
        if (!this.hasContent(this.valueHtml)) {
          this.$message.warning('请输入内容')
          return
        }
        this.saving = true
        this.form.tags = JSON.stringify(this.tagsArr)  // 把json数组转换成json字符串存到数据库
        this.form.content = this.valueHtml
        this.$request({
          url: this.form.id ? '/blog/update' : '/blog/add',
          method: this.form.id ? 'PUT' : 'POST',
          data: this.form
        }).then(res => {
          if (String(res.code) === '200') {  // 表示成功保存
            this.$message.success('保存成功')
            // 后端 /blog/add 返回的是数字 id（res.data 即 id），更新接口可能返回 null/true，编辑模式回退到表单 id
            const data = res.data
            let returnedId = null
            if (typeof data === 'number' || typeof data === 'string') {
              returnedId = data
            } else if (data && typeof data === 'object' && data.id != null) {
              returnedId = data.id
            }
            const id = (returnedId !== null && returnedId !== '') ? returnedId : this.form.id
            if (id !== null && id !== undefined && id !== '') {
              this.$router.push({ path: '/front/blogDetail', query: { blogId: String(id) } })
            } else {
              this.$router.push({ path: '/front/person', query: { tab: 'blogs' } })
            }
          } else {
            this.$message.error(res.msg || '保存失败')  // 弹出错误的信息
          }
        }).catch(() => {
          // 业务错误 / HTTP 异常已由 request 拦截器统一提示，这里不再重复弹窗
        }).finally(() => {
          this.saving = false
        })
      })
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
