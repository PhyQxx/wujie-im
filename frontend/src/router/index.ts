import { createRouter, createWebHistory } from 'vue-router'
import wsClient from '@/utils/websocket'

// @ts-ignore
const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'Login', component: () => import('@/views/Login.vue') },
    // SSO 回跳页：解析 URL fragment 中的令牌后进入主界面（无需登录态）
    { path: '/sso/callback', name: 'SsoCallback', component: () => import('@/views/SsoCallback.vue') },
    { path: '/register', name: 'Register', component: () => import('@/views/Register.vue') },
    { path: '/channel/join/:code', name: 'JoinChannel', component: () => import('@/views/JoinChannel.vue') },
    {
      path: '/',
      component: () => import('@/views/Layout.vue'),
      redirect: '/conversation',
      children: [
        { path: '/conversation', name: 'Conversation', component: () => import('@/views/Main.vue') },
        { path: '/contacts', name: 'Contacts', component: () => import('@/views/Contacts.vue') },
        { path: '/announcement', name: 'Announcement', component: () => import('@/views/AnnouncementInbox.vue') },
        {
          path: '/settings', name: 'Settings', component: () => import('@/views/Settings.vue'),
          children: [
            { path: 'stickers', name: 'StickerMarket', component: () => import('@/views/StickerMarket.vue'), meta: { settingsSection: 'sticker-market' } },
            { path: 'stickers/studio/:id?', name: 'StickerStudio', component: () => import('@/views/StickerStudio.vue'), meta: { settingsSection: 'sticker-studio' } }
          ]
        },
        {
          path: '/notification',
          name: 'Notification',
          redirect: to => ({ name: 'Announcement', query: { ...to.query, tab: 'notifications' }, hash: to.hash })
        },
        { path: '/stickers', redirect: to => ({ name: 'StickerMarket', query: to.query, hash: to.hash }) },
        { path: '/stickers/studio/:id?', redirect: to => ({ name: 'StickerStudio', params: to.params, query: to.query, hash: to.hash }) },
        { path: '/admin/stickers', name: 'StickerModeration', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'stickers' } },
        // 管理后台
        { path: '/admin', redirect: '/admin/stats' },
        { path: '/admin/stats', name: 'AdminStats', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'stats', requiresAdmin: true } },
        { path: '/admin/operations', name: 'AdminOperations', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'operations', requiresAdmin: true } },
        { path: '/admin/registrations', name: 'AdminRegistrations', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'registrations', requiresAdmin: true } },
        { path: '/admin/users', name: 'AdminUsers', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'users', requiresAdmin: true } },
        { path: '/admin/content', name: 'AdminContent', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'content', requiresAdmin: true } },
        { path: '/admin/groups', name: 'AdminGroups', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'groups', requiresAdmin: true } },
        { path: '/admin/channels', name: 'AdminChannels', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'channels', requiresAdmin: true } },
        { path: '/admin/robots', name: 'AdminRobots', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'robots', requiresAdmin: true } },
        { path: '/admin/ai', name: 'AdminAI', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'ai', requiresAdmin: true } },
        { path: '/admin/ai-usage', name: 'AdminAiUsage', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'ai-usage', requiresAdmin: true } },
        { path: '/admin/ai-logs', name: 'AdminAiLogs', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'ai-logs', requiresAdmin: true } },
        { path: '/admin/ai-credits', name: 'AdminAiCredits', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'ai-credits', requiresAdmin: true } },
        { path: '/admin/system', name: 'AdminSystem', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'system', requiresAdmin: true } },
        { path: '/admin/audit', name: 'AdminAudit', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'audit', requiresAdmin: true } },
        { path: '/admin/announcements', name: 'AdminAnnouncements', component: () => import('@/views/AdminDashboard.vue'), meta: { adminTab: 'announcements', requiresAdmin: true } },
        // 其他
        { path: '/channels', name: 'Channels', component: () => import('@/views/Channels.vue') },
        { path: '/channel/square', name: 'ChannelSquare', component: () => import('@/views/ChannelSquare.vue') },
        { path: '/group/:id', name: 'GroupDetail', component: () => import('@/views/GroupDetail.vue') },
        { path: '/join/group/:token', name: 'JoinGroupByToken', component: () => import('@/views/JoinGroup.vue') },
        { path: '/robot/:id/config', name: 'RobotConfig', component: () => import('@/views/RobotConfig.vue') }
      ]
    }
  ]
})

router.beforeEach((to, _from, next) => {
  const token = localStorage.getItem('accessToken')
  if (!token && to.path !== '/login' && to.path !== '/register' && to.path !== '/sso/callback' && to.name !== 'JoinChannel') {
    next('/login')
  } else if (to.meta.requiresAdmin && localStorage.getItem('isAdmin') !== 'true') {
    next('/conversation')
  } else {
    next()
  }
})

export default router
