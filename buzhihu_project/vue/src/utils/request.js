import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { getStoredUser } from '@/utils/auth'

// 创建可一个新的axios对象
const request = axios.create({
    // F-06：生产构建走同源相对路径（部署在反代/同域），避免产物写死本机后端地址；
    // 开发环境 VITE_API_BASE_URL 为空，同样走相对路径，由 vite.config.js 的 devServer 代理转发到后端 9091。
    baseURL: import.meta.env.VITE_API_BASE_URL || '',
    timeout: 30000                          // 30s请求超时
})

// request 拦截器
// 可以自请求发送前对请求做一些处理
// 比如统一加token，对请求参数统一加密
request.interceptors.request.use(config => {
    config.headers['Content-Type'] = 'application/json;charset=utf-8';        // 设置请求头格式
    let user = getStoredUser()  // 获取缓存的用户信息（容错解析）
    if (user.token) {
        config.headers['token'] = user.token  // 设置请求头
    }

    return config
}, error => {
    console.error('request error: ' + error) // for debug
    return Promise.reject(error)
});

// response 拦截器
// 可以在接口响应后统一处理结果
request.interceptors.response.use(
    response => {
        let res = response.data;

        // 兼容服务端返回的字符串数据
        if (typeof res === 'string') {
            try {
                res = res ? JSON.parse(res) : res
            } catch (e) {
                // 非 JSON 字符串原样返回
            }
        }
        if (res && res.code === '401') {
            // 记录来源页面，登录后回跳
            const current = router.currentRoute.value
            if (current.path !== '/login') {
                const redirect = current.fullPath
                localStorage.removeItem('xm-user')
                router.push({path: '/login', query: {redirect: redirect}})
            }
        }
        if (res && res.code === '5007') {
            // 账号被封禁：清理登录态并提示
            ElMessage.error(res.msg || '账号已被封禁，请联系管理员')
            localStorage.removeItem('xm-user')
            const current = router.currentRoute.value
            if (current.path !== '/login') {
                router.push('/login')
            }
        }
        return res;
    },
    error => {
        console.error('response error: ' + error) // for debug
        return Promise.reject(error)
    }
)


export default request
