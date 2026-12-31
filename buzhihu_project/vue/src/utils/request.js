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

// HTTP 状态码兜底提示（后端未返回 msg 时使用）
const HTTP_STATUS_MESSAGES = {
    400: '请求参数错误',
    401: '登录已过期，请重新登录',
    403: '无权限执行该操作',
    404: '请求的资源不存在',
    405: '请求方法不被允许',
    408: '请求超时，请稍后重试',
    413: '请求内容过大',
    429: '请求过于频繁，请稍后重试',
    500: '服务器内部错误，请稍后重试',
    502: '网关错误，请稍后重试',
    503: '服务暂不可用，请稍后重试',
    504: '网关超时，请稍后重试'
}

// 业务错误统一构造成“已提示过”的 Error，调用方 catch 中不会再次弹窗
function createBizError(res, msg) {
    const error = new Error(msg || '请求失败')
    error.code = res && res.code
    error.data = res
    error.handled = true
    return error
}

// 401：记录来源页面，清理登录态并跳转登录（保留原有逻辑）
function handleUnauthorized() {
    const current = router.currentRoute.value
    if (current.path !== '/login') {
        const redirect = current.fullPath
        localStorage.removeItem('xm-user')
        router.push({path: '/login', query: {redirect: redirect}})
    }
}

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
            handleUnauthorized()
            return Promise.reject(createBizError(res, res.msg || '登录已过期，请重新登录'))
        }
        if (res && res.code === '5007') {
            // 账号被封禁：清理登录态并提示
            const msg = res.msg || '账号已被封禁，请联系管理员'
            ElMessage.error(msg)
            localStorage.removeItem('xm-user')
            const current = router.currentRoute.value
            if (current.path !== '/login') {
                router.push('/login')
            }
            return Promise.reject(createBizError(res, msg))
        }
        // 其他业务错误：统一提示并 reject，避免页面把失败当成功继续走成功分支
        if (res && typeof res === 'object' && Object.prototype.hasOwnProperty.call(res, 'code')
            && String(res.code) !== '200') {
            const msg = res.msg || '请求失败'
            ElMessage.error(msg)
            return Promise.reject(createBizError(res, msg))
        }
        return res;
    },
    error => {
        console.error('response error: ' + error) // for debug
        let msg = ''
        if (error && error.response) {
            const {status, data} = error.response
            // 优先使用后端返回的 msg；没有则按 HTTP 状态码提示
            const serverMsg = data && typeof data === 'object' ? data.msg : ''
            msg = serverMsg || HTTP_STATUS_MESSAGES[status] || `请求失败（${status}）`
            if (status === 401) {
                handleUnauthorized()
            }
        } else if (error && error.code === 'ECONNABORTED') {
            msg = '请求超时，请稍后重试'
        } else {
            msg = '网络异常，请检查网络连接后重试'
        }
        ElMessage.error(msg)
        if (error) {
            error.handled = true
            error.msg = msg
        }
        return Promise.reject(error)
    }
)


export default request
