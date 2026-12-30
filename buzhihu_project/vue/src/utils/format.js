/**
 * 解析博客 tags 字段（数据库存 JSON 字符串，如 ["Java","Vue"]）。
 * 容错：空值、非法 JSON、非数组统一兜底为 []，避免页面渲染抛错。
 */
export function parseTags(tags) {
  if (Array.isArray(tags)) return tags
  if (!tags) return []
  try {
    const parsed = JSON.parse(tags)
    return Array.isArray(parsed) ? parsed : []
  } catch (e) {
    return []
  }
}
