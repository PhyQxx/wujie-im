import { conversationPreference } from '@/utils/personalChatState'
import { readUserPreferences } from '@/utils/userPreferences'
import { playNotificationSound } from '@/utils/notificationSound'

// 按会话静音和全局通知偏好提示；普通会话与频道广播共用
export function sendBrowserNotification(msg: any) {
  if (conversationPreference(Number(msg.conversationId)).muted) return
  const preferences = readUserPreferences()
  if (!preferences.message) return
  if (preferences.sound) void playNotificationSound()
  if (preferences.desktop && 'Notification' in window && Notification.permission === 'granted') {
    const senderName = msg.senderName || '新消息'
    const content = msg.content || ''
    new Notification(senderName, {
      body: content.length > 50 ? content.substring(0, 50) + '...' : content,
      icon: '/favicon.ico',
      tag: msg.id?.toString()
    })
  }
}
