<template>
  <div class="container">
    <div style="width: 380px; padding: 50px 30px; background-color: rgba(255,255,255,.8); border-radius: 5px;">
      <div style="text-align: center; font-size: 24px; margin-bottom: 30px; color: #333">不止乎 · 内容社区</div>
      <el-form :model="form" :rules="rules" ref="formRef">
        <el-form-item prop="username">
          <el-input size="large" placeholder="请输入账号" v-model="form.username">
            <template #prefix><el-icon><User /></el-icon></template>
          </el-input>
        </el-form-item>
        <el-form-item prop="password">
          <el-input size="large" placeholder="请输入密码" show-password v-model="form.password">
            <template #prefix><el-icon><Lock /></el-icon></template>
          </el-input>
        </el-form-item>
        <el-form-item prop="role">
          <el-radio-group v-model="form.role">
            <el-radio value="ADMIN">管理员</el-radio>
            <el-radio value="USER">用户</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item>
          <el-button size="large" style="width: 100%; background-color: #2a60c9; border-color: #2a60c9; color: white"
                     @click="login">登 录
          </el-button>
        </el-form-item>
        <div style="display: flex; align-items: center">
          <div style="flex: 1"></div>
          <div style="flex: 1; text-align: right">
            还没有账号？请 <a href="/register">注册</a>
          </div>
        </div>
      </el-form>
    </div>
  </div>
</template>

<script>
// 仅允许站内绝对路径：以单个 / 开头、不以 // 开头，且不含反斜杠/控制字符
function isSafeRedirect(redirect) {
  if (typeof redirect !== 'string') return false
  if (!redirect.startsWith('/') || redirect.startsWith('//')) return false
  if (redirect.includes('\\') || /[\u0000-\u001f]/.test(redirect)) return false
  return true
}

export default {
  name: "Login",
  data() {
    return {
      form: {role: 'USER'},
      rules: {
        username: [
          {required: true, message: '请输入账号', trigger: 'blur'},
        ],
        password: [
          {required: true, message: '请输入密码', trigger: 'blur'},
        ]
      }
    }
  },
  methods: {
    login() {
      this.$refs['formRef'].validate((valid) => {
        if (valid) {
          // 验证通过
          this.$request.post('/login', this.form).then(res => {
            if (String(res.code) === '200') {
              localStorage.setItem("xm-user", JSON.stringify(res.data))  // 存储用户数据
              this.$message.success("登陆成功")
              setTimeout(() => {
                // 优先回到来源页（仅允许站内路径，防止开放重定向）
                const redirect = this.$route.query.redirect
                if (isSafeRedirect(redirect)) {
                  location.href = redirect
                  return
                }
                if (res.data && res.data.role === 'ADMIN') {
                  location.href = '/home'
                } else {
                  location.href = '/front/home'
                }
              }, 500)
              // 跳转主页
            } else {
              this.$message.error(res.msg || '登录失败')
            }
          }).catch(() => {
            // 业务错误 / HTTP 异常已由 request 拦截器统一提示，这里不再重复弹窗
          })
        }
      })
    }
  }
}
</script>

<style scoped>
.container {
  height: 100vh;
  overflow: hidden;
  background-image: url("@/assets/imgs/bg.jpg");
  background-size: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #666;
}

a {
  color: #2a60c9;
}
</style>
