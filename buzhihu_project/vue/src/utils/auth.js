/**
 * 安全读取 localStorage 中缓存的登录用户，避免损坏数据导致 JSON.parse 抛错。
 */
export function getStoredUser() {
  try {
    const raw = localStorage.getItem('xm-user')
    const user = raw ? JSON.parse(raw) : {}
    return user && typeof user === 'object' ? user : {}
  } catch (e) {
    return {}
  }
}
