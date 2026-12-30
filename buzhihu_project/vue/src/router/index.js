import { createRouter, createWebHistory } from 'vue-router'
import { getStoredUser } from '@/utils/auth'

const routes = [
    {
        path: '/',
        name: 'Manager',
        component: () => import('../views/Manager.vue'),
        redirect: '/home',  // 重定向到主页
        children: [
            {path: '403', name: 'NoAuth', meta: {name: '无权限'}, component: () => import('../views/manager/403')},
            {path: 'home', name: 'Home', meta: {name: '系统首页'}, component: () => import('../views/manager/Home')},
            {
                path: 'admin',
                name: 'Admin',
                meta: {name: '管理员信息'},
                component: () => import('../views/manager/Admin')
            },
            {
                path: 'adminPerson',
                name: 'AdminPerson',
                meta: {name: '个人信息'},
                component: () => import('../views/manager/AdminPerson')
            },
            {
                path: 'password',
                name: 'Password',
                meta: {name: '修改密码'},
                component: () => import('../views/manager/Password')
            },
            {
                path: 'notice',
                name: 'Notice',
                meta: {name: '公告信息'},
                component: () => import('../views/manager/Notice')
            },
            {
                path: 'user',
                name: 'ManagerUser',
                meta: {name: '用户信息'},
                component: () => import('../views/manager/User')
            },
            {
                path: 'category',
                name: 'Category',
                meta: {name: '博客分类'},
                component: () => import('../views/manager/Category')
            },
            {
                path: 'blog',
                name: 'Blog',
                meta: {name: '博客信息'},
                component: () => import('../views/manager/Blog')
            },
            {
                path: 'activity',
                name: 'ManagerActivity',
                meta: {name: '活动信息'},
                component: () => import('../views/manager/Activity')
            },
            {
                path: 'comment',
                name: 'Comment',
                meta: {name: '评论信息'},
                component: () => import('../views/manager/Comment')
            },
            {
                path: 'report',
                name: 'Report',
                meta: {name: '举报处理'},
                component: () => import('../views/manager/Report')
            },

        ]
    },
    {
        path: '/front',
        name: 'Front',
        component: () => import('../views/Front.vue'),
        redirect: '/front/home',
        children: [
            {path: 'home', name: 'FHome', meta: {name: '系统首页'}, component: () => import('../views/front/Home')},
            {
                path: 'follow',
                name: 'Follow',
                meta: {name: '关注动态'},
                component: () => import('../views/front/Follow')
            },
            {
                path: 'user',
                name: 'User',
                meta: {name: '个人主页'},
                component: () => import('../views/front/User')
            },
            {
                path: 'person',
                name: 'Person',
                meta: {name: '个人信息'},
                component: () => import('../views/front/Person')
            },
            {
                path: 'blogDetail',
                name: 'BlogDetail',
                meta: {name: '博客详情'},
                component: () => import('../views/front/BlogDetail')
            },
            {
                path: 'search',
                name: 'Search',
                meta: {name: '博客搜索'},
                component: () => import('../views/front/Search')
            },
            {
                path: 'activity',
                name: 'Activity',
                meta: {name: '活动中心'},
                component: () => import('../views/front/Activity')
            },
            {
                path: 'activityDetail',
                name: 'ActivityDetail',
                meta: {name: '活动详情'},
                component: () => import('../views/front/ActivityDetail')
            },
            {
                path: 'newBlog',
                name: 'NewBlog',
                meta: {name: '博客编辑'},
                component: () => import('../views/front/NewBlog')
            },
            {
                path: 'myReports',
                name: 'MyReports',
                meta: {name: '我的举报'},
                component: () => import('../views/front/MyReports')
            },
        ]
    },
    {path: '/login', name: 'Login', meta: {name: '登录'}, component: () => import('../views/Login.vue')},
    {path: '/register', name: 'Register', meta: {name: '注册'}, component: () => import('../views/Register.vue')},
    {path: '/:pathMatch(.*)*', name: 'NotFound', meta: {name: '无法访问'}, component: () => import('../views/404.vue')},
]

const router = createRouter({
    history: createWebHistory(import.meta.env.BASE_URL),
    routes
})

// 需要登录才能访问的前台页面（其余前台页面如 /front/home、/front/blogDetail、/front/activity、/front/user 允许匿名浏览）
const FRONT_AUTH_PATHS = ['/front/person', '/front/newBlog', '/front/myReports', '/front/follow']

// 路由守卫：后台管理区域需要登录且角色为 ADMIN；前台普通页面允许匿名浏览
router.beforeEach((to, from, next) => {
  const user = getStoredUser()
  // 登录/注册页与 404 页面放行
  if (to.path === '/login' || to.path === '/register' || to.name === 'NotFound') {
    next()
    return
  }
  // 前台页面：公开页面放行，需登录页面匿名访问时跳登录并记录回跳地址
  if (to.path.startsWith('/front')) {
    if (FRONT_AUTH_PATHS.includes(to.path) && !user.id) {
      next({ path: '/login', query: { redirect: to.fullPath } })
      return
    }
    next()
    return
  }
  // 后台管理区域：未登录跳登录，非管理员跳前台
  if (!user.id) {
    next('/login')
    return
  }
  if (user.role !== 'ADMIN') {
    next('/front/home')
    return
  }
  next()
})

export default router
