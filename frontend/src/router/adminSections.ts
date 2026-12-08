import { Cpu, DataAnalysis, DocumentChecked, Setting, User } from '@element-plus/icons-vue'

export const adminSections = [
  {
    label: '数据统计',
    icon: DataAnalysis,
    tabs: [
      { name: 'stats', label: '数据看板' },
      { name: 'operations', label: '运营数据' }
    ]
  },
  {
    label: '用户与社群',
    icon: User,
    tabs: [
      { name: 'users', label: '用户管理' },
      { name: 'registrations', label: '注册与邀请' },
      { name: 'groups', label: '群组管理' },
      { name: 'channels', label: '频道管理' }
    ]
  },
  {
    label: '内容管理',
    icon: DocumentChecked,
    tabs: [
      { name: 'content', label: '内容审核' },
      { name: 'announcements', label: '公告管理' },
      { name: 'stickers', label: '表情管理' }
    ]
  },
  {
    label: '机器人与 AI',
    icon: Cpu,
    tabs: [
      { name: 'robots', label: '机器人管理' },
      { name: 'ai', label: 'AI 配置' },
      { name: 'ai-logs', label: 'AI 请求日志' },
      { name: 'ai-usage', label: 'AI 调用统计' },
      { name: 'ai-credits', label: 'AI 额度配置' }
    ]
  },
  {
    label: '系统管理',
    icon: Setting,
    tabs: [
      { name: 'system', label: '系统配置' },
      { name: 'audit', label: '操作日志' }
    ]
  }
] as const

export function getAdminSection(tabName: unknown) {
  return adminSections.find(section => section.tabs.some(tab => tab.name === tabName))
}
