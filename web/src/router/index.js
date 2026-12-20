import { createRouter, createWebHistory } from 'vue-router'

const Layout = () => import('@/layout/index.vue')

/** 静态路由：登录页、404、根布局；其余菜单由后端下发后动态注入 */
export const constantRoutes = [
  {
    path: '/login',
    component: () => import('@/views/login.vue'),
    hidden: true
  },
  {
    path: '/404',
    component: () => import('@/views/error/404.vue'),
    hidden: true
  },
  {
    path: '/',
    component: Layout,
    redirect: '/index',
    hidden: true,
    children: [
      {
        path: 'index',
        name: 'Index',
        component: () => import('@/views/dashboard/index.vue'),
        meta: { title: '首页', icon: 'HomeFilled', noCache: true }
      }
    ]
  },
  /* ------------------------- 隐藏路由（不出现在菜单中） ------------------------ */
  {
    path: '/workflow/designer',
    component: Layout,
    hidden: true,
    children: [
      {
        path: ':defId?',
        name: 'WorkflowDesigner',
        component: () => import('@/views/workflow/designer-v2/index.vue'),
        meta: { title: '流程设计器', activeMenu: '/workflow/list', noCache: true }
      }
    ]
  },
  {
    // 旧 v2 地址兼容重定向（11.15 路由切换后保留书签可用）
    path: '/workflow/designer-v2/:defId?',
    redirect: to => `/workflow/designer${to.params.defId ? '/' + to.params.defId : ''}`
  },
  {
    path: '/agent/chat',
    component: Layout,
    hidden: true,
    children: [
      {
        path: ':agentId',
        name: 'AgentChat',
        component: () => import('@/views/agent/chat/index.vue'),
        meta: { title: '智能体对话', activeMenu: '/agent/list', noCache: true }
      }
    ]
  },
  {
    path: '/jira/issue/detail',
    component: Layout,
    hidden: true,
    children: [
      {
        path: ':issueId',
        name: 'JiraIssueDetail',
        component: () => import('@/views/jira/issue/detail/index.vue'),
        meta: { title: 'Issue 详情', activeMenu: '/jira/issue', noCache: true }
      }
    ]
  },
  {
    // 知识空间页面阅读/编辑（spaceKey + 可选 pageId，编辑态 ?mode=edit）
    path: '/wiki/page',
    component: Layout,
    hidden: true,
    children: [
      {
        path: ':spaceKey/:pageId?',
        name: 'WikiPageView',
        component: () => import('@/views/wiki/page/index.vue'),
        meta: { title: '知识空间', activeMenu: '/wiki/space', noCache: true }
      }
    ]
  },
  {
    path: '/store/detail',
    component: Layout,
    hidden: true,
    children: [
      {
        path: ':bizType/:bizId',
        name: 'StoreDetail',
        component: () => import('@/views/store/detail.vue'),
        meta: { title: '应用详情', activeMenu: '/store/apps', noCache: true }
      }
    ]
  }
]

/** 兜底路由：动态路由加载完成后追加 */
export const notFoundRoute = {
  path: '/:pathMatch(.*)*',
  redirect: '/404',
  hidden: true
}

const router = createRouter({
  history: createWebHistory(),
  routes: constantRoutes,
  scrollBehavior: () => ({ top: 0 })
})

/** 移除所有动态路由（退出登录时调用） */
export function resetRouter() {
  const keepNames = new Set(constantRoutes.map((r) => r.name).filter(Boolean))
  router.getRoutes().forEach((route) => {
    if (route.name && !keepNames.has(route.name)) {
      router.removeRoute(route.name)
    }
  })
}

export default router
